# IoT Simulator Part 3 (GPS) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Simulated cow collars and a tractor tracker send GPS fixes; the backend stores and serves them; web and phone maps show markers and today's trail; an animal leaving its paddock raises an alert.

**Architecture:** New device endpoint `POST /api/v1/ingest/positions` writes `device_positions`; a paddock alarm service reads stored fixes and reuses the alert lifecycle. The simulator adds positions to its normal reading stream, so buffering and resend come free.

**Tech Stack:** Java 21 / Spring Boot, JdbcTemplate, PostgreSQL + PostGIS, React + maplibre-gl 4, Flutter + maplibre_gl, vitest, flutter_test.

**Spec:** `docs/superpowers/specs/2026-12-25-iot-simulator-part3-gps-design.md`

## Global Constraints

- Work only in `C:\D\Project\bumi-gps`, branch `feat/iot-gps`. Never switch or commit in another folder. No push.
- Migration is `041_iot_positions.sql`; before adding it, check every branch and `C:\D\Project\bumi-*` for a higher number.
- Advisory only: no commands to devices. HTTP only.
- No user-visible text in code: web `frontend/src/i18n/{en,id}.ts`, phone `mobile/lib/l10n/app_{en,id}.arb`.
- Existing scenarios other than `full_farm`, sensor screens, aggregation and irrigation numbers do not change.
- Simulator code imports no Spring and no database classes.
- Fix interval: collar 60 s, tractor 30 s. Outside = distance > max(accuracyM, 5 m). Open after 3 outside, resolve after 3 inside. Stale = no fix for 15 min. Maps refresh every 15 s.
- Alert: code `PADDOCK_EXIT`, severity `WARNING`, `zone_id` null, dedup key `<farmId>:PADDOCK_EXIT:<animalId>`.
- Integration tests run only with `BUMI_IT_DB_URL/USER/PASSWORD` set (`scripts/scratch-db.sh`, `scripts/scratch-db.env`). A skipped test is not a pass: check the surefire "Skipped" count. Do not reset a scratch database another session is using.

## Review Focus

1. A late bulk upload after lost signal: old fixes must not open or close an alert, and the trail shows them in time order (Tasks 3, 4).
2. Collar moved from one cow to another: the new cow must not inherit the old cow's trail or outside fixes (Tasks 3, 4).
3. A farm with no trackers, or a tracker that never sent a fix: maps work, no marker, no crash (Tasks 3, 6, 7).
4. "Today" is the farm's day, not UTC: a 23:30 Jakarta fix is not in tomorrow's trail (Task 3).
5. A fix with huge or missing accuracy (bad GPS): missing counts as 0; accuracy above 100 m is ignored by the alarm (Task 4).

---

### Task 1: Schema, device types, attach

**Files:**
- Create: `supabase/migrations/041_iot_positions.sql`
- Modify: `backend/src/main/java/com/bumi/agropastura/iot/DeviceService.java` (`attach`, `TARGET_NAME`), `dto/IotDtos.java` (`AttachRequest` pattern), `iot/SensorViewService.java` (`sensors`)
- Test: `backend/src/test/java/com/bumi/agropastura/iot/GpsAttachTest.java` (extends `SensorViewApiBase`)

**Interfaces:**
- Produces: table `device_positions(id bigserial, farm_id uuid, device_id uuid, ts timestamptz, received_at timestamptz default now(), lat double precision, lon double precision, accuracy_m double precision null, source text)`; target types `animal`, `equipment`; device types `ANIMAL_COLLAR`, `TRACTOR_TRACKER`.

- [ ] **Step 1: Write failing tests** in `GpsAttachTest`:
  - `collarAttachesToAnimalAndTrackerToTractor`: attach returns `targetName` = ear tag, and equipment name.
  - `foreignFarmAnimalIsRefused`: `AccessDeniedException`.
  - `wrongPairingIsRefused`: `IllegalArgumentException` for a soil probe to an animal, a collar to a zone, a collar to equipment, a tracker to equipment of category `pump`.
  - `positionsAreAppendOnly`: update and delete on `device_positions` throw; `lat=91` insert throws; second `(device_id, ts)` violates the unique key.
  - `trackerIsNotASensorPlace`: `GET /farms/{id}/sensors` result is unchanged after attaching a collar.
