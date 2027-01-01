# UAT known gaps: context for the fix

**Status:** all six gaps are implemented on `fix/uat-known-gaps`, uncommitted. Not checked in a browser or on a real phone.
**Source:** section 3 of the [BA/UAT scenario matrix](../../uat-ba-scenarios.md).
**Goal:** close all six gaps so that the ten sub-cases marked `[KNOWN GAP]` can pass.

Everything below comes from reading the code on 1 January 2027 at `c8e06bef`. Nothing was run. Points marked **Check** were not confirmed.

## 1. Start here

- **Branch:** `fix/uat-known-gaps` exists and holds no fix yet. It starts from `c8e06bef`, which adds the scenario matrix. That commit is **not on `main`**, so a worktree cut from `main` does not have `docs/uat-ba-scenarios.md`.
- **Other sessions** work in worktrees of this repository. Stage only your own files.
- **Migration number:** `main` ends at `156`. `157` is used on `feat/bioconversion-substrate-fefo`, and two worktrees each hold an uncommitted `158`. Use `159` or later and check again before merging.
- **Scope:** the six gaps only. Glove mode, the repeat-last-entry button and voice notes also have no screen, but they are not among the six.
- Do not merge or push unless the user asks.

| Gap | Sub-cases | Area | Size |
|---|---|---|---|
| BA-01 Role names on the phone | `BA-01-025`, `BA-01-026` | Mobile | Small |
| BA-12 Soil test form for agronomists | `BA-12-004` | Web | Small |
| BA-15 New care case for vets | `BA-15-014` | Web | Small |
| BA-20 Parasite card on the phone | `BA-20-014` | Mobile | Medium |
| BA-33 Missing audit log entries | `BA-33-013` to `BA-33-016` | Backend, SQL, web | Medium |
| BA-05 Switch crew by PIN | `BA-05-009` | Mobile, security | Large |

Suggested order: the order of the table. The gaps are independent. BA-01, BA-20 and BA-05 all touch `home_screen.dart`, `profile_screen.dart` or the ARB files, so one person should do them.

## 2. The gaps

### BA-01: the phone calls vets and agronomists "Field Operator"

- **Cause:** `_roleLabel` falls through to `l10n.roleFieldOperator` for any unknown role. It is copied in two files: `mobile/lib/features/home/home_screen.dart:40` and `mobile/lib/features/profile/profile_screen.dart:37`.
- **Fix:** add `vet` and `agronomist`, in one shared function used by both screens. Add two ARB keys in `app_en.arb` and `app_id.arb`.
- **Wording already used on the web:** "Veterinarian" / "Dokter hewan" and "Agronomist" / "Agronomis" (`role.vet`, `role.agronomist` in `frontend/src/i18n`).
- **Done when:** both screens show the right name in both languages, and `field_operator` is unchanged.

### BA-12: agronomists cannot open the web soil test form

- **Cause:** the form is only in **Field setup** (`frontend/src/components/SetupPanel.tsx`). Two things block an agronomist: the `Setup` view has no specialist access, and `SETUP.soilTest.role` is `supervisor` (`frontend/src/lib/setup.ts:75`). `atLeast` is always false for specialists, because their rank is 0 (`frontend/src/lib/roles.ts`).
- **The API already allows it:** `POST /farms/{farmId}/soil-tests` accepts supervisor and above, or an agronomist with the right scope (`SoilNutrientController`).
- **Fix:** offer the same form on the **Crops** page, which agronomists can open. `CropsPage` is in `frontend/src/components/OperationsPages.tsx`. Reuse `SETUP.soilTest.fields`, `soilTestReady` and the submit path in `frontend/src/api/client.ts:446`.
- **Do not** open the whole `Setup` view to agronomists. It holds farm settings they must not change.
- **Done when:** an agronomist and a supervisor can save a soil test from **Crops**, and a field operator does not see the form.

### BA-15: vets cannot see "New care case" on the web

- **Cause:** `LivestockOperations.tsx:53` sets `canManage` to supervisor and above and passes it to `SickCareCasesSection` (line 577).
- **The API already allows it:** creating a case and adding an event both go through `requireLivestockCare` with supervisor as the minimum. That helper also lets a vet with the `livestock` scope in (`HealthController.java:52`).
- **Trap:** the same `canManage` also controls **Create care work order**. `POST /farms/{farmId}/work-orders` is for supervisors only, so a vet would get `403`. Split the two: one flag for creating and updating cases (supervisor or vet), one for the work order (supervisor).
- **Pattern to copy:** `canCheckPregnancy = canManage || farm.role === 'vet'` on line 55.
- Leave `canManage` itself alone. It guards many other forms in that file.
- **Done when:** a vet sees **New care case** and **Update status** but not **Create care work order**, and a field operator sees none of them. Tests go in `SickCareCasesSection.test.tsx`.

