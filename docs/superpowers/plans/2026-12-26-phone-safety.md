# Phone Safety Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Work recorded on a phone is never sent under another person's name and never lost without a clear question, what the phone shows is fresh or says that it is not, and the app can be given to real users.

**Architecture:** Every queued record and photo gets an owner; sending, counting and showing look only at the owner's own rows. Signing out keeps unsent work on the phone for its owner instead of deleting it. The sync is split into small steps that fail one by one, and starts by itself on a timer and when the app is opened. No server change and no database migration.

**Tech Stack:** Flutter, Riverpod, `sqflite`, `flutter_secure_storage`, `supabase_flutter`.

**Spec:** No separate spec. Source: `about_project.md` §4.2 "Phone" and "Data", issues D1, D4, D7 and M1 to M8 in §3.3.

## Status

Written 26 December 2026 from reading the code on `2438abf`.

**Update 26 December 2026, `main` at `c355d7f`** (read from commits and code, no tests run for this note):

- **Task 6, partly:** language and farm are remembered (M7, `119cca4`). The offline window is still 12 hours.
- **Task 7, partly:** the identity is `com.bumi.agropastura` (with `.dev` and `.prd` on Android), decided on 28 December 2026. Firebase needs new apps and new `google-services.json` files for it. The shown name is still `bumi_mobile` and release builds are still signed with the debug key.
- **Tasks 1 to 5 and 8:** not started. **D1 is still open.**
- **The local database is already version 4** (`app_settings`) and encrypted. Where Task 1 says "version 3 becomes 4", it must become **5**; `app_settings` exists, so Task 1 adds only the `user_id` columns, and its test starts from a version 4 file.
- The security tasks that were to follow this plan were built first. Task 2 must keep the database key when it replaces `deleteAll()`.

| Item | Where |
|---|---|
| D1, D4, D7, M1 to M8 | here |
| Encryption, PIN hash, backup, Supabase sign-out (S8, S9) | [Security before a customer](2026-12-26-security-before-customer.md), tasks 4 and 5 |
| D2, D3, D5, D6, D8 | server and web, not here |

## What the code shows

- `sync_records` and `attachment_queue` have no user column. `flushQueue` sends every unsent row with the token of whoever is signed in.
- Signing in as another person clears the PIN, but not the queue, the cached zones or the active fire patrol.
- **New:** a sync that is still running when the person changes keeps sending with the new token.
- **New:** alerts are asked for "since the phone's own clock at the last download". A phone clock that runs ahead misses alerts for good.
- **New:** the 12-hour PIN window counts from the last password sign-in. A successful sync does not extend it, so somebody who syncs all day is still locked out in the evening.
- `submitReport` queues the photos first and the report after them; `addPatrolStop` already does it the right way round.
- The daily reading always sends rainfall, highest temperature and ET0, also when left empty, with quality `missing`.
- Any failed download ends the sync and marks the phone offline. Only a change of network starts a sync by itself.
- Every sign-in error shows "invalid credentials".

## Decisions (please check these)

1. **Unsent work of another person stays on the phone, unsent,** until that person signs in again on it. The others see only a count, not the content.
2. **Signing out no longer deletes unsent work.** It is kept for its owner. Deleting it is a separate choice behind a question. This replaces the "export before sign-out" idea in the todo list.
3. **Rows from before the update** belong to the person who signed in last on that phone. That is the best guess there is, and it is what happens today.
4. **PIN window: 72 hours** since the last successful contact with the server, not since the last password. Five wrong tries still remove the PIN. A stolen phone with a known PIN therefore opens for up to three days instead of half a day. If you prefer 24 hours, change one number.
5. **Automatic sync only while the app is open:** every 2 minutes if something waits, every 15 minutes otherwise, and on opening. No work in the background.
6. **App identity:** `com.bumi.agropastura`, shown as "Bumi Agropastura". The identity can never change after the first release. Phones with the present test app must sync first, since the new one installs beside it.

