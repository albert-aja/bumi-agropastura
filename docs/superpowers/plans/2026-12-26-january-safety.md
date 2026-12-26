# January Safety Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Before 1 January 2027, keep unconfirmed water limits from switching on by themselves, label unconfirmed numbers, close two permission holes, and repair two faults.

**Architecture:** One migration (`053`) keeps water balance on version 1, adds a computed "placeholder" column, closes direct writes to irrigation plans, and holds the farm rules (who writes memberships, valid time zones). The server isolates each farm in its scheduled jobs and reports which numbers are unconfirmed. The web shows that as a notice and in the trace drawer.

**Tech Stack:** Java 21 / Spring Boot 3.3, MyBatis-Plus + `JdbcTemplate`, PostgreSQL 16, React 18 + TypeScript + Vitest, Flutter.

**Spec:** No separate spec. Source: `about_project.md` §4.1 and issues A1, S1, S2, R1 and D11 in §3.3.

## Status

**Update 26 December 2026: built and on `main`** (`daf6b4c` to `b1c7291`, merged as `77a8b09`). Migration `053_january_safety.sql`, the per-farm job fix, the "unconfirmed" API and the web and phone labels are in; the service reminder fault (D11) was fixed earlier; creating a company calls `pin_water_balance_v1`. The boxes below were not ticked. **Not confirmed by this note:** the cut-over check of Task 6 Step 1, and a test run on the final code. Checked by reading commits and files only.

Written 26 December 2026 from reading the code on `6d9cdec`, before the build.

## Decisions (please check these)

1. **Water balance stays on version 1** until an agronomist confirms version 2. Every existing company gets a setting dated 2027-01-01 that names version 1 and copies its values in force on 2026-12-31. The global row stays, because stored settings are never edited.
2. **Going live later is one row:** a new global setting with a later date and confirmed values replaces the company rows by itself (§2.66).
3. **New companies are not covered.** A company made after migration `053` gets version 2 from 2027-01-01. The setup wizard (`054`) must add the same row; Task 6 writes that into its plan. Demo data is loaded after the migrations, so the demo company also runs version 2.
4. **"Unconfirmed" is read from the note** of a setting or parameter row: it contains `placeholder` or `pending`. A confirmed row is a new row without those words. Nobody has to keep a second flag right.
5. **The label is a notice per page plus one line in the trace drawer,** not a tag on every table cell.
6. **The phone shows one fixed line on the alert list.** It has no other calculated values, and the line needs no download. Remove it when the limits are confirmed.
7. **Irrigation plans lose the direct delete right too,** not only insert and update. The API is the only writer.
8. **Only names such as `Asia/Jakarta`, or `UTC`, are valid time zones.** The migration stops and names the farms if a stored one is wrong.

## Global Constraints

- Migration number `053` (register in `about_project.md` §3.4). Check it again when merging.
- Migration `053` must be applied **before 2027-01-01 00:00 farm time**. If it is late, days already calculated with version 2 must be recalculated.
- Work in a new worktree from `main`, branch `feat/january-safety`. Other sessions use the main folder.
- UI text only in `frontend/src/i18n/{en,id}.ts` and `mobile/lib/l10n/app_{en,id}.arb`, same keys in both languages.
- Stored settings, parameters and runs are never updated or deleted.
- With `BUMI_DB_RLS_ROLE` set (off by default), requests run under the restricted role and irrigation plan writes will fail after Task 1. Item S4 must solve that before the role is switched on.
- Database tests: `bash scripts/scratch-db.sh && source scripts/scratch-db.env`, then `cd backend && mvn test -Dtest=<Class>`. Use an own `BUMI_PG_NAME` and `BUMI_PG_PORT`, because the script deletes a container of the same name.
- `backend/...` means `backend/src/main/java/com/bumi/agropastura/...`; `test/...` means `backend/src/test/java/com/bumi/agropastura/...`.

## Review Focus

1. A company already has its own setting dated 2027-01-01: the migration keeps it and does not fail. (Task 1)
2. A company has its own version 1 values: the new row copies those, not the global ones. (Task 1)
3. A farm manager edits their own membership row to add scopes: refused. (Task 1)
4. One farm has a broken time zone: the other farms still get their nightly runs and sensor summaries. (Task 3)
5. The "unconfirmed" request fails: the page still works, without a notice and without an error. (Task 5)

---

### Task 1: Migration `053`