- [ ] **Step 2: Run** `mvn -q -f backend/pom.xml test -Dtest=GpsAttachTest` — expect FAIL.
- [ ] **Step 3: Write the migration.** Follow `023_iot_devices.sql` (constraint swap, `device_types` + version 1 insert) and `021_equipment_operations.sql` (append-only trigger `forbid_mutation`, RLS `field_operator` select, grant). Checks: lat -90..90, lon -180..180, `accuracy_m >= 0`; unique `(device_id, ts)`; index `(farm_id, ts)`. Both types: channels = the hourly `battery_v` entry only, `sample_interval_s` 3600, `stale_after_min` 180, battery `{"v_min":3.3,"v_max":4.2}` (position timing lives in the simulator, so device health does not flag trackers between battery readings).
- [ ] **Step 4: Attach rules.** `attach(UUID, UUID, AttachRequest)` keeps its signature. Cases `animal` → `lvs_animals`, `equipment` → `equipment`. Pairing: `ANIMAL_COLLAR` only to `animal`; `TRACTOR_TRACKER` only to `equipment` with category `tractor` or `vehicle`; all other types to neither. `TARGET_NAME` gains `animal` → `tag`, `equipment` → `name`. `SensorViewService.sensors` excludes both target types.
- [ ] **Step 5: Run** `mvn -q -f backend/pom.xml test -Dtest='GpsAttachTest,DeviceApiTest,SensorViewApiTest,DeviceHealthApiTest,IotSchemaTest,IotDeviceSchemaTest'` — expect PASS, 0 skipped.
- [ ] **Step 6: Commit** `feat(iot): positions table, collar and tractor tracker types`

### Task 2: Position ingest

**Files:**
- Create: `iot/ingest/PositionFix.java`, `iot/ingest/PositionIngestService.java`
- Modify: `iot/ingest/IngestController.java`, `iot/ingest/IngestWebConfig.java` (add `POSITIONS_PATH` to filter and interceptor), `security/SecurityConfig.java` (permitAll)
- Test: `backend/src/test/java/com/bumi/agropastura/iot/ingest/PositionIngestTest.java` (mirror `IngestTest`)

**Interfaces:**
- Produces: `record PositionFix(String deviceSerial, OffsetDateTime ts, Double lat, Double lon, Double accuracyM)`; `record PositionRequest(List<PositionFix> positions)`; `IngestResult PositionIngestService.ingest(Device d, List<PositionFix> fixes, Instant now)`; `IngestWebConfig.POSITIONS_PATH = "/api/v1/ingest/positions"`.

- [ ] **Step 1: Write failing tests:** valid batch of 2 → `accepted 2`, rows stored with `source=simulated`; same batch again → `duplicates 2`; rejection reasons `device_mismatch`, `not_a_tracker` (soil probe key), `missing_timestamp`, `missing_position`, `out_of_range` (lat 91, lon 181, accuracy -1), `future_timestamp`, each not stored; no key / wrong key → 401 without a JWT; body over `IngestBodyLimitFilter.MAX_BYTES` → 413; 0 fixes or more than `max_batch` → 400.
- [ ] **Step 2: Run** `mvn -q -f backend/pom.xml test -Dtest=PositionIngestTest` — expect FAIL.
- [ ] **Step 3: Implement.** Limits and future skew come from the same `telemetry_aggregation` config as `IngestService`. Insert with `on conflict (device_id, ts) do nothing`. Tracker = type code `ANIMAL_COLLAR` or `TRACTOR_TRACKER`.
- [ ] **Step 4: Run** `-Dtest='PositionIngestTest,IngestTest,IngestBodyLimitFilterTest'` — expect PASS.
- [ ] **Step 5: Commit** `feat(iot): position ingest endpoint`

### Task 3: Read API

**Files:**
- Create: `iot/PositionController.java`, `iot/PositionViewService.java`, `dto/PositionDtos.java`
- Test: `backend/src/test/java/com/bumi/agropastura/iot/PositionApiTest.java` (extends `SensorViewApiBase`, fixed clock `NOW`)

**Interfaces:**
- Produces: `GET /api/v1/farms/{farmId}/positions` → `List<TrackerDto>`; `GET /api/v1/farms/{farmId}/positions/{deviceId}/track` → `List<FixDto>`.
  - `record FixDto(OffsetDateTime ts, double lat, double lon, Double accuracyM)`
  - `record TrackerDto(UUID deviceId, String kind /* "animal"|"tractor" */, UUID subjectId, String label, FixDto latest, BigDecimal batteryV, boolean stale, boolean outside)`

