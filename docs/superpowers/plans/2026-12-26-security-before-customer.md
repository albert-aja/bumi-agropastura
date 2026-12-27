# Security Before a Real Customer Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** The API is the only way to change data, a flood of requests or a fake photo does no harm, a lost phone gives little away, and the database itself stops a request from reaching another farm.

**Architecture:** Five small parts that ship on their own. The database part gives the API its own restricted role, `bumi_api`; the existing write policies move from "everyone" to that role, so direct Supabase writes stop while the API keeps working under the same farm rules. Turning that role on for requests is the last step, behind a setting.

**Tech Stack:** Java 21 / Spring Boot 3.3, PostgreSQL 16 with row level security, Flutter with `flutter_secure_storage` and SQLite.

**Spec:** No separate spec. Source: `about_project.md` §4.2 "Security" and issues S4 to S10 in §3.3.

## Status

Written 26 December 2026 from reading the code on `2438abf`.

**Update 28 December 2026:** Tasks 1, 2, 3 implemented and unit-tested offline (`PhotoCheckTest`, `RateLimiterTest`, `RateLimitFilterTest`, `SeedGuardTest`, mobile `rate_limit_sync_test.dart`). Task 6 migration written as **`082_api_role.sql`** (since `055_notifications.sql` already exists and `076`–`080` are reserved for aquaculture phases 2–4) with `ApiRoleSchemaTest`. Live Postgres runs (Task 6 schema test + Task 7 `BUMI_DB_RLS_ROLE=bumi_api` measurement before flipping default) remain pending Docker.

| Task | State |
|---|---|
| 1 Safe uploads (S7) | **done** (`PhotoCheck`, `AttachmentCleanup`, daily count/bytes limits, 400 `NOT_A_PHOTO`, mobile 429 retry/stop); `PhotoCheckTest` 4/4 |
| 2 Request limits (S6) | **done** (`RateLimiter`, `RateLimitFilter`, CORS `Retry-After`, mobile 429 stop); `RateLimiterTest` 3/3, `RateLimitFilterTest` 3/3 |
| 3 Demo seed guard (S10) | **done** (all 14 `supabase/seed/*.sql` files guarded, `scratch-db.sh` sets `bumi.allow_demo_seed = 'on'`, `SeedGuardTest` 1/1) |
| 4 PIN, sign-out, backup, fingerprint | done (`30cee98`, `c355d7f`, `6e1de27`), **but differs from decision 5:** 100,000 rounds, not 210,000, and a new PIN may still have 4 or 5 digits. iOS backup exclusion and the unlock time on a phone are not confirmed |
| 5 Encrypted phone database (S8) | done (`c355d7f`, `sqflite_sqlcipher`); the update test on a real phone (Step 4) is not recorded |
| 6 API DB role (S5) | **code done** (`082_api_role.sql`, `ApiRoleSchemaTest`); **DB run pending Docker** |
| 7 Requests run under `bumi_api` (S4) | **not enabled yet** — run Step 1 with `BUMI_DB_RLS_ROLE=bumi_api` on a real DB before flipping default |
| 8 Documents | updated 28 December 2026 |

January safety is built, so the order condition below is met. Left: tasks 1, 2, 3, 6, 7.

| Item | Where |
|---|---|
| S1, S2 | [January safety](2026-12-26-january-safety.md), which should land first |
| S3 scope checks | done on `main` (`43ff4f3`, `048`) |
| S4 to S10 | here |

## What the code shows

- Web and phone use Supabase only to sign in. No code of theirs reads or writes a table directly, so closing direct writes breaks neither.
- Write policies of `001` name no role, so they hold for the API and for direct users alike. That is why simply dropping them would also block S4.
- About 35 migrations switch on row level security. Many tables have no write policy, because the server writes with a role that skips the rules.
- Without a signed-in user (scheduled jobs, device ingest) the connection keeps the privileged role. That stays so.
- The phone treats 400, 403 and 413 on a photo as final. Any other answer is tried again on every sync.
- Signing out on the phone clears the local data but never calls Supabase sign-out.

## Decisions (please check these)