### BA-20: the phone's parasite card is on no screen

- **What exists:** `ParasiteControlCard`, `ParasiteCueRow.fromJson` and `buildParasiteCueActionRecord` in `mobile/lib/features/livestock/`, with a test in `mobile/test/parasite_control_cue_test.dart`.
- **What is missing is more than the mount.** `api_client.dart` has no call for the cues, the phone does not store them, and the sync code does not handle the queued types `parasite_cue_acknowledge` and `parasite_cue_defer`. Queuing one today would leave a record that nothing sends.
- **API:** `GET /farms/{farmId}/livestock/parasite-control/cues`; `POST .../cues/acknowledge` (field operator, vet and above); `POST .../cues/defer` (supervisor, vet and above). Both writes take an `Idempotency-Key`.
- **Pattern to copy:** `mobile/lib/features/care/care_cue.dart` downloads and stores care reminders for offline use. `NeedsCareTodaySection` in `home/today_sections.dart` shows how a My Work section is built, and it is mounted at `home_screen.dart:350`.
- **Fix:** fetch and store the cues during sync, show the card on My Work for due cues, and show it only with the `livestock` scope and module.
- **Smaller option:** read-only cards first. The card's `onAcknowledge` is optional, and `BA-20-014` only asks that the card shows the cues. Say so in the docs if acknowledging is left out.
- **Rules:** the card is advice only. It must not create a treatment or move stock. A herd without history shows **Unscheduled** and `—`, never overdue.
- **Done when:** the cues show on My Work, also offline, and nothing shows without the livestock module or scope.

### BA-33: entries missing from the audit log

`AuditLogService` joins six history tables with `union all`. Four kinds of entry are missing.

| Entry | Is there history today? | What to do |
|---|---|---|
| Calculation runs | Yes: `calculation_runs` is append-only, with `module`, `status`, `requested_by` (`null` means the system) and `finished_at` | Add a union branch |
| Irrigation approvals | Yes: `irrigation_plans` has `approved_by/at`, `rejected_by/at`, `reject_reason`, `cancelled_by/at` and `cancel_reason` | Add a branch each for approve, reject and cancel |
| Module changes | **No.** `org_module_configs` is updated in place and keeps only the last change | New append-only table |
| Team changes | **No.** The membership tables are updated in place, and granting access stores no actor | The same new table |

**Code to change**

- `backend/.../audit/AuditLogService.java`: add the names to `ENTITY_TYPES` and the branches to `BASE_UNION`. **Trap:** line 140 binds `farmId` exactly six times. Every new `?` in the union needs one more.
- `frontend/src/components/AuditLogPanel.tsx:19-24`: a hard-coded list of entry types. Add the new ones, with labels in `en.ts` and `id.ts`.
- `actor_type` should be `system` when a calculation run has no `requested_by`.

**Suggested table:** one append-only table for both module and team changes, with organization, an optional farm, entry type, subject, action, old value, new value, actor and time. Follow `154_biosecurity_gate_logs.sql` for the `forbid_mutation` trigger, row-level security, the `bumi_api` insert policy and the final `call public.apply_api_policies()`. Changes made before the migration cannot be recovered. Do not invent them.

**Where changes are written**

| Place | Change |
|---|---|
| `service/ModuleConfigService.java:60` | Module switched on or off |
| `team/OrgTeamService.java`, `invite` and `revokeInvite` | Existing user added, invite sent or revoked |
| `team/OrgTeamService.java`, `updateMember` | Role changed or member deactivated. This also revokes their farm access |
| `team/OrgTeamService.java`, `upsertFarmAssignment` | Farm access, scopes or expiry changed |
| `team/OrgTeamService.java`, `claimPendingInvites` | Invite accepted; the actor is the new member |
| `service/MemberService.java:56`, `setScopes` | Scopes changed. It has no actor parameter today |
| `setup/CompanyService`, `AdminBootstrapService`, `DemoFarmService` | First owner at setup. Optional |

Write the history row in the **same transaction** as the change. `ModuleConfigService.setEnabled` and `MemberService.setScopes` have no visible `@Transactional`. Log only real changes: switching a module to the state it already has adds no entry.