- [ ] **Step 1: Write failing tests:** lists attached trackers only, `latest` null when no fix (and `stale` true); label = tag / equipment name; battery = newest measured `battery_v`; `stale` true at 16 min, false at 14; `outside` true only with an `OPEN` or `ACKNOWLEDGED` `PADDOCK_EXIT` alert for that animal; fixes from before the current attachment appear in neither `latest` nor track; track is oldest first even when inserted out of order; with `NOW` = 00:20 10 March Jakarta, a 23:30 9 March fix is not in the track; non-member → 403; device of another farm → 403; farm with no trackers → `[]`.
- [ ] **Step 2: Run** `-Dtest=PositionApiTest` — expect FAIL.
- [ ] **Step 3: Implement** with `JdbcTemplate`; role check `guard.require(..., Role.FIELD_OPERATOR)` as in `SensorController`; farm day from `farms.timezone`; fixes always filtered `ts >= lower(current attachment)`.
- [ ] **Step 4: Run** `-Dtest=PositionApiTest` — expect PASS.
- [ ] **Step 5: Commit** `feat(iot): read latest positions and today's track`

### Task 4: Paddock alarm

**Files:**
- Create: `iot/PaddockAlarmService.java`
- Modify: `iot/ingest/IngestController.java` (call after ingest)
- Test: `backend/src/test/java/com/bumi/agropastura/iot/PaddockAlarmTest.java`

**Interfaces:**
- Consumes: `device_positions`; `AlertPlanApplier.apply`, `AlertLifecycle.plan` — use them as `fertilizer/FertilizerExpiryAlerts.java` does, with `zoneId` and `runId` null.
- Produces: `static final String CODE = "PADDOCK_EXIT"`; `void evaluate(Device d, Instant now)`; `void sweep()`; alert details `{animalId, animalTag, blockId, paddockName}`; English message `Animal <tag> has left paddock <name>`.

- [ ] **Step 1: Write failing tests** (block geometry inserted as a current `spatial_feature_versions` row, subject_type `block`):
  - 3 inside then 2 outside → no alert; third outside → one `OPEN` alert with the details above; 3 more → still one, `occurrence_count` 1.
  - A fix 4 m outside with accuracy 3 → counts inside. Accuracy above 100 → the fix is skipped. Null accuracy → 0.
  - outside, outside, inside, outside, outside → no alert.
  - Never 3 inside since the grazing row's `created_at` → no alert.
  - 3 inside after open → `RESOLVED`. User resolves while outside → no new alert until 3 inside then 3 outside.
  - Newest fix older than 15 min → nothing opens or resolves.
  - Collar moved to another cow: old fixes do not arm or open for the new cow.
  - No open grazing row, or no block shape → nothing.
  - `sweep()` resolves when: grazing exited, herd moved to another block, animal not `active`, animal's group changed, collar detached, shape no longer current. A silent collar stays `OPEN`.
  - A failure inside `evaluate` still returns 200 from position ingest with the fixes stored.
- [ ] **Step 2: Run** `-Dtest=PaddockAlarmTest` — expect FAIL.
- [ ] **Step 3: Implement.** Stateless, from stored fixes. `evaluate`: `select ... for update` on the animal row (no double open); `since = max(grazing.created_at, attachment start, last resolved_at of this animal's alert)`; take the newest 200 fixes after `since` with accuracy ≤ 100 or null; `inside = ST_Distance(geom::geography, point::geography) <= greatest(coalesce(accuracy_m,0),5)`. Armed = any 3 consecutive inside. Open = no live alert, armed, newest 3 outside. Resolve = live alert and newest 3 inside. Call `evaluate` from the controller after the ingest transaction commits, inside try/catch with a warn log. `sweep()` is `@Scheduled(fixedDelayString = "PT5M")`, gated by `bumi.jobs.enabled`.
- [ ] **Step 4: Run** `-Dtest='PaddockAlarmTest,PositionIngestTest'` then the whole backend `mvn -q -f backend/pom.xml test` — expect PASS.
- [ ] **Step 5: Commit** `feat(iot): paddock exit alarm`

### Task 5: Simulator and dev seed