## Global Constraints

- One worktree from `main`, branch `feat/phone-safety`. Tasks 1 and 2 ship together; the others can ship one by one.
- Do this **before** the encryption task of the security plan. That task then copies the new columns too.
- UI text only in `mobile/lib/l10n/app_{en,id}.arb`, same keys in both.
- Local database version 3 becomes 4 in Task 1, once, for all tables of this plan.
- A message never shows a token, a PIN or another person's record.
- `lib/...` means `mobile/lib/...`; `test/...` means `mobile/test/...`.

## Review Focus

1. A worker records offline and hands the phone to the next shift, who signs in with signal: nothing of the first worker is sent, and nothing is lost. (Tasks 1, 2)
2. The person changes while a slow sync is still running. (Task 1)
3. The phone clock is a day wrong: alerts still come and go. (Task 4)
4. One download is refused because of a missing permission: all others still arrive, and the phone does not claim to be offline. (Task 4)
5. The app is closed between saving a report and saving its photos: the report is there. (Task 3)

---

### Task 1: Every record has an owner (D1)

**Files:**
- Modify: `lib/core/db/local_database.dart`, `lib/core/sync/sync_engine.dart`, `lib/core/sync/attachment_uploader.dart`, `lib/features/work/field_work_controller.dart`, `lib/features/farm_context/farm_context_provider.dart`, the provider that opens the database
- Test: `test/local_database_test.dart`, `test/sync_engine_test.dart`, `test/field_work_test.dart`

**Interfaces:**
- Produces: `SyncRecord.userId` and `PendingAttachment.userId` (`String`); `LocalDatabase.open({String? legacyOwner, …})`; `unsyncedRecords`, `pendingRecords`, `pendingAttachments`, `unsyncedCount`, `conflictCount` all take a required named `userId`; `Future<int> othersUnsyncedCount(String userId)`; `Future<void> clearCaches()`; `Future<String?> setting(String key)` and `Future<void> saveSetting(String key, String? value)`; `SyncEngine({required String userId, required String? Function() currentUser, …})`.

- [ ] **Step 1: Write the failing tests.**

| Test | Asserts |
|---|---|
| `upgradeToV4_givesOldRowsTheLastPerson` | a version 3 file with 2 records and 1 photo: all have `legacyOwner`, nothing else changed |
| `upgradeToV4_withoutLastPerson_keepsRowsUnowned` | owner is empty; they are counted by `othersUnsyncedCount` and never sent |
| `flush_sendsOnlyOwnRecords` | A has 2, B has 1; signed in as B the transport gets 1 call and A's rows are unchanged |
| `flush_stopsWhenThePersonChanges` | 3 records; `currentUser` changes after the first send; exactly 1 is sent |
| `uploader_sendsOnlyOwnPhotos` | as above for photos |
| `changeOfPerson_clearsCachesNotQueues` | farms, zones, alerts, documents, forecasts and cursors gone; records and photos kept |
| `activePatrol_belongsToItsPerson` | A's open patrol is not shown to B and is there again for A |

- [ ] **Step 2:** Run them. Expected: FAIL.
- [ ] **Step 3: Implement.** Version 4 adds `user_id TEXT NOT NULL DEFAULT ''` to both tables, an index on `sync_records (user_id, sync_status)`, and the table `app_settings (key TEXT PRIMARY KEY, value TEXT NOT NULL)`. `legacyOwner` is `cachedUserId()`, read before the database is opened. The flush loop and the uploader compare `currentUser()` with their own `userId` before every send and stop if it differs. Store an active patrol as document kind `fire_patrol:<userId>`.
- [ ] **Step 4:** In `completeOnlineSignIn`, compare with the previous person **before** writing the new one, and clear the caches when it differs.
- [ ] **Step 5:** Run the three test files, then all phone tests. Expected: PASS. Commit: `fix(mobile): a queued record is only sent by the person who made it`.