1. **Order:** uploads and limits (1, 2), seeds (3), phone (4, 5), then the database (6, 7). The first five are small and safe. Task 7 can break any screen, so it comes last.
2. **Limits are kept in memory,** per server. This fits today's single server (§3.5). They restart from zero when the server restarts.
3. **Limits:** 600 requests a minute per user, 120 ingest calls a minute per device, 300 new photos or 1 GB a day per user. They are set high so that a phone can send a week of offline work. All can be changed in the settings; 0 switches one off.
4. **A half upload is removed after 7 days.** A phone that returns later starts that photo again.
5. **PIN:** slow hash (PBKDF2, SHA-256, 210,000 rounds) and 6 digits for new PINs. An old PIN works once more and is then stored the new way; a 4-digit PIN keeps working until it is changed.
6. **Phone database is encrypted** with a random key in the phone's secure storage. If that key is lost, unsent records are lost too. The alternative, no encryption, leaves them readable on a rooted phone.
7. **Demo data loads only when asked for:** the database must have the setting `bumi.allow_demo_seed = on`.
8. **Fingerprint unlock is in this plan; two-step sign-in is not.** It is still an idea without approval.

## Global Constraints

- Migration number `055` (register in `about_project.md` §3.4). It goes after `053`, since it moves every write policy made up to then. A later migration with a new table calls the procedure at its end.
- Work in an own worktree. Tasks 1 to 3, Tasks 4 and 5, and Tasks 6 and 7 are three branches: `feat/api-limits`, `feat/phone-protection`, `feat/api-db-role`.
- UI text only in `mobile/lib/l10n/app_{en,id}.arb`, same keys in both.
- Error details from the API are short English text with a stable `code`, as today.
- Never print a key, PIN, token or password in a log.
- Test settings switch the limits off; only the limit tests switch them on.
- `backend/...` means `backend/src/main/java/com/bumi/agropastura/...`; `test/...` means `backend/src/test/java/com/bumi/agropastura/...`.

## Review Focus

1. A phone comes back after a week with 80 photos and 200 records: all arrive, without a refused record. (Tasks 1, 2)
2. A limit is reached during a phone sync: the record waits and goes later; it is never marked refused. (Task 2)
3. The app is updated on a phone with unsent records: they survive the move to the encrypted database, also when the app is closed halfway. (Task 5)
4. A new table is added later without rules for `bumi_api`: a test fails, not a customer's screen. (Task 6)
5. A scheduled job runs after a request on the same pooled connection: it has the privileged role again. (Task 7)

---

### Task 1: Safe uploads (S7)

**Files:**
- Create: `backend/service/PhotoCheck.java`, `backend/service/AttachmentCleanup.java`
- Modify: `backend/service/AttachmentService.java`, `application.yml`, `mobile/lib/core/sync/attachment_uploader.dart`
- Test: create `test/service/PhotoCheckTest.java`, `test/AttachmentLimitTest.java`; modify `mobile/test` where the uploader is tested

**Interfaces:**
- Produces: `static void PhotoCheck.require(Path file, String contentType)`, throws `NotAPhotoException`; `int AttachmentCleanup.run()`, number of removed uploads.

- [ ] **Step 1: Write the failing tests.**

| Test | Asserts |
|---|---|
| `acceptsRealJpegAndPng` | small images written by `ImageIO` pass |
| `refusesTextNamedAsJpeg`, `refusesPngSentAsJpeg` | `NotAPhotoException` |
| `refusesHugeDimensions` | a PNG header that claims 30,000 × 30,000 is refused without decoding the picture |
| `complete_notAPhoto_answers400AndRemovesTheUpload` | 400 with code `NOT_A_PHOTO`; row and staged file gone |
| `init_overDailyLimit_answers429` | with a limit of 2, the third new photo of a user within 24 hours is 429; the same `clientId` again is still 200 |
| `cleanup_removesOnlyOldPending` | pending 8 days: gone with its file; pending 6 days and complete 8 days: kept |
| phone: `rejectsPhotoOn400_retriesOn429` | after 429 the photo is still `pending`, after 400 it is `rejected` |