**Files:**
- Create: `simulator/SimPosition.java`, `simulator/farm/Mover.java`, `simulator/farm/sensors/CollarSensor.java`, `simulator/farm/sensors/TractorSensor.java`, `backend/src/main/resources/sim/types/ANIMAL_COLLAR.yaml` (`interval_s: 60`), `TRACTOR_TRACKER.yaml` (`interval_s: 30`), `supabase/seed/012_gps_iot_devices_seed.sql`
- Modify: `simulator/SimReading.java`, `HttpIngestSink.java`, `ScenarioLoader.java`, `SimulatorMain.java`, `farm/VirtualDevice.java`, `farm/Sensors.java`, `farm/DeviceType.java` (allow no channels), `sim/scenarios/full_farm.yaml`
- Test: `simulator/farm/MoverTest.java`, `simulator/HttpIngestSinkTest.java`, `SimulatorMainTest.java`, `farm/FullFarmTest.java`, `iot/DeviceTypeFilesTest.java`

**Interfaces:**
- Consumes: the positions endpoint of Task 2.
- Produces: `record SimPosition(double lat, double lon, double accuracyM)`; `SimReading` gains last component `SimPosition position` (keep the 7-argument constructor; position rows use channel `"position"`, `value` null); `interface Mover extends Sensor { SimPosition position(Instant ts, Escape escape); record Escape(Instant from, Instant to) {} }` (`escape` null = none; `sample` returns an empty map).

- [ ] **Step 1: Write failing tests:**
  - `MoverTest`: same seed and time → same fix, whatever was asked before; collar without escape stays inside its square for 7 days at 60 s steps, including noise; consecutive fixes are less than 60 m apart; night movement (19:00–05:00 local) is smaller than day movement; with escape it is at least 30 m outside at mid-window and back inside after; tractor is at the shed (within 10 m) at 03:00 and inside the field (with noise margin) at 09:00.
  - `HttpIngestSinkTest`: a mixed batch posts readings to `/ingest` and positions to `/ingest/positions` (body `{"positions":[{deviceSerial,ts,lat,lon,accuracyM}]}`), results are summed; positions never appear in the readings body; a readings-only batch makes one request.
  - `VirtualDevice`: silence emits no position; offline delivers it at the window end.
  - `SimulatorMainTest`: `--escape=SIM-COL-01` outside live mode, or naming a non-collar, is a usage error.