### Task 2: Signing out keeps unsent work

**Files:**
- Modify: `lib/features/shell/mobile_shell.dart`, `lib/features/farm_context/farm_context_provider.dart`, `lib/core/auth/offline_session_manager.dart`, `lib/features/profile/profile_screen.dart`, both `.arb` files
- Test: `test/auth_screens_test.dart`, `test/offline_session_manager_test.dart`

**Interfaces:**
- Consumes: Task 1.
- Produces: `signOut({bool deleteUnsent = false})` in place of `confirmSignOutAndWipe`; `wipeSession()` removes only its own five keys, no longer `deleteAll()`, so the later database key survives.

- [ ] **Step 1: Write the failing tests:** `signOut_keepsUnsentRecordsAndPhotos`; `signOut_withDelete_removesOnlyOwnRowsAndPhotoFiles`; `wipeSession_leavesOtherKeys`; `signOutDialog_withUnsentWork_offersKeepAndDelete`; `deleteUnsent_asksASecondTime`; `profile_showsCountOfOthersWork` (hidden at 0).
- [ ] **Step 2:** Run them. Expected: FAIL.
- [ ] **Step 3: Implement.** The dialog offers "Sign out and keep" (main button), "Delete and sign out" and "Cancel". Texts:

| Key | English | Indonesian |
|---|---|---|
| `logoutKeepBody` | {count} records are not sent yet. They stay on this phone until you sign in here again. | {count} catatan belum terkirim. Catatan tetap tersimpan di ponsel ini sampai Anda masuk lagi di sini. |
| `logoutKeep` | Sign out and keep | Keluar dan simpan |
| `logoutDelete` | Delete and sign out | Hapus dan keluar |
| `logoutDeleteConfirm` | Delete {count} unsent records? This cannot be undone. | Hapus {count} catatan yang belum terkirim? Tindakan ini tidak dapat dibatalkan. |
| `othersUnsent` | {count} records from another person wait on this phone. That person must sign in here to send them. | {count} catatan milik orang lain menunggu di ponsel ini. Orang tersebut harus masuk di sini untuk mengirimnya. |

- [ ] **Step 4:** Run the tests plus `l10n_parity_test`. Expected: PASS. Commit: `feat(mobile): sign-out keeps unsent work for its owner`.

### Task 3: Nothing lost while saving (D4, D7, M8)

**Files:**
- Modify: `lib/features/work/field_work_controller.dart`, `lib/core/sync/attachment_uploader.dart`, `lib/features/ops/ops_forms.dart`, `lib/core/sync/sync_engine.dart`
- Test: `test/field_work_test.dart`, `test/ops_test.dart`, `test/sync_engine_test.dart`

- [ ] **Step 1: Write the failing tests:** `submitReport_queuesReportBeforePhotos`; `uploader_holdsPhotoWhileItsReportIsUnsent`, which already works for patrol stops; `reading_leavesOutUnansweredFields` (only wind filled in: the body has no `rainfallMm`, `tempMaxC` or `et0Mm` and none of their source or quality keys); `reading_keepsAnExplicitMissing` (a person who chose "missing" still sends it); `stockIssue_isRetriedAfterALostReply` (stays pending with the same key, no review).
- [ ] **Step 2:** Run them. Expected: FAIL.
- [ ] **Step 3: Implement.** For the stock issue, remove the "hold before sending" block in `flushQueue`; records already waiting for review stay there. For the reading, first check on the server that a body without the three fields is accepted and leaves stored values alone (`POST /farms/{farmId}/readings`). **If it does not, stop and ask:** that is a server change with its own test.
- [ ] **Step 4:** Run the three files. Expected: PASS. Commit: `fix(mobile): reports before photos, partial readings, safe stock resend`.

### Task 4: Fresh data (M2, M3)

