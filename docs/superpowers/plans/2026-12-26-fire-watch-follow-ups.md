# Fire Watch Follow-ups Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Prove fire watch works, then make it tell people about smoke and hot spots, fit each organization, check fixed patrol points every day, and show a fire weather index.

**Architecture:** Everything extends the existing `fire` package. Messages go through the existing `domain_events_outbox`: the handler only writes delivery rows, and a separate worker does the network calls. The fire weather index is a pure Java class fed by a daily weather table; the dry-day level stays the alert driver.

**Tech Stack:** Java 21 / Spring Boot 3.3, `JdbcTemplate`, Postgres 16 (Supabase migrations), React + TypeScript + Vitest, Flutter + Riverpod, Firebase Cloud Messaging (new).

**Spec:** No separate spec. Source: the five "Fire watch" items in `about_project.md` (§4.3), §2.59, and `docs/superpowers/specs/2026-12-25-fire-watch-design.md`. The decisions below fill the gaps.

## Resume here (stopped 2026-12-26, after Task 7)

**State: Tasks 1, 2, 4, 5, 6 and the code of Task 7 are done and merged to `main` (branch `feat/fire-watch-follow-ups`). Decisions below were approved by the owner. Tasks 8 to 11 are not started in the repository.**

Done (commits on the branch):
- `538bb94` Tasks 1 + 2: missing backend, web and phone tests; D10 fixed (hot spot alert uses nearest/count of all spots in range).
- `349dca4` Task 4: per-organization fire settings (`049_fire_settings.sql`, `FireSettingsService`, web card).
- `f61fdee` Task 5: smoke and hot spot events, recipients, message rows (`050_notifications.sql`, `notify/`).
- `c9a4d08` Task 6: Firebase HTTP v1 sender + `DeliveryWorker` (`BUMI_FCM_PROJECT`, `BUMI_FCM_CREDENTIALS`).
- Task 7 code: phone push (`mobile/lib/core/push/push_service.dart`, `features/notifications/push_widgets.dart`, profile tile, `/fire` route, 11 tests in `mobile/test/push_test.dart`). Debug APK builds without `google-services.json` (needs `--android-skip-build-dependency-validation` because the repo pins Gradle 9.1.0 and Flutter 3.50 wants 9.3.1; not caused by this plan).

- **Next action:** Task 8. A first draft exists outside the repository (session files `task8-wip/`: `056_fire_patrol_points.sql`, to be renamed `051`, `PatrolPointService.java`, `FireDtos.java` with `StopRequest.pointId`, point DTOs and `StopDto` point fields). The older WIP commit `cb219b0` on `feat/fire-watch-and-nfc` also has `056`, `057` (rename to `051`, `052`), `PatrolPointService`, the `PatrolService` point code, `FireWeatherIndex`, `FireWeatherSyncService`, `OpenMeteoFireWeatherClient` and `FireWeatherIndexTest`; copy from there (`git show cb219b0:<path>`) for Tasks 8 and 10, then write the tests the plan lists. Everything else on that WIP branch is superseded by this branch.
- **Still to do by an agent:** Task 8, Task 9, Task 10, Task 11 Step 1.
- **Waiting on a person:** FIRMS key and an Android phone (Task 3), Firebase project + `google-services.json` + real phone-to-phone check (Task 7 Steps 1 and 4), confirmed Indonesian class limits and BMKG comparison (Task 11 Steps 2 and 3).
- **Known failures not from this plan:** backend 13 (ApiFlowTest 2, ContractTest 3, EquipmentApiTest 1, FertilizerApiTest 1, NutrientApiTest 4, FieldOpsApiTest 1, GisApiTest 1); phone `crop_treatment_test` "harvest form warns for a held zone and still saves".

Known from reading the code, not from running it:
- `HotspotSyncService.alert()` builds the message from the new detections only, which causes fault D10. Task 1 proves it with a test, then fixes it.
- `AlertPlanApplier.apply` returns nothing. To publish an event with an alert, use the stop id or the hot spot id, as Task 5 says, not the alert id.
- `DomainEventPublisher.publish` must run inside a transaction and stores one event per type and aggregate id.
- `DomainEventHandler`s run inside the dispatcher's batch transaction, so they must not call the network.
- There are no user phone numbers and no push code or Firebase files in the repository.