- [ ] **Step 2:** Run them. Expected: FAIL.
- [ ] **Step 3: Implement.** Check the first bytes (`FF D8 FF`, or `89 50 4E 47 0D 0A 1A 0A`) against the content type, then read width and height from the `ImageIO` reader header only; more than 50 million pixels is refused. Call it in `complete` after the checksum. 400, and not 422, because the phone sees 400 as final. In `init`, count the user's rows and bytes of the last 24 hours. `AttachmentCleanup` runs daily, off when `bumi.jobs.enabled` is false; delete the row first, then the file. Add its thread to the scheduler pool size in `application.yml`.
- [ ] **Step 4:** On the phone, stop the photo round on 429 as it does when offline.
- [ ] **Step 5:** Run the new tests plus `AttachmentCompleteTest` and `FieldOpsApiTest`. Expected: PASS. Commit: `feat(upload): accept real photos only, daily limit, clean up half uploads`.

### Task 2: Request limits (S6)

**Files:**
- Create: `backend/security/RateLimiter.java`, `backend/security/RateLimitFilter.java`
- Modify: `backend/security/SecurityConfig.java`, `application.yml`, `src/test/resources/application.properties`, the phone's record sync in `mobile/lib/core/sync/`
- Test: `test/security/RateLimiterTest.java`, `test/security/RateLimitFilterTest.java`

**Interfaces:**
- Produces: `RateLimiter(int perMinute, Clock clock)`, `OptionalInt tryTake(String key)`: empty when allowed, else seconds to wait. Settings `bumi.limits.user-per-minute` (600) and `bumi.limits.device-per-minute` (120).

- [ ] **Step 1: Write the failing tests.**
  - `RateLimiterTest`: with 3 a minute, three calls pass and the fourth returns 20 seconds; another key is not affected; after 20 seconds one passes; 0 always passes; a key unused for 10 minutes is dropped from memory.
  - `RateLimitFilterTest`: over the limit gives 429, header `Retry-After` and code `TOO_MANY_REQUESTS`; two users do not share a limit; ingest is counted per device serial **and** address, so a stranger who sends a known serial cannot block the real device; `/actuator/health` is never limited.
- [ ] **Step 2:** Run them. Expected: FAIL.
- [ ] **Step 3: Implement** a token bucket per key in a `ConcurrentHashMap`. Place the filter after `TenantContextFilter`. Add `Retry-After` to the exposed CORS headers.
- [ ] **Step 4: Phone.** A record that gets 429 stays queued and the round stops. Test: `sync_429_keepsRecordQueued`.
- [ ] **Step 5:** Run both classes, the ingest tests and the phone sync tests. Expected: PASS. Commit: `feat(security): request limits per user and device`.

### Task 3: Demo data cannot reach a real system (S10)

**Files:** every file in `supabase/seed/`, `scripts/scratch-db.sh`, `README.md`, `test/SeedSmokeTest.java`

- [ ] **Step 1:** Put this at the top of each seed file, before anything else:

```sql
do $$ begin
    if coalesce(current_setting('bumi.allow_demo_seed', true), '') <> 'on' then
        raise exception 'demo data refused: set bumi.allow_demo_seed = on, only on a development database';
    end if;
end $$;
```

- [ ] **Step 2:** In `scratch-db.sh`, run `alter database postgres set bumi.allow_demo_seed = 'on'` before the seeds. In README §1, give the same line for a local Supabase stack.
- [ ] **Step 3:** `SeedSmokeTest.everySeedFile_startsWithTheGuard` reads the folder and checks each file, so a new seed cannot forget it.
- [ ] **Step 4:** Build a scratch database: works. Unset the value and run one seed: refused, nothing written. Commit: `fix(seed): demo data only on a development database`.

### Task 4: PIN, sign-out and backup on the phone (S8, S9)

**Files:** `mobile/lib/core/auth/offline_session_manager.dart`, the session controller with `confirmSignOutAndWipe`, `mobile/android/app/src/main/AndroidManifest.xml`, the PIN screens, `mobile/pubspec.yaml`, `mobile/test/offline_session_manager_test.dart`

**Interfaces:**
- Produces: `static Future<String> hashPin(String pin, String salt)`, stored as `pbkdf2$210000$<hash>`; `isValidPin` for a new PIN takes exactly 6 digits, `isValidPinEntry` for unlocking takes 4 to 6.