**Files:**
- Create: `supabase/migrations/053_january_safety.sql`
- Create: `test/platform/JanuarySafetySchemaTest.java`

**Interfaces:**
- Produces: column `is_placeholder boolean` on `calc_config_versions`, `crop_profile_versions`, `soil_profile_versions`, `crop_water_param_versions`, `soil_water_param_versions`; function `pin_water_balance_v1(p_org uuid) returns void`, not executable by `authenticated` or `public`; trigger `trg_farms_timezone` on `farms`.

- [ ] **Step 1: Write the failing test.** Copy the class annotations and `db(...)` method from `Phase1HardeningSchemaTest` (`@Transactional`). Run user-level cases as in `H1HardeningTest.dbRlsUnderAuthenticatedRole…`: `grant` the needed table rights to `authenticated`, `set local role authenticated`, set `request.jwt.claim.sub`. Expected failures come last in a test, because they abort the transaction. Demo ids: company `a0…01`, farm Alpha `c0…01`, owner `b0…01`, supervisor `b0…03`, operator `b0…04`.

| Test | Asserts |
|---|---|
| `pin_copiesTheCompanysOwnVersion1` | new company with an own `water_balance` row (version 1, module version 1, from 2026-06-01, config `{"sensor_drift_mm":33}`); after `pin_water_balance_v1`, its row dated 2027-01-01 has `module_version = 1` and the same config |
| `pin_copiesTheGlobalVersion1_whenTheCompanyHasNone` | config equals the global `water_balance` version 1 row |
| `pin_twice_orWithAnOwnRowOnThatDate_changesNothing` | row count for that company and date stays 1, config unchanged |
| `placeholder_isReadFromTheNote` | rows with notes `PLACEHOLDER x`, `seed v1; … pending agronomy review`, `confirmed by A. on 2027-02-01`, null give true, true, false, false |
| `operator_cannotInsertAPlanDirectly` | operator insert into `irrigation_plans` with status `planned` throws |
| `supervisor_cannotApproveDirectly` | supervisor `update irrigation_plans set status = 'planned'` changes 0 rows |
| `farmManager_cannotChangeOwnScopes` | company member with role `supervisor` and a farm membership `manager` on Alpha: update of own `scopes` changes 0 rows |
| `owner_canStillWriteMemberships` | owner update of a membership on Alpha changes 1 row |
| `timezone_acceptsKnownNames` | `Asia/Jakarta`, `Asia/Pontianak`, `Asia/Makassar`, `Asia/Jayapura`, `UTC` accepted |
| `timezone_refusesOthers` | one parameterized case each: `Asia/Jakata`, `WIB`, `GMT+7`, `asia/jakarta`, empty text |

- [ ] **Step 2:** Run `mvn test -Dtest=JanuarySafetySchemaTest`. Expected: FAIL (function and column do not exist).

- [ ] **Step 3: Write the migration** `053_january_safety.sql`:

```sql
-- 1. unconfirmed values, read from the note. A generated column does not fire the immutability triggers.
alter table calc_config_versions      add column is_placeholder boolean not null
    generated always as (coalesce(notes, '') ~* '(placeholder|pending)') stored;
-- the same line for crop_profile_versions, soil_profile_versions, crop_water_param_versions, soil_water_param_versions

-- 2. stay on water balance version 1 (A1)
create function pin_water_balance_v1(p_org uuid) returns void
language sql set search_path = public as $$
    insert into calc_config_versions (module, version, module_version, effective_from, organization_id, config, notes)
    select 'water_balance',
           coalesce((select max(version) from calc_config_versions
                      where module = 'water_balance' and organization_id = p_org), 0) + 1,
           1, date '2027-01-01', p_org, c.config,
           'stays on water_balance@1; version 2 values pending agronomic review'
      from (select config from calc_config_versions
             where module = 'water_balance' and module_version = 1 and effective_from <= date '2026-12-31'
               and (organization_id is null or organization_id = p_org)
             order by effective_from desc, organization_id nulls last, version desc limit 1) c
     where not exists (select 1 from calc_config_versions
                        where module = 'water_balance' and organization_id = p_org
                          and effective_from = date '2027-01-01')
$$;
revoke execute on function pin_water_balance_v1(uuid) from public, authenticated;
select pin_water_balance_v1(id) from organizations;
```