Reported by another session, not checked here: the existing fire tests passed in the full server run on `a45f69a`.

Not confirmed from a source, so check while building: the FIRMS CSV column names (Task 3), the FWI test row and the equator day-length factors (Task 10), the Indonesian class limits (Task 11).

## Todo item to task

| Todo item | Tasks | Order | Needs a person |
|---|---|---|---|
| Verify before use | 1, 2, 3 | 1st | FIRMS key, an Android phone |
| Settings per organization | 4 | 2nd | no |
| Push or WhatsApp | 5, 6, 7 | 3rd | Firebase project |
| Fixed patrol points, "not visited today" | 8, 9 | 4th | no |
| Fire weather index | 10, 11 | 5th | someone to confirm the class limits |

Each row ships on its own. Task 1 blocks everything: later tasks change code that has never been tested. After that the parts do not depend on each other, but Tasks 4 and 5 both edit `HotspotSyncService`, so build them one after the other.

## Decisions (please check these)

1. **Push first, WhatsApp later.** Push has no fee per message and needs no phone numbers, which the app does not store. WhatsApp needs a Meta business account, approved message templates, each person's opt-in and a number for each. Deliveries carry a `channel`, so the existing todo "WhatsApp messages" can add it without rework. Android first; iPhone also needs an Apple developer account.
2. **Who is told.** Smoke: everyone with access to the farm except the reporter. Hot spot: supervisor and above. Each user can turn fire messages off. No quiet hours.
3. **Old news is not pushed.** A patrol may sync hours late and a first FIRMS fetch covers 2 days. Anything seen more than 24 hours ago raises the alert but sends no message. Every message states when it was seen.
4. **One hot spot message per farm per day,** plus another only when a new one is at least 2 km closer than the closest already sent that day.
5. **Settings are per organization, not per farm,** and only an organization owner or manager may change them. A farm-level manager may not, because the change reaches other farms. The 1 mm wet-day rule stays fixed.
6. **Lowering the radius hides older, farther hot spots at once; raising it only finds new ones** (the feed reaches back 2 days).
7. **A point is visited only when the crew picks it on a stop.** The phone suggests the nearest one. GPS then says whether the place is proven; without a good fix the visit counts but is shown as "place not proven".
8. **Every active point is due every day.** Days follow the farm's time zone and the stop's own time, not the sync time. No missed-point alert in this round.
9. **Fire weather index = the Canadian FWI system,** which Indonesia's own danger rating is adapted from. The six numbers are shown. A class (low to extreme) appears only after someone confirms the Indonesian limits: a search on 2026-12-26 did not find them in a citable source. No alert comes from the index in this round.

## Global Constraints

- All user text in `frontend/src/i18n/{en,id}.ts`, `mobile/lib/l10n/app_{en,id}.arb`, and for push text `backend/src/main/resources/notifications_{en,id}.properties`. Never literal text in components, Dart widgets or Java.
- Migrations are `049` to `052`. `049` and `050` are in `main` (renamed from `054`, `055` at merge). Old drafts still call `051`/`052` `056`/`057`; rename them. Re-check §3.4 before merging.
- RLS as in `034`: users select only what their farm role allows; only the backend writes. `push_tokens` and `notification_deliveries` are not readable by users.
- Tests never call NASA, Open-Meteo or Firebase. Jobs and outbox stay off in test properties.
- Secrets (FIRMS key, Firebase service account) never appear in git, logs, errors, responses or chat.
- Never call a hot spot a confirmed fire. Never count missing weather as dry or as zero.
- API additions are optional fields only: phones in the field may run an older version. Deploy the server before the phone app.
- Commands: Maven `~/.m2/wrapper/dists/apache-maven-3.9.16/56ba1f9f/bin/mvn` in `backend/`; web `npm test && npm run build` in `frontend/`; phone `flutter gen-l10n && flutter analyze && flutter test` in `mobile/`.
- `scripts/scratch-db.sh` deletes and recreates its container. Other worktrees use the default one, so run it with your own name and port: `BUMI_PG_NAME=bumi-pg-fire BUMI_PG_PORT=55440 scripts/scratch-db.sh`, and set `BUMI_IT_DB_URL` to that port. Without `BUMI_IT_DB_*` the database tests are skipped, and a skipped test is not a pass.
- Every task ends with: suites it touches pass, `about_project.md` updated (§2.59 explained, todo line removed when its last task is done), commit.