**Files:**
- Create: `lib/core/sync/sync_steps.dart`, `lib/core/sync/sync_schedule.dart`
- Modify: `lib/features/work/field_work_controller.dart`, `lib/features/farm_context/farm_context_provider.dart`, `lib/features/shell/mobile_shell.dart`, `lib/core/db/local_database.dart`, the alerts, work and map screens
- Test: create `test/sync_steps_test.dart`, `test/sync_schedule_test.dart`

**Interfaces:**
- Produces: `class SyncStep { final String name; final Future<void> Function() run; }`; `Future<SyncReport> runSteps(List<SyncStep> steps)`; `SyncReport { Set<String> failed; SyncStop? stop; }`; `enum SyncStop { noNetwork, serverUnreachable, signInNeeded }`; `Future<void> replaceAlerts(String farmId, List<Map<String, Object?>> alerts)`; `Duration nextSyncIn({required bool waiting})`.

- [ ] **Step 1: Write the failing tests.**

| Test | Asserts |
|---|---|
| `oneRefusedStep_doesNotStopTheOthers` | step 2 of 4 answers 403: steps 3 and 4 ran, `failed` = {step 2}, `stop` is null |
| `noConnection_stopsTheRest` | step 2 has no reply: step 3 did not run, `stop` = `serverUnreachable` |
| `expiredSignIn_stopsTheRest` | 401: `stop` = `signInNeeded` |
| `alerts_areReplacedPerFarm` | an alert closed elsewhere leaves the list; another farm's alerts are untouched; a failed page keeps the old list |
| `alerts_comeForEveryFarm` | 3 farms, 3 calls, whichever farm is open |
| `alerts_doNotUseThePhoneClock` | clock one day ahead: the request has no `updatedSince` |
| `schedule` | 2 minutes with waiting records, 15 without; none while the app is in the background; one at once on return |

- [ ] **Step 2:** Run them. Expected: FAIL.
- [ ] **Step 3: Implement.** Turn each download of `_syncOnce` into a step. Alerts: ask for all open alerts of each farm, page by page, then replace that farm's list in one transaction. Drop the `alerts` cursor. The retry waiting times of single records stay as they are.
- [ ] **Step 4:** Save the time of each finished step in `app_settings` as `synced:<farmId>:<step>`. Alerts, work and map show "Data from {time}" (`dataAsOf`, Indonesian "Data per {time}"), in the warning colour after 24 hours.
- [ ] **Step 5:** Run both files, then all phone tests. Expected: PASS. Commit: `feat(mobile): sync by itself, step by step, alerts for every farm`.

### Task 5: Honest messages (M5, M6)

**Files:**
- Create: `lib/core/api/api_problem.dart`
- Modify: `lib/features/auth/login_screen.dart`, the alert actions, `lib/features/profile/profile_screen.dart`, `lib/features/work/sync_sheet.dart`, both `.arb` files
- Test: `test/auth_screens_test.dart`, `test/work_screens_widget_test.dart`, `test/alerts_role_widget_test.dart`

**Interfaces:**
- Produces: `enum ApiProblem { noNetwork, serverUnreachable, wrongSignIn, noPermission, tooMany, refused, unknown }` and `ApiProblem problemOf(Object error)`.

- [ ] **Step 1: Write the failing tests:** wrong password says so; no reply from Supabase says "Server not reachable. Check the signal and try again." / "Server tidak dapat dihubungi. Periksa sinyal lalu coba lagi."; a correct password with the API down says the same and leaves the person signed out; a failed acknowledge or resolve shows a message and leaves the alert as it was; discarding a record or a photo asks first, names the kind and time of the record, and "Cancel" keeps it.
- [ ] **Step 2:** Run them. Expected: FAIL.
- [ ] **Step 3:** Implement one text per problem. Discarding asks in both places that offer it, `profile_screen.dart` and `sync_sheet.dart`, through one shared dialog.
- [ ] **Step 4:** Run the tests plus `l10n_parity_test`. Expected: PASS. Commit: `feat(mobile): say what really went wrong`.

### Task 6: Remember, and a longer window (M4, M7)