- [ ] **Step 1: Write the failing tests:** `newPin_isStoredAsPbkdf2`; `oldSha256Pin_unlocksOnceAndIsRehashed`; `wrongPin_neverRehashes`; `fiveWrongTries_removeThePin` still holds; `newPin_needsSixDigits`; `signOut_endsTheSupabaseSession_evenOffline` (local data is wiped even when the call fails).
- [ ] **Step 2:** Run them. Expected: FAIL.
- [ ] **Step 3: Implement** with a maintained PBKDF2 package; `crypto` has none. Run it outside the UI thread. On a mid-range phone, unlocking should take under one second; measure it and write the number down.
- [ ] **Step 4:** Sign-out calls `auth.signOut(scope: SignOutScope.local)` before the wipe. It must not remove the database key of Task 5, because unsent work stays on the phone. Set `android:allowBackup="false"` and data extraction rules that exclude everything. On iOS, leave the database folder out of the backup.
- [ ] **Step 5:** Fingerprint or face with `local_auth`: offered after a PIN is set, off by default, only inside the same time window as the PIN, and the PIN always remains. Test: `biometric_neverExtendsTheOfflineWindow`.
- [ ] **Step 6:** `flutter analyze`, the auth tests, then the full phone tests. Commit: `feat(mobile): slow PIN hash, real sign-out, no backup, fingerprint unlock`.

### Task 5: Encrypted phone database (S8)

**Files:** `mobile/lib/core/db/local_database.dart`, create `mobile/lib/core/db/database_key.dart` and `mobile/lib/core/db/encrypt_migration.dart`, `mobile/test/local_database_test.dart`

**Interfaces:**
- Produces: `Future<String> DatabaseKey.obtain(SecureKeyValueStore store)`, 32 random bytes made once; `Future<void> encryptExisting(String plainPath, String encryptedPath, String key)`.

- [ ] **Step 1: Choose the package.** Try `sqflite_sqlcipher` with the current Flutter on Android and iOS. It must keep the `sqflite` interface, so the rest of the app does not change. If it does not build, stop and ask the owner.
- [ ] **Step 2: Write the failing tests:** `existingRecords_surviveEncryption` (unsent records, photos queue and cursors are equal before and after); `interruptedEncryption_startsAgain` (a half-written encrypted file is thrown away, the old one is still used); `plainFile_isRemovedOnlyAfterTheNewOneOpens`; `missingKey_startsEmptyAndSaysSo`. SQLCipher does not run in the plain test setup, so test the order of steps with a fake copier, and the real copy in Step 4.
- [ ] **Step 3: Implement:** copy into a new file, open it, compare the row count of every table, then delete the old file. Photo files are not encrypted by this; keep them in the app's private folder.
- [ ] **Step 4 (needs a real phone):** install the current version, make 5 records and 2 photos in flight mode, install the new version over it, open, sync. Expected: everything arrives once. Then check with `adb` on a debug build that the database file does not start with `SQLite format 3`.
- [ ] **Step 5:** Commit: `feat(mobile): encrypt the local database`.

### Task 6: The API gets its own database role (S5, prepares S4)

**Files:**
- Create: `supabase/migrations/055_api_role.sql`, `test/security/ApiRoleSchemaTest.java`

**Interfaces:**
- Produces: role `bumi_api` (no login); procedure `apply_api_policies()`, safe to run again; every later migration that makes a table ends with `call apply_api_policies();`.

What the procedure does, for each table in `public` with row level security:

1. Moves each insert, update, delete and "all" policy to the role: `alter policy … to bumi_api`.
2. Where a kind of write has no policy, makes one named `<table>_api_<ins|upd|del>` for `bumi_api`. With a `farm_id` column the condition is `auth_has_farm_role(farm_id, 'field_operator')`; with only `organization_id` it is `auth_has_org_role(organization_id, 'field_operator')`; else `true`.
3. Where there is no select policy at all, makes one for `bumi_api` by the same rule. An existing select policy is not touched.
4. Grants select, insert, update and delete to `bumi_api`; takes insert, update and delete from `authenticated` and `anon`.