## Review Focus

- FIRMS answers 200 with plain error text: recorded as failed, never as "no hot spots". (Task 1)
- A later, farther hot spot on the same day must not replace the nearer distance in the alert. Today it does (fault D10 in §3.3): `alert()` only looks at the new ones. (Task 1)
- A phone that was signed out or handed to another worker must not get the former user's messages. (Tasks 5, 7)
- A stop walked at 23:50 and synced after midnight counts for the day it was walked. (Task 8)
- A day with missing weather breaks the index chain visibly; it is never filled with a guess. (Task 10)

---

## Part A. Verify before use

### Task 1: Backend tests that were never written

`backend/src/test/.../fire/` holds only the schema, dry-day and rain tests. Hot spots, patrols and the read API have none.

**Files:**
- Modify: `backend/src/test/java/com/bumi/agropastura/fire/FireTestBase.java` (add `FakeFirms implements FirmsClient`: `configured`, `Map<String, List<Detection>> bySource`, `Set<String> failing`)
- Create: `FirmsParseTest.java`, `HotspotSyncTest.java`, `PatrolTest.java`, `FireApiTest.java` in the same folder
- Modify: `backend/src/main/java/com/bumi/agropastura/fire/HotspotSyncService.java`

- [x] **Step 1:** Start the scratch database, run `mvn test -Dtest='DryDayCounterTest,FireSchemaTest,RainSyncTest'`. All three are reported passing in the full server run on `a45f69a` (2026-12-26, §3.6 of `about_project.md`); confirm that, and fix any failure before going on.
- [x] **Step 2:** `FirmsParseTest` (no database): columns read by header name in any order; `acq_time` `45` is 00:45 UTC; `l/n/h` map to low/nominal/high; header only gives an empty list; `"Invalid MAP_KEY."` and a short row throw `IllegalStateException`.
- [x] **Step 3:** `HotspotSyncTest`: inside 10 km stored, outside not; the same detection twice is one row; low confidence is stored without an alert; two syncs in a day give one `FIRE_HOTSPOT` alert; one source failing keeps the others and sets `failed`; all failing leaves `last_fetched_at` unchanged; no coordinates gives `skipped_no_coords`; no key gives `skipped_no_key`; and `laterFartherSpotKeepsNearestKm`: 1 km first, then 8 km, `details.nearestKm` is still 1.
- [x] **Step 4:** The last test fails. Fix `alert()` to take the nearest and the count from all of today's non-low rows in `fire_hotspots`, not only the fresh ones. "Today" is `created_at` in the farm's time zone.
- [x] **Step 5:** `PatrolTest`: resend of patrol, stop and finish adds nothing; a stop with `at` before `finished_at` is accepted after finish, a later one is refused with 409; smoke without photo or note is 400; smoke raises one critical alert even when resent; another field operator's patrol is 403, a supervisor may add to it; unknown question is 400.
- [x] **Step 6:** `FireApiTest`: summary, list and detail shapes; a foreign farm is 403; module off is 403; the response never contains the map key.
- [x] **Step 7:** Run the full backend suite. Write down run, failed and skipped counts.

### Task 2: Web and phone tests

**Files:** Create `frontend/src/components/FireWatchPage.test.tsx`, `mobile/test/fire_test.dart`.

