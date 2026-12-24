# IoT Part 2 (Sensor Screens) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A Sensors page on web and phone showing what each place measures now and over time, plus tank and cold room management.

**Architecture:** Read-only backend queries (newest raw reading for cards, `telemetry_features` for charts) with warning limits in one backend class. Web adds a view and a drawer; phone adds a screen cached through `cached_docs`. No migration.

**Tech Stack:** Java 21 / Spring Boot / JdbcTemplate; React + TypeScript + Recharts; Flutter + Riverpod + sqflite + `fl_chart`.

**Spec:** `docs/superpowers/specs/2026-12-24-iot-simulator-part2-screens-design.md` (the warning-limit table and value rules are there; not repeated).

## Global Constraints

- Branch `feat/iot-sensor-screens`. `main` has an uncommitted alert-type fix (`types/api.ts`, `ActionQueue*`, `App.tsx`, `about_project.md`): commit it first, alone. Leave `docs/phase1-hardening-brief.md` untouched.
- Read routes need `Role.FIELD_OPERATOR`, writes `Role.MANAGER`; another farm's target answers like an unknown one (403).
- No actuator or control endpoints. No notifications or stored alerts.
- No user-facing text in components or Dart files: web `frontend/src/i18n/{en,id}.ts`, phone `mobile/lib/l10n/app_{en,id}.arb`.
- Colour never alone: every level also has a text label.

Paths: `IOT` = `backend/src/main/java/com/bumi/agropastura/iot`, `BT` = `backend/src/test/java/com/bumi/agropastura`.
Backend tests: `bash scripts/scratch-db.sh && source scripts/scratch-db.env`, then in `backend/`: `mvn test "-Dtest=Name"`. Web: `npm test`, `npm run build`. Phone: `flutter test`, `flutter analyze`.

## Review Focus

1. A place with no readings, or only old ones: grey "no data", never green (Task 2).
2. "Today's total" at local midnight uses the farm time zone, not UTC (Task 2).
3. Unknown channel or range on history: 400, not an empty 200 or a 500 (Task 3).
4. A refresh fails on the web page: last values stay with a notice, not a blank page (Task 4).
5. Phone opened offline before any load: says there is nothing saved yet (Task 7).

---

### Task 1: Tanks, cold rooms, pumps API

**Files:** Create `IOT/PlaceController.java`, `IOT/PlaceService.java`, `backend/.../dto/PlaceDtos.java`; Test `BT/iot/PlaceApiTest.java` (setup as `BT/iot/DeviceApiTest.java`).

**Interfaces — Produces:** under `/api/v1/farms/{farmId}`:
`TankDto(UUID id, String code, String name, String contents, BigDecimal capacityL)`, `ColdRoomDto(UUID id, String code, String name)`, `PumpDto(UUID id, String code, String name)`.
`GET|POST /tanks`, `PATCH /tanks/{id}` (name, capacityL), `GET|POST /cold-rooms`, `PATCH /cold-rooms/{id}` (name), `GET /pumps`.

