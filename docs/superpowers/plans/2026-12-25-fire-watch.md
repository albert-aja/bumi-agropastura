# Fire Watch Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Nearby satellite hot spots, a dry-day counter, and offline phone patrols with photo and GPS per stop.

**Architecture:** New backend package `com.bumi.agropastura.fire` (two scheduled sync jobs, patrol writes, one read API). Web gets a "Fire watch" page; phone gets a Home card, a Fire watch screen and patrol records on the existing sync and attachment queues.

**Tech Stack:** Java 21 / Spring Boot / MyBatis-Plus + `JdbcTemplate`, Postgres RLS, React + MapLibre, Flutter + Riverpod + sqflite.

**Spec:** `docs/superpowers/specs/2026-12-25-fire-watch-design.md`

## Global Constraints

- All user text in `frontend/src/i18n/{en,id}.ts` and `mobile/lib/l10n/app_{en,id}.arb`. Never literal text in components or Dart widgets.
- Migration is `supabase/migrations/034_fire_watch.sql`; re-check the number across branches before merge. RLS as in `036`: users select only.
- Tests never call NASA or Open-Meteo (`bumi.fire.enabled=false` and base URLs `http://127.0.0.1:1` in test properties).
- The FIRMS key never appears in logs, `last_error`, exceptions or responses.
- Never call a hot spot a confirmed fire. Never count missing rain data as dry.
- Radius `bumi.fire.radius-km=10`; hot spot job every `PT3H`; screens show 7 days; dry day `< 1 mm`; watch `>= 7`, high `>= 14`; backfill 60 days; max 3 photos per stop.
- Stop questions (keys): `smoke_or_fire`, `dry_fuel`, `firebreak_clear`, `water_usable`, `burning_nearby`.
- All `/fire` endpoints need role `field_operator`+ and the `field_ops` module (photo upload already needs it).
- Commands: Maven is `~/.m2/wrapper/dists/apache-maven-3.9.16/56ba1f9f/bin/mvn` (not on PATH), run in `backend/`; web `npm test && npm run build` in `frontend/`; phone `flutter gen-l10n && flutter analyze && flutter test` in `mobile/`.

## Review Focus

- Farm without coordinates or without a FIRMS key: no crash; screen names what is missing; dry days still shows.
- FIRMS answers 200 with a text error body ("Invalid MAP_KEY."): recorded as failed, never as "no hot spots".
- Phone photo queued before its stop has synced: it waits and uploads later, is not dropped as refused.
- Same patrol/stop sent twice, or a stop arriving after finish (queued offline before finish): no duplicate; a stop with `at <= finished_at` is accepted.
- Farm time zone ahead of UTC: "yesterday" and the dry-day count use the farm date.

## Shared API (all under `/api/v1/farms/{farmId}/fire`)

| Call | Body / result |
|---|---|
| `GET /summary` | `FireSummaryDto{dryDays:int, atLeast:boolean, level:"normal"\|"watch"\|"high"\|"unknown", asOf:date, hasCoordinates:boolean, hotspotsConfigured:boolean, lastFetchedAt, lastStatus, hotspots:HotspotDto[]}` |
| `HotspotDto` | `{id, source, acquiredAt, lat, lon, confidence, frp, distanceKm, bearing:"N".."NW"}` |
| `GET /patrols?limit=50` | `PatrolDto{id, startedBy, startedByName, startedAt, finishedAt, stopCount, smokeSeen:boolean}[]` |
| `GET /patrols/{id}` | `PatrolDetailDto{patrol:PatrolDto, stops:StopDto[]}` |
| `StopDto` | `{id, at, lat, lon, accuracyM, answers:Map<String,Boolean>, note, photos:AttachmentRefDto[]}` |
| `POST /patrols` | `{id, startedAt}` |
| `POST /patrols/{id}/stops` | `{id, at, lat?, lon?, accuracyM?, answers, note?, photoCount}` |
| `POST /patrols/{id}/finish` | `{at}` |

---

### Task 1: Schema and dry-day rule

**Files:** Create `supabase/migrations/034_fire_watch.sql`, `backend/src/main/java/com/bumi/agropastura/fire/DryDayCounter.java`; Test `backend/src/test/java/com/bumi/agropastura/fire/DryDayCounterTest.java`, `.../fire/FireSchemaTest.java` (follow `UnifyOpsSchemaTest`).