- [x] **Step 1:** Web: level `unknown` shows "–"; `atLeast` shows "at least N"; missing coordinates, missing key and failed fetch each show their notice; clicking patrol A then B, with A answering last, shows B. Mock `FireMap`.
- [x] **Step 2:** Phone (`sqflite_common_ffi`, as in `field_work_test.dart`): double tap starts one patrol; an open patrol survives reloading the controller; stop and finish queue in order; the photo waits until its stop has synced; the saved stop has no location when GPS is null.
- [x] **Step 3:** Run both full suites and the web build. Write down the counts.

### Task 3: Real key and real walk

Done by a person, with the agent reading the results. Record date, device and outcome in §2.59.

- [ ] **Step 1 (person):** Get a free key at https://firms.modaps.eosdis.nasa.gov/api/map_key/ and set `BUMI_FIRMS_MAP_KEY` in the server environment. Do not paste it into chat or a file in git.
- [ ] **Step 2:** Create a test farm at a place that shows a VIIRS detection from today or yesterday on the public FIRMS map. Restart the backend and wait for the first run (3 minutes). Expect `fire_sync_status.last_status = 'ok'`, and rows whose time, position and distance match the public map.
- [ ] **Step 3:** Set a wrong key and restart. Expect `failed`, the earlier rows still shown, and no key in the log.
- [ ] **Step 4 (person):** On a real Android phone: sync, turn on flight mode, start a patrol, add 3 stops (one with 2 photos, one with smoke and a note, one indoors without GPS), close the app fully, reopen, finish, turn flight mode off.
- [ ] **Step 5:** Expect on the web: one patrol, 3 stops in order with the times they were made, 2 photos, one "no location", one critical smoke alert, no duplicates.
- [ ] **Step 6:** Check the web page in English and Indonesian, light and dark. Replace the "Not yet verified" paragraph in §2.59 with what was tested and the counts.

---

## Part B. Settings per organization

### Task 4: Fire settings

**Files:**
- Create: `supabase/migrations/049_fire_settings.sql`, `fire/FireSettingsService.java`, test `FireSettingsTest.java`, `frontend/src/components/FireSettingsCard.tsx` with test
- Modify: `DryDayCounter`, `RainSyncService`, `HotspotSyncService`, `FireQueryService`, `FireController`, `FireDtos`, `FireWatchPage.tsx`, `client.ts`, `types/api.ts`, `application.yml`, both i18n files

**Interfaces:**
- Table `fire_settings`: `organization_id` primary key, `radius_km numeric(4,1)` check 1 to 50, `watch_days int` check 1 to 60, `high_days int` check 2 to 60, `check (watch_days < high_days)`, `updated_by`, `updated_at`. No row means defaults.
- Produces: `record FireSettings(double radiusKm, int watchDays, int highDays)` with `DEFAULTS = (10, 7, 14)`; `FireSettings FireSettingsService.forFarm(UUID farmId)`; `DryDayCounter.count(LocalDate today, Map<LocalDate, Double> rainMm, int watchDays, int highDays)`.
- API: `GET /fire/settings` (field operator) returns the values plus `isDefault`, `canEdit`, `updatedAt`. `PUT /fire/settings` needs `organization_memberships.role` in (`owner`, `manager`).
- `FireSummaryDto` gains `radiusKm`, `watchDays`, `highDays`. The property `bumi.fire.radius-km` goes away.

- [x] **Step 1:** Tests: no row gives 10/7/14; two organizations keep separate values; watch ≥ high is 400; radius 0.5 or 51 is 400; a farm-level manager who is an organization field operator gets 403; radius 5 hides a stored 8 km spot from the summary; radius 20 stores a 15 km spot on the next sync; raising `high_days` above the current spell resolves the open `FIRE_DRY_SPELL` alert, except when the spell is "at least N", where it stays open.
- [x] **Step 2:** Migration, service and wiring. The hot spot read filters `distance_km <= radiusKm`.
- [x] **Step 3:** Web card on the Fire watch page: three number fields, the text "applies to all farms of the organization", a "defaults" button, read-only without `canEdit`. The phone needs no change: it already shows the level the server sends.

---

## Part C. Messages on smoke and hot spots

### Task 5: Events, recipients and delivery rows