**Decide:** the log is read per farm, but module and role changes belong to the organization. Suggested rule: organization-wide entries show on every farm of that organization, and farm access entries show only on that farm. Entries of another organization must never appear.

**Check:** whether `calculation_runs` also holds runs without a zone, and whether many daily runs push other entries off the first page.

**Done when:** each of the four kinds can be found with the filter and in the CSV export, supervisors still get `403`, and another organization's entries never show. Tests go in `AuditLogApiTest`, `OrgTeamServiceTest` and a module switch test.

### BA-05: switching crew by PIN has no screen

**This is not just a missing button.** The code underneath is incomplete, and mounting it as it is would break sending.

What exists in `mobile/lib/core/auth/offline_session_manager.dart`: `registerCrewProfile`, `listCrewProfiles` and `switchCrewWithPin`. Only tests call them, so no phone has a crew profile today.

Problems to solve first:

1. **One refresh token for the whole phone.** `bumi.refresh_token` holds a single token. After switching from A to B, the token still belongs to A. `_doRefreshToken` in `farm_context_provider.dart:312` then notices that the user differs and returns `false`, so B's records are never sent. This check protects against sending as the wrong person. **Do not weaken it.** Each crew profile needs its own refresh token, updated every time the server replaces it.
2. **The app state does not change.** `switchCrewWithPin` only rewrites stored values. `FarmContextController` keeps A's `state.userId` and `_accessToken`. A switch must call `abortSync()`, drop the access token, load B's state and refresh the counts.
3. **PIN tries are not limited.** Normal unlock removes the PIN after `maxPinAttempts` (5) wrong tries. `switchCrewWithPin` has no counter or waiting time, so it can be guessed without limit.
4. **Signing in clears the PIN.** `recordOnlineAuth` clears the PIN when a different person signs in, and `wipeSession` deletes all stored values, crew profiles included. Decide what "sign out" means on a shared phone.
5. **Nobody registers a profile.** Do it when a worker sets their Shift PIN (`offline_pin_tile.dart:146`).

Must stay true:

- B never sees, sends, edits or deletes A's queued records, photos or drafts. The queue is filtered by `userId` in the database, `sync_engine.dart` and `attachment_uploader.dart`. Keep it that way.
- The offline grace period counts from each person's own last online sign-in.
- Drafts belong to one user (`BA-63-007`).

**Done when:** B can take over from A by PIN without signing out, also offline; each person's records arrive under their own name; and wrong PINs are limited. Add tests for the switch itself, token separation, the try limit and queue isolation. Existing tests are in `mobile/test/ergonomics_part2_test.dart`.

**If this grows too large,** ship the other five gaps first and keep BA-05 open. A half-finished switch is worse than none.

## 3. Rules that apply

- No user-facing text in `.dart`, `.ts` or `.tsx` files. Every string needs an English and an Indonesian entry.
- A new table needs demo data in `supabase/seed/099_full_demo_dev_seed.sql`.
- Hiding a button is only a hint. The API and the database must refuse the action too.
- A missing value shows `—`, never `0`.
- Write the failing test first.

## 4. Tests

Run the affected tests, not the full suites.

- **Backend:** tests that use a database run only when `BUMI_IT_DB_URL`, `BUMI_IT_DB_USER` and `BUMI_IT_DB_PASSWORD` are set; without them they are **skipped, not passed**. The user wants them run against the development database in `backend/.env`. Also set `BUMI_DB_RLS_ROLE=bumi_api`, or missing policies will not show. Run `ContractTest` and `OpenApiTest` if an API answer changes.
- **Web:** the tests beside each changed component, then the type check.
- **Phone:** the affected files in `mobile/test`, then `flutter analyze`. Manual checks use the real phone, not an emulator.

## 5. Documents to update when a gap is closed

1. `docs/uat-ba-scenarios.md`: remove the `[KNOWN GAP]` tag from its sub-cases, the gap line in the parent story and the row in section 3, and lower the count in section 5.2. Also correct what depended on it: BA-05 in sections 3 and 5.1, and the steps of `BA-12-003`, `BA-15-013` and `BA-20-014`. Keep the sub-case numbers.
2. `about_project.md`: follow the documentation rules in `CLAUDE.md`. §2.4 describes the audit log; §1.7 lists the migrations.
3. Two lines found to be out of date, not part of the six gaps: `docs/manual-field-test-checklist.md:7` says `#/audit-log`, but the route is `#/auditlog`. `about_project.md` line 1816 describes an audit log that covers runs and approvals, which becomes true only when BA-33 is closed.