**Produces:**
- Tables: `fire_rain_days(farm_id, rain_date, rain_mm not null, fetched_at, pk(farm_id,rain_date))`; `fire_hotspots(id, farm_id, source, acquired_at, latitude, longitude, confidence, frp, distance_km, bearing, created_at, unique(farm_id,source,acquired_at,latitude,longitude))`; `fire_sync_status(farm_id pk, last_fetched_at, last_status check in ('ok','failed','skipped_no_coords','skipped_no_key'), last_error)`; `fire_patrols(id, farm_id, started_by, started_at, finished_at, unique(id,farm_id))`; `fire_patrol_stops(id, patrol_id, farm_id, at, latitude, longitude, accuracy_m, answers jsonb, note, created_at, fk(patrol_id,farm_id))`.
- `attachments.subject_type` check also allows `'fire_stop'`.
- `record DryDays(int days, boolean atLeast, String level)`; `static DryDays DryDayCounter.count(LocalDate today, Map<LocalDate,Double> rainMm)` — `rainMm` holds the day's value (max of Open-Meteo and measured); counting starts at `today-1`.

- [ ] **Step 1: Failing tests**

```java
// today = 2026-09-10
assertEquals(new DryDays(3, false, "normal"), count(today, Map.of(d(9),0.0, d(8),0.9, d(7),0.0, d(6),1.0)));
assertEquals(new DryDays(2, true, "normal"),  count(today, Map.of(d(9),0.0, d(8),0.0)));          // d(7) unknown
assertEquals(new DryDays(0, false, "normal"), count(today, Map.of(d(9),5.0)));
assertEquals(new DryDays(0, true, "unknown"), count(today, Map.of()));
assertEquals("watch", count(today, dryRun(7)).level());
assertEquals("high",  count(today, dryRun(14)).level());
```
Schema test: a second insert of the same hot spot key fails; `authenticated` cannot insert into `fire_patrols`; a user of another farm selects 0 rows.

- [ ] **Step 2:** `mvn -q test -Dtest='DryDayCounterTest,FireSchemaTest'` → FAIL.
- [ ] **Step 3:** Write migration and `DryDayCounter`.
- [ ] **Step 4:** Same command → PASS. **Step 5:** Commit `feat(fire): schema and dry-day rule`.

### Task 2: Rain history sync

**Files:** Create `fire/RainHistoryClient.java`, `fire/RainSyncService.java`, `fire/FireConfig.java`; Modify `application.yml`, test `application.properties`; Test `fire/RainSyncTest.java`.

**Consumes:** tables from Task 1; `DryDayCounter.count`; `bumi.weather.open-meteo.base-url/api-key`.
**Produces:** `Map<LocalDate,Double> RainHistoryClient.daily(double lat, double lon, ZoneId zone, int pastDays)` (query `daily=precipitation_sum&past_days=N&forecast_days=1&timezone=`; null values and today omitted); `void RainSyncService.sync(UUID farmId)`; `DryDays RainSyncService.dryDays(UUID farmId)` — merges `fire_rain_days` with `max(rainfall)` per day from `field_readings` (measured, quality not `missing`/`simulated`), date = farm time zone.

- [ ] **Step 1: Failing tests** (fake client bean, pattern of `WeatherApiTest`): `backfills60DaysWhenEmpty` (pastDays 60, later 3); `measuredRainMakesDayWet` (api 0, reading 4 → days stops there); `measuredZeroCountsWithoutCoordinates` (no coords, 2 readings of 0 → `days=2, atLeast=true`); `highSpellRaisesOneAlert` (14 dry days, run twice → one `FIRE_DRY_SPELL` WARNING, farm-level).
- [ ] **Step 2:** `mvn -q test -Dtest=RainSyncTest` → FAIL.
- [ ] **Step 3:** Implement. Schedule hourly `@Scheduled`, skip a farm whose yesterday is already stored; alert via `AlertPlanApplier.apply(farmId, null, date, null, plan, code -> farmId + ":FIRE_DRY_SPELL")` as in `FertilizerExpiryAlerts.check`; level below high resolves it.
- [ ] **Step 4:** PASS. **Step 5:** Commit `feat(fire): rain history and dry-spell alert`.

### Task 3: Hot spot sync

**Files:** Create `fire/FirmsClient.java` (with pure `parse`), `fire/Geo.java`, `fire/HotspotSyncService.java`; Test `fire/FirmsParserTest.java`, `fire/HotspotSyncTest.java`.