**Files:**
- Create: `supabase/migrations/050_notifications.sql`; package `backend/.../notify/`: `FireNotificationHandler.java`, `RecipientQuery.java`, `NotificationController.java`; `notifications_en.properties`, `notifications_id.properties`; tests `FireNotificationTest.java`, `RecipientQueryTest.java`
- Modify: `DomainEventPublisher` (two constants), `PatrolService.raiseSmoke`, `HotspotSyncService.alert`

**Interfaces:**
- Tables: `push_tokens` (`token` primary key, `user_id`, `platform` in android/ios, `locale` in en/id, `last_seen_at`); `notification_prefs` (`user_id` primary key, `fire boolean default true`); `notification_deliveries` (`id`, `event_id`, `farm_id`, `user_id`, `channel` in push/whatsapp, `address`, `title`, `body`, `route`, `status` in pending/sent/failed/expired, `attempts`, `next_attempt_at`, `expires_at`, `last_error`, unique `(event_id, channel, address)`).
- Events: `FIRE_SMOKE_REPORTED` (aggregate = stop id; payload `seenAt`, `reportedBy`, `note`) and `FIRE_HOTSPOT_FOUND` (aggregate = hot spot id; payload `seenAt`, `km`, `bearing`, `count`). Published in the same transaction as the alert.
- Produces: `List<Recipient> RecipientQuery.forFarm(UUID farmId, Role min, UUID except)`, `record Recipient(UUID userId, String token, String locale)`. Same access rules as `FarmAccessGuard.effectiveRole`.
- API: `PUT /api/v1/me/push-token` `{token, platform, locale}` moves the token to the caller; `DELETE /api/v1/me/push-token` `{token}`; `GET` and `PUT /api/v1/me/notification-prefs`.

- [x] **Step 1:** Recipient tests: organization owner without a farm row is included; organization field operator without a farm row is not; a user removed from the organization is not; the reporter is excluded; `fire = false` is excluded; two phones give two rows.
- [x] **Step 2:** Event tests: smoke resent gives one event; first hot spot of the day gives one event; a second at 8 km after one at 9 km gives none; one at 6 km gives another; seen 25 hours ago gives an alert and no event.
- [x] **Step 3:** Handler tests: dispatching twice adds no second row; a token registered by user B no longer belongs to user A; text follows the token's locale; the hot spot text contains "not a confirmed fire" or "belum tentu kebakaran".
- [x] **Step 4:** Implement. The handler makes no network call, because the dispatcher holds a database transaction for the whole batch. `expires_at` = seen + 24 hours.

### Task 6: Sending through Firebase

**Files:** Create `notify/PushClient.java` (interface), `notify/FcmPushClient.java`, `notify/DeliveryWorker.java`, `DeliveryWorkerTest.java`; modify `pom.xml` (`com.google.auth:google-auth-library-oauth2-http`), `application.yml`, `README.md`.

**Interfaces:** `enum PushResult { SENT, RETRY, TOKEN_GONE }`; `PushResult send(String token, String title, String body, Map<String, String> data)`; settings `bumi.push.fcm.project-id` and `bumi.push.fcm.credentials-file` (`BUMI_FCM_PROJECT`, `BUMI_FCM_CREDENTIALS`). Blank means off: rows stay pending until they expire and one line is logged at start.

- [x] **Step 1:** Tests with a fake client: sent once; `RETRY` backs off 30 s doubling, `failed` after 5; `TOKEN_GONE` deletes the token; past `expires_at` becomes `expired` and is not sent; two workers never send the same row; one failing row does not stop the rest.
- [x] **Step 2:** Implement with FCM HTTP v1 (`POST /v1/projects/{project}/messages:send`), high priority, 10 s timeout. Claim rows with `for update skip locked` in a short transaction by moving `next_attempt_at` 2 minutes ahead, then send outside it. Runs every 15 s. Check the "unregistered token" error code in the Firebase docs while building.

### Task 7: Phone and preferences