- [ ] **Step 2: Run** `-Dtest='MoverTest,HttpIngestSinkTest,SimulatorMainTest'` — expect FAIL.
- [ ] **Step 3: Implement movement** as pure functions of (seed, ts). Params — collar: `lat, lon` (paddock centre), `half_m`, `herd_seed` (shared so cows stay together, ±8 m apart); tractor: `shed_lat, shed_lon, field_lat, field_lon, width_m, height_m`. Tractor works 07:00–11:00 and 13:00–16:00 farm time, about 2 m/s, back and forth in rows. Noise ±2 m, accuracy 3–5 m.
- [ ] **Step 4: Faults and options.** Event type `escape` (collar only, farm engine). Live random faults of a collar may also pick `escape` (keep the other devices' fault list and draws unchanged). `--escape=<serial>` (live only) adds an escape from now to now + 20 min. The sink derives the positions URL as the ingest URL + `/positions`.
- [ ] **Step 5: Seed.** Block `PADDOCK-1` "Pasture paddock" (`d0000000-0000-0000-0000-000000000011`), 100 × 100 m UTM 32748 envelope `(788100, 9234980, 788200, 9235080)`, with hierarchy node and current feature version written like `003_gis_dev_seed.sql`; 5 animals `COW-01`..`COW-05` in group `00000000-0000-0000-0012-000000000101`; one open grazing row; devices `SIM-COL-01`..`05` (keys `bk_dev_sim_col_01`…) and `SIM-TRK-TR01` (`bk_dev_sim_trk_tr01`) attached from 30 days back, tracker on `TR-01`. All `on conflict do nothing`. Get paddock and field centres with `select st_astext(st_transform(st_setsrid(st_point(788150,9235030),32748),4326))` and put them in `full_farm.yaml`. Check no other branch added a `012_` seed.
- [ ] **Step 6: Run** `mvn -q -f backend/pom.xml test` — expect PASS; update `FullFarmTest` / `DeviceTypeFilesTest` counts for the 2 new types and 6 devices only.
- [ ] **Step 7: Commit** `feat(sim): moving cow collars and tractor tracker`

### Task 6: Web map and alert text

**Files:**
- Create: `frontend/src/components/map/useTrackerLayer.ts`, `TrackerCard.tsx`, `trackers.ts`, `trackers.test.ts`, `TrackerCard.test.tsx`, `frontend/src/lib/alertText.ts`
- Modify: `components/map/FarmMapView.tsx` (hook, toggle, card only), `api/client.ts`, `types/`, `lib/format.ts` (`PADDOCK_EXIT` label), `ActionQueue.tsx`, `AlertsPanel.tsx`, `Dashboard.tsx`, `i18n/en.ts`, `i18n/id.ts`

**Interfaces:**
- Consumes: Task 3 DTOs (same field names in TypeScript).
- Produces: `api.positions(farmId): Promise<Tracker[]>`, `api.track(farmId, deviceId): Promise<Fix[]>`; `trackerState(t: Tracker): 'outside' | 'stale' | 'ok'` (outside wins); `trailGeoJson(fixes: Fix[])`; `alertText(alert, locale): string` (for `PADDOCK_EXIT` builds from `details`, otherwise `alert.message`).

- [ ] **Step 1: Write failing tests:** `trackerState` three cases and outside-over-stale; trackers without `latest` give no marker; `trailGeoJson` of 0 or 1 fix has no line; `TrackerCard` shows label, last seen, battery, outside warning in `en` and `id`; `alertText` in both languages.
- [ ] **Step 2: Run** `npm --prefix frontend test -- trackers TrackerCard` — expect FAIL.
- [ ] **Step 3: Implement.** Markers are `maplibregl.Marker` elements (cow / tractor, grey when stale, warning token when outside, with accessible label); trail is one GeoJSON source and line layer, re-added after a basemap/style change; poll every 15 s while mounted and the tab is visible; a failed poll keeps the last markers; farm change clears markers, trail and selection; toggle hides them.
- [ ] **Step 4: Run** `npm --prefix frontend test` and `npm --prefix frontend run build` — expect PASS.
- [ ] **Step 5: Commit** `feat(web): animals and tractor on the farm map`

### Task 7: Phone map and alert text

**Files:**
- Create: `mobile/lib/features/map/trackers.dart` (model, state, source provider), `tracker_layer.dart`, `mobile/test/trackers_test.dart`
- Modify: `features/map/farm_map_screen.dart`, `core/network/api_client.dart`, `core/network/api_models.dart` (`AlertItem.details`), `core/theme/enum_formatter.dart` (`PADDOCK_EXIT`), `features/alerts/alerts_screen.dart`, `alert_summary_card.dart`, `l10n/app_en.arb`, `app_id.arb` (regenerate with `flutter gen-l10n`)

**Interfaces:**
- Consumes: Task 3 DTOs.
- Produces: `ApiClient.positions(String farmId)`, `ApiClient.track(String farmId, String deviceId)`; `Tracker.fromJson`; `TrackerState trackerState(Tracker t)`; `String alertText(AppLocalizations l10n, AlertItem a)`.

- [ ] **Step 1: Write failing tests** (override the source provider, as `sensors_test.dart` does): JSON with null `latest` parses; state cases; offline shows the localized "positions need a connection" note and no markers; the card shows label, last seen, battery, outside warning; `alertText` in both languages; a cached alert without `details` falls back to `message`.
- [ ] **Step 2: Run** `flutter test test/trackers_test.dart` in `mobile` — expect FAIL.
- [ ] **Step 3: Implement.** Separate GeoJSON sources for markers and trail with circle + symbol layers, added after `_draw`, re-added on basemap change; tap marker → card + trail; toggle with the other layer chips; poll every 15 s only while the screen is visible and the app is in the foreground; no local caching.
- [ ] **Step 4: Run** `flutter analyze` and `flutter test` — expect no new issues, PASS.
- [ ] **Step 5: Commit** `feat(mobile): animals and tractor on the farm map`

### Task 8: End to end and docs

**Files:**
- Modify: `about_project.md`

- [ ] **Step 1: Run for real** on a scratch database with `BUMI_SIM_FARM=1 bash scripts/scratch-db.sh`: start the backend, run the simulator with `--scenario=sim/scenarios/full_farm.yaml --mode=live --backfill-days=1 --fault-rate=0 --escape=SIM-COL-01`. Expect: no rejections, 6 trackers on the web map with trails, one `PADDOCK_EXIT` alert that later resolves. Check the phone screen on an emulator if one is available; if not, say so.
- [ ] **Step 2: Update `about_project.md`:** explain in detail (devices, endpoint, tables, alarm rules, maps, simulator options) in the top part; remove the "IoT simulator, part 3" todo line; add follow-up todos: push notification for alerts, position clean-up, tracker assignment screen, web history for farm-level alerts.
- [ ] **Step 3: Commit** `docs: IoT simulator part 3`