**Produces:** `record Detection(String source, OffsetDateTime acquiredAt, double lat, double lon, String confidence /* low|nominal|high */, Double frp)`; `static List<Detection> FirmsClient.parse(String source, String csv)`; `static double Geo.distanceKm(lat1,lon1,lat2,lon2)`, `static String Geo.bearing8(...)`, `static double[] Geo.bbox(lat, lon, km) // west,south,east,north`; `void HotspotSyncService.sync(UUID farmId)`.

- [ ] **Step 1:** Open the VIIRS attribute table linked from https://firms.modaps.eosdis.nasa.gov/api/area/ and confirm columns `latitude,longitude,acq_date,acq_time,confidence,frp` (confidence `l/n/h`, `acq_time` UTC `HHmm` with leading zeros possibly dropped). Parser reads by header name.
- [ ] **Step 2: Failing tests:** `parsesRows` (`acq_time` `"45"` → 00:45Z, `l` → `low`); `headerOnlyIsEmpty`; `textErrorBodyThrows` (`"Invalid MAP_KEY."`); `keyNotInErrorMessage`; sync: `dropsOutsideRadius` (9 km kept, 11 km dropped), `duplicateRunAddsNothing`, `alertsOncePerDayIgnoringLow`, `noKeyMarksSkipped`, `failureKeepsOldRows`.
- [ ] **Step 3:** `mvn -q test -Dtest='Firms*,HotspotSyncTest'` → FAIL.
- [ ] **Step 4:** Implement: URL `{base}/api/area/csv/{key}/{source}/{w},{s},{e},{n}/2` for `VIIRS_SNPP_NRT, VIIRS_NOAA20_NRT, VIIRS_NOAA21_NRT`; `@Scheduled(fixedDelayString="${bumi.fire.hotspot-interval:PT3H}")`; alert `FIRE_HOTSPOT` CRITICAL, dedup `farmId:FIRE_HOTSPOT:localDate`, message gives count and nearest distance.
- [ ] **Step 5:** PASS; commit `feat(fire): FIRMS hot spot feed`.

### Task 4: Patrol writes and photos

**Files:** Create `fire/PatrolService.java`, `fire/FireDtos.java`, `fire/FireController.java`; Modify `service/AttachmentService.java:62`, `dto/FieldOpsDtos.java:92` (regex adds `fire_stop`); Test `fire/PatrolApiTest.java`.

**Produces:** `void PatrolService.start(UUID farmId, StartPatrolRequest r, UUID user)`, `void addStop(UUID farmId, UUID patrolId, StopRequest r, UUID user)`, `void finish(UUID farmId, UUID patrolId, FinishRequest r, UUID user)`; records as in Shared API; controller POSTs return 204.

- [ ] **Step 1: Failing tests:** `resendIsNoOp`; `sameIdOtherFarmIs403`; `onlyStarterOrSupervisorAddsStops` (other operator 403); `stopAfterFinishTimeIs409` but `queuedStopBeforeFinishTimeAccepted`; `smokeWithoutNoteOrPhotoIs400`; `smokeRaisesCriticalAlert` (`FIRE_PATROL_SMOKE`, dedup `farmId:FIRE_PATROL_SMOKE:stopId`); `unknownAnswerKeyIs400`; `latWithoutLonIs400`; `photoUploadsToFireStop` and `fourthPhotoIs409`.
- [ ] **Step 2:** FAIL. **Step 3:** Implement; inserts use `on conflict (id) do nothing` then verify farm and owner. **Step 4:** PASS. **Step 5:** Commit `feat(fire): patrol API and stop photos`.

### Task 5: Read API

**Files:** Create `fire/FireQueryService.java`; Modify `fire/FireController.java`, `ContractTest.java`; Test `fire/FireReadApiTest.java`.

**Consumes:** `RainSyncService.dryDays`, `AttachmentService.refs(farmId,"fire_stop")`. **Produces:** the three GETs exactly as in Shared API; `startedByName` from `user_profiles.display_name`.

- [ ] **Step 1: Failing tests:** `summaryWithoutKeyOrCoords` (flags false, 200); `hotspotsNewestFirstLast7Days`; `otherFarmIs403`; `detailListsPhotos`; `moduleOffIsRefused`; contract entries for the five DTOs.
- [ ] **Step 2-4:** FAIL → implement → `mvn -q test` whole backend PASS. **Step 5:** Commit `feat(fire): read API`.