**Files:** `lib/features/farm_context/farm_context_provider.dart`, `lib/core/auth/offline_session_manager.dart`, `lib/core/config/app_config.dart`, `lib/main.dart`; tests `test/offline_session_manager_test.dart`, `test/offline_sign_in_test.dart`

- [ ] **Step 1: Write the failing tests:** `language_survivesRestartAndSignOut`; `firstSignIn_usesTheServerLanguage_laterOnesKeepTheChoice`; `farm_isRememberedPerPerson`; `rememberedFarm_noLongerAllowed_opensTheFirst`; `window_countsFromLastServerContact`; `window_closesAfter72Hours`; `clockSetBack_closesTheWindow`, which is today's rule and must stay; `offlineUse_neverExtendsTheWindow`.
- [ ] **Step 2:** Run them. Expected: FAIL.
- [ ] **Step 3: Implement** with `app_settings` (`locale`, `farm:<userId>`). Renew the window only after a sync in which the server accepted the token. Raise the upper limit of `graceHours` from 24 to 72 and the default to 72.
- [ ] **Step 4:** Run both files. Expected: PASS. Commit: `feat(mobile): remember language and farm, 72 hour offline window`.

### Task 7: A real release build (M1)

**Files:** `mobile/android/app/build.gradle.kts`, `mobile/android/app/src/main/AndroidManifest.xml`, the iOS project settings, `.gitignore`, `lib/core/config/app_config.dart`, `lib/main.dart`, `README.md`; test `test/app_config_test.dart`

- [ ] **Step 1:** Set the identity and name of decision 6 on Android and iOS. Keep the Kotlin `namespace` as it is.
- [ ] **Step 2:** Read signing values from `mobile/android/key.properties`, which git ignores together with `*.jks`. Without that file a release build **fails** with a clear message; it never falls back to the debug key.
- [ ] **Step 3:** `static String? AppConfig.problem({required bool release})`: in a release build the API and Supabase addresses must be `https` and filled in. Otherwise the app shows one screen that says so. Test: `release_refusesHttpAndEmptyAddress`, `debug_allowsEmulatorAddress`.
- [ ] **Step 4:** README: how to make the key with `keytool`, how to build with the addresses, and that a lost key means no update of the installed app is possible.
- [ ] **Step 5 (needs the owner):** the owner makes the key and keeps it, with its password, in a safe place outside this folder. An agent never makes, sees or types them.
- [ ] **Step 6:** Commit: `feat(mobile): release identity, signing and address checks`.

### Task 8: On a real phone, and documents

- [ ] **Step 1 (needs a phone):** walk this list and write each result down:
  1. Install the current app, make 3 records and 1 photo in flight mode, update to the new app: all still wait.
  2. Sign out with "keep". Sign in as a second person with signal: nothing of the first is sent; the count shows.
  3. The first person signs in again: all 3 and the photo arrive once, under the right name (check on the web).
  4. Leave the app open without signal, record something, turn the signal on: sent within 2 minutes.
  5. Close an alert on the web: it leaves the phone at the next sync.
  6. Stop the server: the phone says "server not reachable", not "wrong password".
  7. Restart the phone: language and farm are as before; the PIN opens the app offline.
- [ ] **Step 2:** `flutter analyze` and all phone tests, with the counts written down.
- [ ] **Step 3:** `about_project.md`: new section in §2, finished items out of §4.2, D1, D4, D7 and M1 to M8 out of §3.3. Ask before merging.

## Needs a person

| Who | What |
|---|---|
| Owner | decisions 1, 2, 4 and 6; the signing key (Task 7) |
| Anyone with an Android phone | Task 8, Step 1 |

## Not in this plan

- Sync while the app is closed, and push messages: the fire watch plan builds push.
- Sending somebody else's records on their behalf, for example by a supervisor.
- iOS signing and the app stores.
- Photo compression and drafts of half-filled forms (§4.6).