Then, in the same file:
- **S1**: drop policies `irrigation_plans_ins`, `irrigation_plans_upd` and `irrigation_plans_del`. Keep `irrigation_plans_sel`.
- **S2**: replace policy `farmm_write` on `farm_memberships` with one of the same name whose `using` and `with check` are `exists (select 1 from farms f where f.id = farm_id and auth_has_org_role(f.organization_id, 'owner'))`.
- **R1**: `check_farm_timezone()`, a `before insert or update of timezone on farms` trigger. A name is valid when it is `UTC`, or matches `^[A-Z][A-Za-z_]+/` and exists in `pg_timezone_names`. Otherwise raise `invalid farm timezone: %` with errcode `23514`. Before creating the trigger, a `do` block raises an exception that lists the codes of existing farms that fail the same rule.

- [ ] **Step 4:** Rebuild the scratch database and run the test again. Expected: PASS.
- [ ] **Step 5:** Run `-Dtest=Phase1HardeningSchemaTest,H1FoundationSchemaTest,H1HardeningTest,SeedSmokeTest,ConfigResolverTest,CalcPlatformSchemaTest,IrrigationPlanCancelTest`. Expected: PASS.
- [ ] **Step 6:** `git commit -m "fix(db): keep water balance v1, close direct plan and scope writes, check farm time zones"`

---

### Task 2: Service reminders can be saved (D11)

The two casts of Step 3 were seen as an uncommitted change in the main folder on 2026-12-26. Check `main` first; if they are there, only do Steps 2, 4 and 5.

**Files:**
- Modify: `backend/service/EquipmentService.java` (`setServiceInterval`)
- Test: `test/EquipmentApiTest.java`

- [ ] **Step 1:** Run `mvn test -Dtest=EquipmentApiTest`. Expected: `serviceInterval_isSupervisorOnlyAndIdempotent…` FAILS. It is the existing proof of the fault.
- [ ] **Step 2:** Add the test `serviceInterval_canBeCleared`: set `{"intervalDays":30,"observedAt":…}`, then send both intervals as null; expect 200, and `serviceIntervalDays`, `serviceBaselineAt` and `serviceBaselineHours` null in the list.
- [ ] **Step 3:** In the update statement, write the two values as `?::timestamptz` (baseline date) and `?::numeric` (baseline hours). Nothing else changes.
- [ ] **Step 4:** Run the class again. Expected: PASS, all tests.
- [ ] **Step 5:** `git commit -m "fix(equipment): service reminders can be saved"`

---

### Task 3: One farm cannot stop the others (R1)

**Files:**
- Modify: `backend/platform/jobs/NightlyScheduler.java`, `FieldModuleScheduler.java`, `FaunaScheduler.java`, `TelemetryAnalyticsScheduler.java` (each `tick()`)
- Modify: `backend/iot/agg/AggregationService.java` (`zones()`, `requests`, `closedHours`, `lateTargets`)
- Test: `test/platform/jobs/TriggersTest.java`, `test/iot/agg/AggregationTest.java`

- [ ] **Step 1: Write the failing tests.** Make a broken farm inside the rolled-back test: `alter table farms disable trigger trg_farms_timezone`, then insert a farm in the demo company with time zone `Asia/Jakata`.
  - `TriggersTest.nightly_brokenFarmDoesNotStopOthers`: `at("2026-03-05T18:30:00Z").tick()` does not throw and `alphaNightly(D).size()` is 3.
  - `TriggersTest.otherSchedulers_brokenFarmDoesNotStopOthers`: `tick()` of the other three schedulers does not throw.
  - `AggregationTest.brokenTimezone_skipsThatFarmOnly`: the class's own farm and the broken farm both have an attached soil probe with readings; `runOnce` does not throw, the good farm gets its hourly and daily features, the broken farm gets none.
- [ ] **Step 2:** Run `mvn test -Dtest=TriggersTest,AggregationTest`. Expected: the new tests FAIL with a zone error.
- [ ] **Step 3: Schedulers.** Move the body of each farm loop into a private method for one farm and call it in `try`/`catch (RuntimeException e)`, with `log.error("<job> of farm {} failed", farm.getId(), e)`. This is the pattern of `WeatherSyncWorker.eachFarm`.
- [ ] **Step 4: Aggregation.** `zones()` returns only farms whose name is in `pg_timezone_names` and accepted by `ZoneId.of`; log an error with the farm id for each one left out. Hours, requests and late readings of a farm that is not in the map are skipped. In `lateTargets`, filter with `f.id = any(?)`, because the SQL itself fails on a bad name. A skipped re-aggregation request stays in its table.
- [ ] **Step 5:** Run `mvn test -Dtest=TriggersTest,AggregationTest,FaunaAnalyticsServiceTest,TelemetryAnalyticsServiceTest,HydraulicsLineRunTest`. Expected: PASS.
- [ ] **Step 6:** `git commit -m "fix(jobs): a broken farm time zone no longer stops other farms"`