**Files:** Create `mobile/lib/core/push/push_service.dart`, `mobile/test/push_test.dart`; modify `pubspec.yaml` (`firebase_core`, `firebase_messaging`), Android Gradle files and manifest (`POST_NOTIFICATIONS`), `main.dart`, `offline_session_manager.dart`, the profile screen, `api_client.dart`, both arb files.

- [ ] **Step 1 (person):** Create the Firebase project, add the Android app `com.bumi.agropastura.bumi_mobile`, hand over `google-services.json` and keep the service account file on the server only.
- [x] **Step 2:** Tests with a fake push service: token sent after sign-in and on refresh; sign-out deletes the token on the server and in Firebase, and offline sign-out still deletes the Firebase token; a refused permission leaves the app working and shows a hint in the profile; tapping a message opens `FireScreen` for that farm; a message while the app is open shows a banner and starts a sync.
- [x] **Step 3:** Implement. Ask for permission the first time the Fire watch screen opens, not at app start. The app must build and run without `google-services.json` (push off), so other developers are not blocked.
- [ ] **Step 4:** Real phone check, app closed and screen locked: a smoke stop from phone A reaches phone B in under a minute after sync. Write down the time.

---

## Part D. Fixed patrol points

### Task 8: Points and visits on the server

**Files:** Create `supabase/migrations/051_fire_patrol_points.sql`, `fire/PatrolPointService.java`, `PatrolPointTest.java`; modify `PatrolService`, `FireDtos`, `FireController`, `FireQueryService`.

**Interfaces:**
- Table `fire_patrol_points`: `id`, `farm_id`, `name` (1 to 100 characters, unique per farm among active ones), `latitude`, `longitude`, `radius_m int default 50` check 10 to 500, `note`, `created_by`, `created_at`, `retired_at`. `fire_patrol_stops` gains `point_id` (same farm enforced by a composite foreign key) and `point_distance_m`.
- `StopRequest` gains optional `UUID pointId`. The server computes the distance with `Geo.distanceKm`.
- Proven when `point_distance_m <= radius_m + min(accuracy_m, 50)`.
- API: `GET /fire/points`; `POST /fire/points`, `PUT /fire/points/{id}`, `POST /fire/points/{id}/retire` (supervisor and above); `GET /fire/points/visits?date=` returns `{pointId, name, lat, lon, radiusM, visitedAt?, proven, lastVisitedAt?}`, unvisited first. `date` defaults to today at the farm.

- [ ] **Step 1:** Tests: point with no stop is not visited; stop 30 m away is proven; 400 m away counts as visited, not proven; no GPS counts as visited, not proven; two stops, one proven, gives proven; 23:50 farm time synced the next day counts for the earlier day; a point created on the 10th is absent from the 9th; a retired point is absent from the day after; a stop naming a point retired while the phone was offline is accepted; another farm's point is 403; a stop without `pointId` still works.
- [ ] **Step 2:** Implement. Points are retired, never deleted, so old rounds keep their names.

### Task 9: Points on web and phone

**Files:** Create `frontend/src/components/PatrolPointsCard.tsx` with test, `mobile/lib/features/fire/point_list.dart`; modify `FireMap.tsx` (point kind, click to place), `theme/colors.ts`, `FireWatchPage.tsx`, `field_work_controller.dart`, `fire_screen.dart`, `stop_form.dart`, `fire_models.dart`, `api_client.dart`, i18n and arb files, `mobile/test/fire_test.dart`.

- [ ] **Step 1:** Web: "Not visited today" list with a count and date picker, then the visited ones, with a "place not proven" badge; add, edit and retire by clicking the map or typing coordinates. A line says phones that have not synced are not counted yet. An empty farm says how to add points.
- [ ] **Step 2:** Phone: points and visits are cached as the document `fire_points`. The list merges cached visits with stops still waiting on the phone, so a visited point leaves the list at once while offline. Nearest first when GPS is available.
- [ ] **Step 3:** Stop form: a point picker preselects the nearest point whose radius contains the fix, "no point" stays possible, and the crew can change it. Test: offline stop with a point removes it from the list; the cached day rolls over at the farm's midnight; an older server without the endpoint leaves the screen as it is today.

---

## Part E. Fire weather index