### Task 6: Web page

**Files:** Create `frontend/src/components/FireWatchPage.tsx`, `FireMap.tsx`, `lib/fire.ts`; Modify `App.tsx`, `components/shell/AppShell.tsx` (view `Fire`), `api/client.ts`, `types/api.ts`, `i18n/en.ts`, `i18n/id.ts`; Test `components/FireWatchPage.test.tsx`.

**Consumes:** Task 5 GETs; photo blobs via the existing `downloadBlob` helper (`api/client.ts:221`).
**Produces:** `api.fireSummary(farmId)`, `api.firePatrols(farmId)`, `api.firePatrol(farmId,id)`.

- [ ] **Step 1: Failing tests:** shows dry days with "at least" wording when `atLeast`; "unknown" level shows no number; missing-key message when `hotspotsConfigured=false`; missing-location message; disclaimer that levels are local defaults and hot spots are not confirmed fires; opening a patrol lists stops, "no location" for null lat, smoke badge.
- [ ] **Step 2-4:** `npm test` FAIL → implement (tile, hot spot list + map, patrol list → detail with map and photos; reuse `components/ui` and the map style of `mapGeometry.ts`) → `npm test && npm run build` PASS. Check `i18n` key parity test.
- [ ] **Step 5:** Commit `feat(web): fire watch page`.

### Task 7: Phone summary

**Files:** Create `mobile/lib/core/network/fire_models.dart`, `mobile/lib/features/fire/fire_screen.dart`, `fire_card.dart`; Modify `core/db/local_database.dart` (schema +1: `cached_fire_summary(farm_id pk, payload_json, synced_at)`), `core/network/api_client.dart`, `features/farm_context/farm_context_provider.dart` (pull like weather, failure ignored), `features/home/home_screen.dart`, both ARBs; Test `mobile/test/fire_test.dart`.

**Produces:** `FireSummary.fromJson`, `LocalDatabase.cacheFireSummary(farmId, json)`, `fireSummary(farmId)`, `FireScreen`.

- [ ] **Step 1: Failing tests:** model parses null fields; card shows dry days, level, hot spot count and fetch time from cache offline; `unknown` shows dash; upgrade from the previous schema version keeps queued records.
- [ ] **Step 2-4:** `flutter gen-l10n && flutter test` FAIL → implement → `flutter analyze && flutter test` PASS. **Step 5:** Commit `feat(mobile): fire summary`.

### Task 8: Phone patrol, offline

**Files:** Create `features/fire/patrol_controller.dart`, `patrol_screen.dart`, `stop_form.dart`; Modify `core/sync/sync_engine.dart` (`fire_patrol`, `fire_stop`, `fire_finish` → `appendOnly`), `core/sync/attachment_uploader.dart`, `features/fire/fire_screen.dart`, ARBs; Test `mobile/test/patrol_test.dart`.

**Consumes:** Task 4 POSTs; `gpsReaderProvider`, `photoCaptureProvider`, the enqueue code at `field_work_controller.dart:340`.
**Produces:** payload `{path, body, group: patrolId, holdOnRefusal: …}` — patrol start holds the group on refusal, stops do not; photos `subjectType: 'fire_stop'`, `subjectId: stopId`.

- [ ] **Step 1: Failing tests:** `startStopFinishQueueInOrder` with client UUIDs; `stopWithoutGpsSaves` and shows "no location"; `smokeNeedsNoteOrPhoto`; `maxThreePhotos`; `photoWaitsForItsStop` (stop record pending → uploader skips, stays pending); `unfinishedPatrolResumesAfterRestart`.
- [ ] **Step 2-4:** FAIL → implement → `flutter analyze && flutter test` PASS. **Step 5:** Commit `feat(mobile): offline fire patrol`.

### Task 9: Verify and document

**Files:** Modify `about_project.md`, `README.md` (env vars `BUMI_FIRMS_MAP_KEY`, `BUMI_FIRE_ENABLED`).

- [ ] **Step 1:** `scripts/scratch-db.sh` applies all migrations; all three test suites; record exact counts.
- [ ] **Step 2:** Run backend + web, open Fire watch, check EN and ID, light and dark.
- [ ] **Step 3:** `about_project.md`: new §2 section explaining every part in detail; remove the "Fire watch" todo line; add follow-ups (push/WhatsApp on smoke, per-org thresholds, FWI, patrol points).
- [ ] **Step 4:** Commit `docs: fire watch`.