The watermark moves on while a farm is skipped, so its missed hours are not filled by themselves after the name is corrected. Task 6 documents this: add rows to `aggregation_requests` for that farm.

---

### Task 4: The server says which numbers are unconfirmed (A1)

**Files:**
- Create: `backend/service/UnconfirmedValuesService.java`
- Modify: `backend/dto/ApiDtos.java`, `backend/service/QueryService.java`, `backend/controller/ApiController.java`
- Test: `test/ApiFlowTest.java`, create `test/service/UnconfirmedValuesServiceTest.java`

**Interfaces:**
- Consumes: `is_placeholder` (Task 1).
- Produces:
  - `boolean UnconfirmedValuesService.run(UUID runId)`
  - `List<String> UnconfirmedValuesService.modules(UUID farmId, LocalDate date)`, sorted module keys
  - `RunDetailDto` gets a last field `boolean unconfirmedValues`
  - `GET /api/v1/farms/{farmId}/unconfirmed-modules` returns `["fauna.thi", …]` for the farm's current local date, `FIELD_OPERATOR` and up

- [ ] **Step 1: Write the failing tests.**
  - `run_trueWhenItsSettingIsAPlaceholder`, `run_trueWhenOnlyACropOrSoilRowIsAPlaceholder`, `run_falseWhenAllAreConfirmed`: insert runs and `run_input_refs` directly.
  - `modules_listsOnlyTheSettingInForce`: a module with a placeholder row, then a later company row noted `confirmed`, is listed before that date and not from that date on.
  - `modules_waterBalance_countsCropValues`: with a confirmed water setting but an active batch on a placeholder crop version, `water_balance` is still listed.
  - `ApiFlowTest.http_unconfirmedModules`: 200 for an operator of the farm, 403 for the stranger; the existing run detail test also expects `$.unconfirmedValues` to be `true`.
- [ ] **Step 2:** Run `mvn test -Dtest=UnconfirmedValuesServiceTest,ApiFlowTest`. Expected: the new tests FAIL.
- [ ] **Step 3: Implement.**
  - `run`: true when the run's `calc_config_version_id` row is a placeholder, or any of its `run_input_refs` of type `calc_config_version`, `crop_profile_version`, `soil_profile_version`, `crop_water_param_version` or `soil_water_param_version` points to a placeholder row.
  - `modules`: per module, the row in force by the rule of `ConfigResolver.resolve` (latest date, then company before global, then higher version), kept when it is a placeholder. Add `water_balance` when an active batch of the farm uses a placeholder crop version.
- [ ] **Step 4:** Run both classes again. Expected: PASS, except `ApiFlowTest.http_roleBoundaries…`, which fails on `main` already (§3.6).
- [ ] **Step 5:** `git commit -m "feat(api): tell which results use unconfirmed values"`

---

### Task 5: The label on web and phone (A1)

**Files:**
- Create: `frontend/src/components/UnconfirmedNotice.tsx`, `frontend/src/components/UnconfirmedNotice.test.tsx`
- Modify: `frontend/src/types/api.ts`, `frontend/src/api/client.ts`, `frontend/src/i18n/{en,id}.ts`, `TraceDrawer.tsx` and its test
- Modify: `Dashboard.tsx`, `ZoneWorkspace.tsx`, `HerdIntelligence.tsx`, `SensorsPage.tsx`, `AlertsPanel.tsx`, and the Alerts page in `OperationsPages.tsx`
- Modify: `mobile/lib/features/alerts/alerts_screen.dart`, `mobile/lib/l10n/app_{en,id}.arb`
- Test: `mobile/test/alerts_look_test.dart`

**Interfaces:**
- Consumes: the route and field from Task 4.
- Produces: `api.unconfirmedModules(farmId: string): Promise<string[]>`; `showsUnconfirmed(modules: string[], prefixes: string[] | null): boolean` (null means any module); `<UnconfirmedNotice farmIds={string[]} prefixes={string[] | null} locale={locale} />`.