### Task 10: Index and daily weather

**Files:** Create `supabase/migrations/052_fire_weather.sql`, `fire/FireWeatherIndex.java`, `fire/FireWeatherClient.java`, `fire/OpenMeteoFireWeatherClient.java`, `fire/FireWeatherSyncService.java`, tests `FireWeatherIndexTest.java`, `FireWeatherSyncTest.java`; modify `FireConfig`, `FireSyncWorker`, `FireTestBase`.

**Interfaces:**
- `record Weather(double tempC, double rhPct, double windKmh, double rain24Mm)`, `record Codes(double ffmc, double dmc, double dc)`, `record Index(Codes codes, double isi, double bui, double fwi)`; `static Index FireWeatherIndex.next(Codes yesterday, Weather noon, int month, double latitude)`; `START = new Codes(85, 6, 15)`.
- Table `fire_weather_days`: `farm_id`, `weather_date`, the four inputs, `ffmc`, `dmc`, `dc`, `isi`, `bui`, `fwi`, `chain_start date`, `fetched_at`, primary key `(farm_id, weather_date)`.
- `Map<LocalDate, Weather> FireWeatherClient.noon(double lat, double lon, ZoneId zone, int pastDays)`.

- [ ] **Step 1:** Take the equations from Van Wagner and Pickett (1985) / Van Wagner (1987), and the day-length factors for latitudes near the equator from the open source `cffdrs` package. Write source and page in the class comment. The Canadian day-length table alone is wrong for Indonesia.
- [ ] **Step 2:** `FireWeatherIndexTest`: use the published test table. Its first row, from memory and to be checked against the report: April, 17 °C, 42 %, 25 km/h, 0 mm, from `START`, gives FFMC 87.7, DMC 8.5, DC 19.0, ISI 10.9, BUI 8.5, FWI 10.1 (±0.1). Also: 100 % humidity, 0 wind and 200 mm of rain give finite, non-negative values.
- [ ] **Step 3:** Client: hourly `temperature_2m`, `relative_humidity_2m`, `wind_speed_10m` (km/h), `precipitation` from the same Open-Meteo endpoint. Noon is 12:00 farm time; rain is the 24 hourly values ending at noon. A day with any missing value is left out. Today is kept only after 13:00 farm time, so a forecast is never stored as observed.
- [ ] **Step 4:** `FireWeatherSyncTest`: first run asks for 92 days; later runs ask for at least 3 and recompute forward from the first changed day; a missing day restarts the chain from `START` with a new `chain_start`; a restart is marked settling for 52 days (the drought code's time lag); no coordinates writes nothing; a failure here does not stop the rain sync.
- [ ] **Step 5:** Implement with the network call outside the transaction, hourly, after the rain sync.

### Task 11: Show it

**Files:** Modify `FireDtos`, `FireQueryService`, `FireWatchPage.tsx`, `types/api.ts`, `fire_models.dart`, `fire_card.dart`, i18n and arb files, and their tests.

**Interfaces:** `FireSummaryDto` gains nullable `fireWeather {date, fwi, ffmc, dc, isi, tempC, rhPct, windKmh, rain24Mm, settling, history: [{date, fwi}] (last 14 days)}`.

- [ ] **Step 1:** Web: index tile with its date, a 14-day line (read the `dataviz` skill first), and a plain explanation of what drives it (hot, dry air, wind). "Still settling" when set. Phone: one line on the fire card. No value shows "–", never 0. A value older than 2 days is shown as old.
- [ ] **Step 2 (person):** An agronomist or BMKG source confirms the class limits. Only then add `low / moderate / high / extreme`, with the source named in §2.59. Until then the screens show the number without a class.
- [ ] **Step 3:** Compare one farm's values with BMKG's public fire weather map (https://www.bmkg.go.id/cuaca/karhutla/fwi) for the same day and write down the difference.

## Not in this plan

WhatsApp sending, daily summaries, a missed-point alert, planned routes, live crew tracking, alerts from the index, on-farm weather stations as index input, web push. The herder message "a cow left its paddock" can reuse Part C once it exists.