The migration also makes the role (`bumi_api` is a member of `authenticated`, so existing read policies hold for it), lets the server's own role switch to it, grants sequences and functions, and sets default rights so that new tables are closed to direct writers.

- [ ] **Step 1: Write the failing tests** (database, demo data):

| Test | Asserts |
|---|---|
| `directUser_cannotWriteAnyTable` | for every table: `has_table_privilege('authenticated', …)` is false for insert, update and delete, also after the test granted them and called the procedure again |
| `everyTable_hasRulesForTheApiRole` | each table with row level security has a select, insert, update and delete policy that holds for `bumi_api` |
| `tablesOpenToEveryRequest_areListed` | tables whose rule is `true` equal a fixed list in the test, each with a reason beside it |
| `apiRole_staysInsideItsFarm` | as operator of Alpha under `bumi_api`: insert a reading for Alpha works, for Bravo fails |
| `directUser_stillReadsOwnFarm` | as `authenticated`, Alpha's operator still sees one farm |
| `runningTwice_changesNothing` | same policies before and after a second call |

- [ ] **Step 2:** Run it. Expected: FAIL.
- [ ] **Step 3:** Write the migration. Rebuild the scratch database and run the test. Expected: PASS.
- [ ] **Step 4:** Apply it once on a local Supabase stack. There the `postgres` role is not a superuser: check that it may make the role, make it a member of `authenticated`, and switch to it. Write the result in the plan before going on.
- [ ] **Step 5:** With the setting still off, run the full server tests. Expected: the same counts as before this task. Commit: `feat(db): own role for the API, no direct writes`.

### Task 7: Requests run under that role (S4)

**Files:** `application.yml`, `backend/config/TenantAwareDataSourceConfig.java`, tests as needed

- [ ] **Step 1: Measure first.** Run the full server tests with `BUMI_DB_RLS_ROLE=bumi_api` and list each failure with its table and route. **Stop and show the owner the list** if more than 30 routes fail: then this task needs its own plan.
- [ ] **Step 2:** Settle each failure in one of three ways, and write down which:
  - the rule was wrong: correct it in `apply_api_policies()`;
  - the request reads or writes something its user may not see, on purpose (a queue, retry keys, results hidden from operators): run that one step without the user's role, through one small helper, `PrivilegedDb.run(Supplier<T>)`, which uses its own connection;
  - it really reaches too far: a found fault, fix the code.
- [ ] **Step 3: Tests.** `pooledConnection_losesTheRoleAfterARequest`: with a pool of 1, a request followed by a job; the job's `current_user` is the server's own role, also after the request failed. `forgottenCheck_isStoppedByTheDatabase`: a test-only route without `FarmAccessGuard` that reads Bravo's zones as Alpha's operator returns none.
- [ ] **Step 4:** Compare the time of the twenty most used routes with the role off and on, with demo data. Write down anything more than 30 % slower.
- [ ] **Step 5:** Open every web page and do one phone sync with the role on, together with [Prove what is built](2026-12-26-prove-what-is-built.md) Task 4 if that is still to do.
- [ ] **Step 6:** Make `bumi_api` the default. An empty `BUMI_DB_RLS_ROLE` still switches it off, as a way back. Commit: `feat(security): requests run under a restricted database role`.

### Task 8: Documents

- [ ] For each branch: new section in `about_project.md` §2, finished items out of §4.2, fixed issues out of §3.3, new settings in README §2. In §3.5, close "Two doors to the data" after Task 6. In §3.4, add the rule that a migration with a new table ends with `call apply_api_policies();`. Ask before merging.

## Needs a person

| Who | What |
|---|---|
| Owner | the decisions above, above all 3 (limits), 5 (6-digit PIN) and 6 (encryption) |
| Anyone with an Android phone | Task 5, Step 4 |
| Owner | go or stop after Task 7, Step 1 |

## Not in this plan

- Two-step sign-in, and scanning for leaked secrets and old packages. The scan belongs in the CI plan.
- A web page to set scopes: part of the team page (§4.4, slice B).
- Queue ownership (D1) and keeping phone data fresh: [Phone safety](2026-12-26-phone-safety.md). Build it before Tasks 4 and 5 here. It changes sign-out (unsent work stays on the phone) and the local database (version 4).
- Limits shared by several servers.