| Page | Prefixes |
|---|---|
| Dashboard, Zone workspace | `water_balance`, `flora.` |
| Herd and pen tabs | `fauna.` |
| Sensors | `telemetry.` |
| Alerts page, alerts panel | null |

Text, exact:

| Key | English | Bahasa Indonesia |
|---|---|---|
| `unconfirmed.notice` | Some limits here are example values. An expert has not confirmed them yet. | Sebagian batas di sini adalah nilai contoh. Ahli belum memastikannya. |
| `unconfirmed.trace` | This result uses example values that an expert has not confirmed yet. | Hasil ini memakai nilai contoh yang belum dipastikan ahli. |
| phone `alertsUnconfirmedNote` | Some limits are example values. Check in the field before you act. | Sebagian batas adalah nilai contoh. Periksa di lapangan sebelum bertindak. |

- [ ] **Step 1: Write the failing tests.**

```tsx
expect(showsUnconfirmed(['fauna.thi'], ['fauna.'])).toBe(true)
expect(showsUnconfirmed(['fauna.thi'], ['water_balance', 'flora.'])).toBe(false)
expect(showsUnconfirmed([], null)).toBe(false)
expect(showsUnconfirmed(['hydraulics.line'], null)).toBe(true)
```

  In `TraceDrawer.test.tsx`: with `unconfirmedValues: true` the English and Indonesian trace texts appear; with `false` they do not. In `alerts_look_test.dart`: the alert list shows the note in both languages.
- [ ] **Step 2:** Run `npx vitest run src/components/UnconfirmedNotice.test.tsx src/components/TraceDrawer.test.tsx` in `frontend`. Expected: FAIL.
- [ ] **Step 3: Implement.** The component asks once per farm id and joins the answers. It shows `<Notice tone="warn">` when `showsUnconfirmed` is true. On a failed request it shows nothing. A late answer after a farm change is ignored, as in `TraceDrawer`.
- [ ] **Step 4:** Run `npx vitest run` and `npx tsc -b` in `frontend`. Run `flutter gen-l10n`, `flutter analyze` and `flutter test test/alerts_look_test.dart` in `mobile` with Flutter 3.47 or newer (`C:/Users/Albert/flutter/bin/flutter`). Expected: PASS.
- [ ] **Step 5:** Open each page in the table in a browser with demo data, in both languages. Expected: the notice shows once per page.
- [ ] **Step 6:** `git commit -m "feat(ui): label results that use unconfirmed values"`

---

### Task 6: Full check and documents

- [ ] **Step 1: Prove the cut-over.** On the scratch database with demo data, run `select pin_water_balance_v1('a0000000-0000-0000-0000-000000000001')`. Then calculate one zone for 2026-12-31 and 2027-01-01 through `POST /runs`. Expected: both snapshots have `module_version = 1`, and the second opens with the first one's closing value.
- [ ] **Step 2:** Write `docs/api/openapi.json` again with `BUMI_WRITE_API_DOCS=1`, then run the full server, web and phone tests. Expected: no failure that is not listed in `about_project.md` §3.6.
- [ ] **Step 3: `about_project.md`.** New section in §2 (next free number) with explanation and technical detail: the pin, how to switch to version 2 later, what "unconfirmed" means, and how to fill missed hours after a time zone fix. Remove the finished items from §4.1 and issues S1, S2, R1 and D11 from §3.3. Keep A1 open with "values still need review".
- [ ] **Step 4:** In `2026-12-26-start-without-sql-a.md`, Task 1, add: creating a company also calls `pin_water_balance_v1`, with a test, until version 2 is confirmed.
- [ ] **Step 5:** `git commit -m "docs: january safety"`. Ask before merging.

## Needs a person

- **Owner:** decision 1, before Task 1.
- **Agronomist, vet, irrigation engineer:** the real values. This plan only labels the numbers; it does not confirm them.

## Not in this plan

- Direct writes to readings and irrigation events (S5), and scope checks on routes (S3).
- Moving `flora.npk@1` onto the fertilizer ledger: it has its [own plan](2026-12-26-flora-npk-phase4c.md).
- A tag on every single value, and tags for salinity, line and capacity results, which have no results page yet. They appear through the notice on the Alerts page.