- [ ] Tests: `managerCreatesAndEdits` (201 then PATCH 200), `operatorReadsButCannotWrite` (GET 200, POST/PATCH 403), `foreignFarmRefused` (PATCH another farm's id → 403), `duplicateCodeIs409`, `badContentsAndBlankNameAre400`, `patchCannotChangeContents` (a `contents` field in PATCH is ignored), `pumpsListedPerFarm`.
- [ ] Run `-Dtest=PlaceApiTest`; FAIL (404).
- [ ] Implement with `JdbcTemplate`, every query filtered by `farm_id`; validation as in `IotDtos` (`code` 1–40, `name` 1–120, `capacityL` positive or null). `DuplicateKeyException` already maps to 409.
- [ ] Run; PASS. Commit `feat(iot): tank, cold room and pump endpoints`.

### Task 2: Sensor cards endpoint

**Files:** Create `IOT/SensorLimits.java`, `IOT/SensorViewService.java`, `IOT/SensorController.java`, `backend/.../dto/SensorDtos.java`; Test `BT/iot/SensorLimitsTest.java`, `BT/iot/SensorViewApiTest.java`.

**Interfaces — Produces:**
```java
public enum Level { OK, WARNING, CRITICAL, NONE }            // JSON: ok, warning, critical, none
static Level SensorLimits.level(String targetType, String channel, double value);
record SensorReadingDto(String channel, String unit, BigDecimal value, OffsetDateTime ts, boolean stale,
                        String level, String kind) {}        // kind: value | total | flag
record SensorPlaceDto(String targetType, UUID targetId, String name, String level, List<SensorReadingDto> readings) {}
GET /api/v1/farms/{farmId}/sensors -> List<SensorPlaceDto>
```
Place level = worst level of its non-stale readings, else `none`. Readings older than 7 days are omitted.

- [ ] `SensorLimitsTest`: one assertion on each side of every row in the spec table; limits are strict (`30` tank → OK, `29.9` → WARNING, `15` → WARNING, `14.9` → CRITICAL); `level("zone", "temp_c", 50)` → NONE.
- [ ] `SensorViewApiTest`: `newestReadingPerChannel`; `staleReadingHasNoLevel_andPlaceIsNone`; `worstFreshSensorWins` (two cold room sensors, 4 °C newer and 9 °C older but fresh → 9, critical); `summedChannelIsTodaysTotalInFarmTimezone` (farm `Asia/Jakarta`, reading at 23:50 and 00:10 local → only the second counts); `tankAndColdRoomWithoutSensorStillListed`; `batteryNotListed`; `missingQualityIgnored`; `otherFarmsPlacesAbsent`; `viewerNotOfFarmGets403`.
- [ ] Run; FAIL.
- [ ] Implement: constant number of queries whatever the device count (as `DeviceHealthService`); join `device_attachments` on `valid_during @> now()`, devices not retired; bound readings by `ts >= now - 7 days`; stale uses `device_type_versions.stale_after_min`. Names from the same tables as `DeviceService.TARGET_NAME`. Summed = channel's `agg` contains `sum`; flag = unit `flag`. Use the injected `Clock`.
- [ ] Run; PASS. Commit `feat(iot): sensor cards endpoint`.

### Task 3: History endpoint

**Files:** Modify `IOT/SensorViewService.java`, `IOT/SensorController.java`, `dto/SensorDtos.java`; Test `BT/iot/SensorHistoryApiTest.java`.

**Interfaces — Produces:**
```java
record SensorPointDto(OffsetDateTime start, BigDecimal mean, BigDecimal min, BigDecimal max,
                      BigDecimal total, BigDecimal minutesOn) {}
record SensorHistoryDto(String channel, String unit, String kind, String period, List<SensorPointDto> points) {}
GET /api/v1/farms/{farmId}/sensors/{targetType}/{targetId}/history?channel=&range=24h|7d|30d
```
`period` is `hour` (24h, 7d) or `day` (30d). Every period in the range has a point; a gap has all values null. `total` only for kind `total`, `minutesOn` only for `flag`.

- [ ] Tests: `hourlyFor24h_currentRevisionOnly`, `gapIsNullNotZero`, `dailyFor30d`, `totalAndFlagShapes`, `missingMinMaxStayNull`, `unknownRangeIs400`, `unknownChannelIs400`, `foreignTargetIs403`.
- [ ] Run; FAIL. Implement from `telemetry_features` with `is_current`, filtered by `farm_id`; channel must exist on a device type ever attached to that target. Run; PASS.
- [ ] Add the DTO ↔ TypeScript pairs to `BT/ContractTest.java` in Task 4 (types live there). Commit `feat(iot): sensor history endpoint`.

### Task 4: Web Sensors page

**Files:** Create `frontend/src/components/SensorsPage.tsx`, `SensorsPage.test.tsx`; modify `components/shell/AppShell.tsx` (`VIEWS`, `ICONS`; not in `SINGLE_FARM`), `App.tsx`, `api/client.ts`, `types/api.ts`, `i18n/en.ts`, `i18n/id.ts`, `BT/ContractTest.java`.

**Interfaces — Produces:** types `SensorPlace`, `SensorReading`, `SensorPoint`, `SensorHistory` mirroring the DTOs; `api.sensors(farmId)`, `api.sensorHistory(farmId, targetType, targetId, channel, range)`; `<SensorsPage farms={Farm[]} locale={Locale} onOpen={(farmId, place) => void} />`.

- [ ] Tests: `groupsByPlaceType_criticalFirst`, `showsLevelAsText`, `staleShownWithAgeAndNoLevel`, `emptyPlaceSaysNoSensor`, `noPlacesSaysSo`, `failedRefreshKeepsLastValues` (second fetch rejects → cards remain, error notice), `loadsEveryShownFarm`.
- [ ] Run `npm test`; FAIL.
- [ ] Implement with `components/ui` (`Card`, `Badge`, `EmptyState`, `Notice`, `SkeletonLoader`); refresh every 60 s, cleared on unmount; channel and place-type labels are i18n keys `sensors.channel.<channel>` and `sensors.place.<targetType>`.
- [ ] Run `npm test`, `npm run build`, `-Dtest=ContractTest`; PASS. Commit `feat(web): sensors page`.

### Task 5: Web history drawer and place forms

**Files:** Create `components/SensorDrawer.tsx`, `SensorDrawer.test.tsx`, `components/PlaceForm.tsx`; modify `SensorsPage.tsx`, `api/client.ts`, i18n.

**Interfaces — Consumes:** `api.sensorHistory`, Task 1 routes. **Produces:** `<SensorDrawer farmId place locale onClose />`; `<PlaceForm farmId kind={'tank'|'cold_room'} value? locale onSaved onClose />`.

- [ ] Tests: `rangeSwitchRefetches` (24h → 7d → 30d), `gapsAreNotDrawnAsZero` (chart data keeps null), `emptyRangeSaysNoData`, `managerSeesAddAndEdit`, `operatorDoesNot`, `savingRefreshesCards`, `serverErrorShownInForm` (409).
- [ ] Run; FAIL. Implement with `SlideOverDrawer`, `Modal`, `SegmentedTabs`, Recharts as in `ZoneWorkspace.tsx` (`connectNulls={false}`); role from `Farm.role`. Run `npm test` and build; PASS. Commit `feat(web): sensor history and tank forms`.

### Task 6: Attach to every target from Devices

**Files:** Modify `components/DeviceAdmin.tsx`, `DeviceAdmin.test.tsx`, `api/client.ts`, i18n.

- [ ] Test `attachOffersEveryTargetType`: choosing tank, cold room, pen, warehouse or pump lists that farm's rows and posts the matching `targetType`; `meterRole` is not sent for them.
- [ ] Run; FAIL. Implement using `api` calls for `/tanks`, `/cold-rooms`, `/pens`, `/inventory/warehouses`, `/pumps`, loaded when the attach action opens. Run; PASS. Commit `feat(web): attach sensors to any place`.

### Task 7: Phone Sensors screen

**Files:** Create `mobile/lib/features/sensors/{sensors_screen.dart,sensors_repository.dart}`; modify `core/network/api_client.dart`, `features/home/home_screen.dart`, `l10n/app_en.arb`, `app_id.arb`; Test `mobile/test/sensors_test.dart`.

**Interfaces — Produces:** `Future<SensorSnapshot> SensorsRepository.load(String farmId)` where `SensorSnapshot(List<Map<String,Object?>> places, DateTime loadedAt, bool offline)`; offline data is `cacheDocs(farmId, 'sensors', …)`.

- [ ] Tests: `showsCardsWithLevelText`, `offlineShowsSavedListWithLoadTime`, `offlineWithNothingSavedSaysSo`, `homeTileOpensSensors`, `noEditControls`; `l10n_parity_test.dart` passes.
- [ ] Run `flutter test`; FAIL. Implement following `features/stock/` patterns and `core/widgets`. Regenerate l10n (`flutter gen-l10n`). Run tests and `flutter analyze`; PASS. Commit `feat(mobile): sensors screen`.

### Task 8: Phone charts

**Files:** Create `features/sensors/sensor_detail_screen.dart`; modify `sensors_repository.dart`, `pubspec.yaml` (`fl_chart`), arb files; Test `mobile/test/sensors_test.dart`.

- [ ] Tests: `cardOpensDetail`, `rangeSwitchLoadsNewRange`, `gapBreaksTheLine`, `offlineSaysChartsNeedConnection`.
- [ ] Run; FAIL. `flutter pub add fl_chart`; implement one chart per channel (`FlSpot.nullSpot` for gaps). Run tests and analyze; PASS. Commit `feat(mobile): sensor charts`.

### Task 9: Live check and docs

**Files:** Modify `about_project.md`, `README.md`.

- [ ] `BUMI_SIM_FARM=1 bash scripts/scratch-db.sh`, start the backend and the web app, run `full_farm` in live mode. Sign-in needs the user's Supabase project: if the web app cannot sign in locally, check the two endpoints with a locally signed test token and say the screens were not checked in a browser.
- [ ] Expected: cards for every place with fresh values within 2 minutes; a chart shows points once an hour has closed.
- [ ] Full `mvn test`, `npm test`, `flutter test`. All pass.
- [ ] `about_project.md`: detailed section for part 2 and remove its todo line. Commit `docs: IoT sensor screens`.
