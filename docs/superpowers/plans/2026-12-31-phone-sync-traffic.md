# Phone Sync Traffic Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Status:** built and tested; not yet checked on a physical phone.

**Goal:** One request replaces the per-zone, per-herd and per-trip requests of a phone sync, refused records stop forcing a sync every two minutes, and a save no longer decodes every cached list.

**Architecture:** A new read endpoint returns the water, feeding and trip data of one farm in one answer. The phone writes that answer into the same three cached lists it uses today, so no screen changes. The timer asks "is there work that could really be sent?" instead of "is the queue non-empty?". `LocalDatabase` keeps decoded lists in memory until they are written again.

**Tech Stack:** Spring Boot (`JdbcTemplate`), Flutter + Riverpod, Dio, sqflite.

**Spec:** "Reduce phone sync traffic" in [about_project.md §4.2](../../../about_project.md#s-4-2). The decisions below complete it.

## What the code shows

- With Z zones, H herds and T trips, one sync sends `2Z + H + T` requests on top of about 20 fixed ones (`field_work_controller.dart:414-545`). A farm with 40 zones, 10 herds and 15 trips sends 105 extra requests after every save.
- Each herd request returns up to 500 events, only to learn whether the herd was fed today (`HerdEventService.java:111`). Each zone request returns five full snapshots with their calculation trace; the phone keeps six values.
- `SyncSchedule` syncs every 2 minutes while `queuedCount > 0`. That count includes refused records (`sync_status = 'conflict'`), refused photos, and records held behind a refused record of the same group. None of them can be sent, so one refused record means a full sync every 2 minutes until the person clears it.
- `load()` runs after every queued action and again after every sync. It decodes 24 cached lists each time, including the whole farm map.

## Decisions

1. **One endpoint with nullable parts:** `GET /api/v1/farms/{farmId}/phone-cache`. A part outside the caller's scope or module is `null`, never an empty list. This follows `GET /farms/{farmId}/overview`.
2. **No per-item fallback.** The per-zone, per-herd and per-trip calls are removed from the phone. Against a server without the route, the step fails, the cached lists stay, and "last full sync" does not move. **Deploy the server before the app.**
3. **The server sends only what the phone keeps:** the latest accepted snapshot with trimmed `inputs` and `outputs`, and no trace.
4. **One intended behaviour change:** today the phone looks for an accepted snapshot only among the five newest rows. The new query returns the newest accepted one however old it is. The card already shows its date.
5. **No migration, no new table, no seed change.** `ux_snapshots_latest`, `ux_field_readings_current` and `ix_livestock_events_group` already serve the queries.

## Global Constraints

- Farm access is checked first in every handler; ids are never taken from the request body.
- Unknown values stay `null`, never `0`.
- No user-facing strings change. If one becomes necessary, add it to both `app_en.arb` and `app_id.arb`.
- "Today" is the farm-local date, computed by the server and returned as `date`.
- Refused records keep counting in `queuedCount`, so the badges and the sync sheet do not change.

## Review Focus

1. A person with `water` scope but not `livestock` gets water data and `null` for the rest; their cached herds and trips are left alone. (Task 1, Task 2)
2. A zone with no reading today and no snapshot shows `—` and stays in "Still missing today". (Task 1, Task 2)
3. A feeding at 23:30 local time counts for that local day, not for the UTC day. (Task 1)
4. A photo whose report was refused does not keep the 2-minute sync alive. (Task 3)
5. A list written while another read of it is running must not leave the old list in memory. (Task 4)

---

### Task 1: Batch endpoint on the server

**Files:**
- Create: `backend/src/main/java/com/bumi/agropastura/phone/PhoneCacheDtos.java`
- Create: `backend/src/main/java/com/bumi/agropastura/phone/PhoneCacheService.java`
- Create: `backend/src/main/java/com/bumi/agropastura/phone/PhoneCacheController.java`
- Modify: `backend/src/main/java/com/bumi/agropastura/livestock/trip/TripService.java`
- Modify: `docs/api/openapi.json` (generated)
- Test: `backend/src/test/java/com/bumi/agropastura/phone/PhoneCacheApiTest.java`

**Interfaces:**
- Consumes: `FarmAccessGuard.require/effectiveScopes`, `ModuleConfigService.isEnabled(orgId, key)`, `HerdLedger.zone(farmId)`, `TripService.list/get`.
- Produces, as JSON for Task 2:

```java
public record PhoneCacheDto(LocalDate date, List<ZoneWaterDto> water, List<UUID> fedHerdIds, List<TripDto> trips) {}
public record ZoneWaterDto(UUID zoneId, MoistureDto reading, AcceptedDayDto snapshot) {}
public record MoistureDto(BigDecimal soilMoistureMm, String soilMoistureQuality) {}
public record AcceptedDayDto(LocalDate snapshotDate, boolean latestAccepted,
                             Map<String, Object> inputs, Map<String, Object> outputs) {}
```

- `reading` is `null` when nothing was recorded on `date`. A recorded reading without moisture is an object with null fields.
- `inputs` holds only the keys `sensor`, `soilMoistureMm`, `soilMoistureQuality`; `outputs` only `recommendedIrrigationMm`, `recommendations`. A key missing in the snapshot is left out. `latestAccepted` is always `true`.

- [ ] **Step 1: Write the failing tests.** Copy the setup of `FarmOverviewApiTest` (same annotations, users and two farms). Give farm 1 two active zones and one inactive zone, two herds, the timezone `Asia/Jakarta`, and the livestock module. Tests:
  - `returnsEveryActiveZoneOnceWithItsNewestAcceptedDay`: zone A has an accepted day, then six newer days that are not accepted, and a reading today with moisture 120. Expect `$.water.length()` = 2, A's `snapshot.snapshotDate` = the accepted day, `snapshot.trace` absent, `reading.soilMoistureMm` = 120.
  - `zoneWithoutDataIsNullNotZero`: zone B has `reading` = null and `snapshot` = null.
  - `fedHerdsUseTheFarmsOwnDay`: herd 1 has a `feeding` at farm-local 00:30 today (yesterday in UTC); herd 2 has one at 23:30 yesterday local, plus a `weighing`-type event today. Expect `$.fedHerdIds` = `[herd1]`.
  - `tripsCarryTheirDetail`: one draft trip with one paper. Expect `$.trips[0].papers.length()` = 1 and `$.trips[0]` equal to the body of `GET /livestock/trips/{id}`.
  - `partsOutsideScopeOrModuleAreNull`: a `water`-only member gets `water` filled, `fedHerdIds` and `trips` null; an owner with the livestock module switched off gets the same two nulls; a `map`-only member gets three nulls and status 200.
  - `refusesAnotherFarmAndAnotherOrganization`: 403 for both.

- [ ] **Step 2: Run and see them fail.**
  Run in `backend/` with `BUMI_IT_DB_URL`, `_USER`, `_PASSWORD` set (see `scripts/scratch-db.sh`): `mvn test -Dtest=PhoneCacheApiTest`
  Expected: failures with status 404. "Skipped" means the database variables are not set, which is not a pass.

- [ ] **Step 3: Add `List<TripDto> openDetails(UUID farmId)` to `TripService`**, `@Transactional(readOnly = true)`: the trips of `list(farmId, false)` in that order, each through `get(farmId, id, null)`. It still runs a few statements per trip; what disappears is the round trip and the access check per trip.

- [ ] **Step 4: Implement `PhoneCacheDto PhoneCacheService.build(UUID farmId, boolean water, boolean livestock)`**, `@Transactional(readOnly = true)`. A false flag gives null parts. Water is one statement for all zones and feeding is one statement for all herds; neither may loop over ids:

```sql
-- water: ? = farm-local today, farm id
select z.id, r.id as reading_id, r.soil_moisture_mm, r.soil_moisture_quality, s.snapshot_date, s.inputs, s.outputs
  from zones z
  left join field_readings r on r.zone_id = z.id and r.reading_date = ? and r.is_current
  left join lateral (select w.snapshot_date, w.inputs, w.outputs from water_balance_snapshots w
                      where w.zone_id = z.id and w.is_latest_accepted
                      order by w.snapshot_date desc limit 1) s on true
 where z.farm_id = ? and z.is_active order by z.code
-- feeding: ? = farm id, start of today, start of tomorrow in the farm's zone
select g.id from animal_groups g where g.farm_id = ? and exists (
  select 1 from livestock_events e where e.group_id = g.id and e.event_type = 'feeding'
     and e.observed_at >= ? and e.observed_at < ?) order by g.id
```

- [ ] **Step 5: Implement the controller**, `@GetMapping("/api/v1/farms/{farmId}/phone-cache") PhoneCacheDto get(Authentication, UUID farmId)`. First `guard.require(user, farmId, Role.FIELD_OPERATOR)`. `water` is true with scope `water` or `all`. `livestock` is true with scope `livestock` or `all` **and** the organization's `livestock` module enabled.

- [ ] **Step 6: Run the tests again.** `mvn test -Dtest=PhoneCacheApiTest,ContractTest,FarmOverviewApiTest`. Expected: all pass, none skipped.

- [ ] **Step 7: Regenerate the API file.** Run `mvn test -Dtest=OpenApiTest` with `BUMI_WRITE_API_DOCS=1`, then once without it. Expected: the second run passes and the diff shows only the new route and its types.

- [ ] **Step 8: Commit** `feat(api): one answer for the phone's per-zone, per-herd and per-trip data`

---

### Task 2: Use the endpoint on the phone

**Files:**
- Create: `mobile/lib/features/work/phone_cache.dart`
- Modify: `mobile/lib/core/network/api_client.dart`
- Modify: `mobile/lib/features/work/field_work_controller.dart:414-443, 485-497, 528-545`
- Modify: `mobile/lib/features/home/today_logic.dart` (remove `fedOn`)
- Test: `mobile/test/phone_cache_test.dart`

**Interfaces:**
- Consumes: the JSON of Task 1; `waterAdviceDoc(...)`, unchanged.
- Produces:
  - `Future<Map<String, Object?>> ApiClient.phoneCache(String farmId)`
  - `Future<void> pullPhoneCache({required ApiClient api, required LocalDatabase db, required String farmId, required String syncedAt})`

- [ ] **Step 1: Write the failing tests**, using an `ApiClient` with a counting `httpClientAdapter` (pattern: `work_order_paging_test.dart`) and an in-memory `LocalDatabase`:
  - `one request fills all three lists`: two zones, one fed herd, one trip. Expect one request to `/farms/f/phone-cache`; `water_advice` has two rows, and zone 1 has `moistureMm` 120, `readingDate` = `date`, `recommendedMm` 8; `herd_fed` = `[{'id': 'h1', 'date': '2026-04-01'}]`; the `trip` row carries `syncedAt`.
  - `a zone without data stays unknown`: `reading` and `snapshot` null give `moistureMm` null, `moistureQuality` 'missing', `readingDate` null, `recommendedMm` null.
  - `a null part keeps what was cached`: seed `trip` and `herd_fed`, answer with both null, expect the seeded rows unchanged.
  - `an empty part clears the list`: seed `trip`, answer `trips: []`, expect no rows.
  - `an older server keeps the cache and reports the failure`: a 404 throws `DioException` and all three lists are unchanged.

- [ ] **Step 2: Run and see them fail.** In `mobile/`: `flutter test test/phone_cache_test.dart`. Expected: compile error, `pullPhoneCache` not defined.

- [ ] **Step 3: Implement `phoneCache` and `pullPhoneCache`.** Pass each water row to `waterAdviceDoc(zoneId:, today: answer['date'], reading:, snapshots: [?snapshot])`. Use `date` for `herd_fed` too, not the phone's clock.

- [ ] **Step 4: Replace the three loops in `_syncOnce`** with one `SyncStep('phone_cache', ...)` where `water_advice` is now. Run it when either old condition holds: crop scope, water scope and one of the two crop modules; or livestock scope and the livestock module. Do not wrap it in a catch: a failure must show as an incomplete sync.

- [ ] **Step 5: Delete what is now unused:** `ApiClient.zoneReading`, `zoneSnapshots`, `herdEvents`, `trip`, and `fedOn`. The three loops were their only callers. Leave the `'fedOn'` key in `ops_forms.dart`; it is an unrelated request field.

- [ ] **Step 6: Run** `flutter analyze` and `flutter test test/phone_cache_test.dart test/today_test.dart test/field_work_test.dart test/work_screens_widget_test.dart`. Expected: no issues, all pass.

- [ ] **Step 7: Commit** `perf(mobile): fetch water, feeding and trip data in one request`

---

### Task 3: Refused records do not force a sync

**Files:**
- Modify: `mobile/lib/core/sync/sync_engine.dart`, `mobile/lib/core/sync/attachment_uploader.dart:44-58`, `mobile/lib/features/shell/mobile_shell.dart:81-84`
- Test: `mobile/test/sync_engine_test.dart`

**Interfaces:**
- Produces, in `sync_engine.dart`:
  - `Set<String> unsentPhotoSubjects(List<SyncRecord> unsynced)`: the set the uploader builds today (group of `field_report`; own id of `fire_stop` and `mill_ticket`), moved here so both users share it.
  - `bool hasSendableWork(List<SyncRecord> unsynced, List<PendingAttachment> photos)`

- [ ] **Step 1: Write the failing tests** for `hasSendableWork`:

| Queue, oldest first | Expected |
|---|---|
| empty | `false` |
| one `pending` | `true` |
| one `failed` waiting for its retry | `true` |
| one `conflict` | `false` |
| `conflict` in group g, then `pending` in g | `false` |
| same, but the refused one has `holdOnRefusal: false` | `true` |
| `conflict` in g, then `pending` in group h | `true` |
| photo `pending`, no records | `true` |
| photo `rejected` | `false` |
| photo `pending` whose `field_report` is `conflict` | `false` |

- [ ] **Step 2: Run and see them fail.** `flutter test test/sync_engine_test.dart`. Expected: `hasSendableWork` not defined.

- [ ] **Step 3: Implement both functions**, following the group rule in `SyncEngine.flushQueue` (`syncGroupOf`, `holdsOnRefusal`). Use `unsentPhotoSubjects` in `AttachmentUploader.flush`, keeping the order in which it reads photos and records.

- [ ] **Step 4: Change the timer** in `mobile_shell.dart` so `waiting` reads `ref.read(fieldWorkProvider)` and returns `hasSendableWork(work.records, work.attachments)`. The 15-minute idle sync, the sync on return and "Sync now" do not change.

- [ ] **Step 5: Run** `flutter test test/sync_engine_test.dart test/rate_limit_sync_test.dart test/phone_safety_test.dart`. Expected: all pass.

- [ ] **Step 6: Commit** `fix(mobile): refused records no longer force a sync every two minutes`

---

### Task 4: Decode a cached list only when it changed

**Files:**
- Modify: `mobile/lib/core/db/local_database.dart` (`cacheDocs`, `readDocs`, `cacheZones`, `readCachedZones`, `clearCaches`, `deleteOwnQueue`, `clearAll`)
- Test: `mobile/test/local_database_cache_test.dart`

**Interfaces:** no signature changes. All callers of `readDocs` and `readCachedZones` benefit, so `FieldWorkController.load()` stays as it is.

- [ ] **Step 1: Write the failing tests:**
  - `a second read reuses the decoded rows`: `identical(first[0], second[0])` is true, for docs and for zones.
  - `changing a returned list does not change the next read`: clear the first result, read again, expect the full list.
  - `a write replaces what is read`: cache A, read, cache B, read gives B.
  - `farms and kinds do not mix`: same kind on two farms, two kinds on one farm.
  - `a write during a read wins`: start `readDocs` without awaiting it, await `cacheDocs(B)`, await the read; the next read gives B.
  - `clearing removes the memory too`: after `clearCaches()` the lists are empty but `fire_patrol:<owner>` is still readable; after `deleteOwnQueue()` that patrol is gone; after `clearAll()` everything is gone.
  - `a failed write does not hide the stored rows`: `cacheDocs` with two docs of the same id throws; the next read gives the old rows.

- [ ] **Step 2: Run and see them fail.** `flutter test test/local_database_cache_test.dart`. Expected: the first test fails on `identical`; the others may already pass and guard the change.

- [ ] **Step 3: Implement.** Keep a private map from `(farmId, kind)` to decoded rows, zones under a kind of their own, and a counter per key. A write raises the counter and drops the entry before and after its commit. A read stores its result only if the counter did not move meanwhile, and always returns a new list around the shared rows. Clearing methods do the same for every key they touch.

- [ ] **Step 4: Check that no caller changes a row it was given.** Review every hit of `git grep -n "readDocs(\|readCachedZones(" -- mobile/lib`. Copy the map first where one does.

- [ ] **Step 5: Run the whole phone suite.** `flutter analyze`, then `flutter test`. Compare failures with the same run on `main`; only failures that also exist there may remain.

- [ ] **Step 6: Commit** `perf(mobile): keep decoded lists in memory until they change`

---

### Task 5: Check on the phone and record it

**Files:** Modify `about_project.md`, `docs/superpowers/plans/README.md`, and the status line of this plan.

- [ ] **Step 1: Try it on the real phone** (no emulator) against a local server with the demo seed. Save one reading and count requests in the server log: one `/phone-cache`, no `/readings/`, `/snapshots`, `/events` or `/livestock/trips/`. Check that Home's water cards, "Still missing today" and Trips match the web. Then get one record refused, leave the app open 5 minutes, and see no sync in the log.
- [ ] **Step 2: Update `about_project.md`.** Put the endpoint, the sendable-work rule and the in-memory lists into §2.41 (summary and technical detail). Update route counts in Part 1 if they are stated there. Delete the finished item from §4.2. If the phone check was not done, say so in Part 3.
- [ ] **Step 3: Check the document** as `CLAUDE.md` rule 6 asks: unique headings and anchors, working links, balanced `<details>`.
- [ ] **Step 4: Commit** `docs: record the smaller phone sync`

## Not in this plan

- The fixed downloads of a sync (work orders, animals, stock, map and others) still run after every save. Skipping unchanged ones needs a version or `ETag` per list and is a separate decision.
- The web Today page also sends two requests per zone (`DailyAndComparison.tsx:327-334`).
