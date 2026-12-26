# Harvest Reconciliation Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Compare field bunch counts, truck loads and mill weighbridge tickets, and show supervisors where fruit goes missing.

**Architecture:** Append-only record tables (corrections are new rows) feed two pure calculation modules, `harvest.trip@1` and `harvest.block@1`, run through the existing `ModuleRunner` / `ModuleRunRecorder` / `calc_jobs` path. Supervisors use a new web page; the crew uses two offline phone forms. Harvest rows are hidden from field operators in the API and in RLS.

**Tech Stack:** Java Spring Boot, JdbcTemplate, PostgreSQL 16, React + TypeScript + vitest, Flutter + Riverpod.

**Spec:** `docs/superpowers/specs/2026-12-25-harvest-reconciliation-design.md`

## Handover (2026-12-26, stopped by the user)

Read this before any task below. Where it differs from a task, this section wins.

### State

| Task | State |
|---|---|
| 1 Migration and access rules | done, reviewed (`f4e6967`; renumbered to 052 in `60476b1`) |
| 2 Trip calculation | done, reviewed (`2256313`, `268c486`) |
| 3 Block calculation | done, reviewed (`abe72ac`, `ecfcd16`) |
| 4 Set-up API | done, reviewed (`4bc0c2e`) |
| 5 Loads, tickets, corrections | done, reviewed (`20e7fe9`, `64b1bf0`) |
| 6 Run the calculations | built and reviewed (`52bbc3d`); **the fix for the review's one Important finding (`1b4cc34`) is not reviewed** |
| 7 to 12 | not started |

`main` was merged into the branch afterwards. Conflicts were in `CoreOpsController.harvest` and `CropOpsService.harvest`, which now joins corrections (this plan) with the pre-harvest-interval hold and `HARVEST_RECORDED` event (main). That join is **not reviewed**: a void skips the hold, a correction goes through it, and the event is published for new records only. `HarvestJobs` now uses `ConfigResolver.resolveForFarm`.

### Do first

1. **Do not deploy yet.** Until Task 8, field operators can see `HARVEST_*` alerts in the Java alert list (`SpatialQueryDao`, `AttachmentService` and alert readers need role checks).
2. Review `1b4cc34` (daily run retries lost trip calculations) and the merge commit's two harvest methods.
3. Read "Changes to the harvest plan" in `2026-12-26-fruit-bunch-delivery.md`: it changes Tasks 6 and 8 to 12 (palm entries in the harvested count through `current_harvest_counts`, `unplaced_palm_harvests`, ticket photo upload order). Task 6 is already built without them.

### Carried into later tasks

- Task 7: the database accepts any write-off reason text; validate the five values.
- Task 8: `AttachmentService.init` needs the `mill_ticket` case, gated by the crop module and scope.
- Task 9: filter out records before the start date (an excluded load is stored as `comparison: "voided"`; `provenance.excluded` tells them apart). Show `provenance.weighedBeforeLoaded` (a sign of a reused ticket).
- Tasks 9 to 11: `GET /harvest-reports` and the web and phone lists still read `harvest_reports`, so corrected and cancelled rows show. Read `current_harvest_reports`.

### Decisions for the owner

- Fruit cut before the start date but loaded after it raises a false `HARVEST_OVERLOADED` at rollout. Accept and document, or add a grace period.
- A load backdated to before the start date gets no check at all.
- `HARVEST_TICKET_MISSING` arrives 24 to about 48 hours after loading, because the run is daily.

### Small findings left open

- `avgKg` lacks `@Digits(integer = 5, fraction = 3)`; values like 0.0001 give a vague 422.
- Resending a bunch weight id with changed values returns 201 and keeps the old ones.
- No check `tare_kg >= 0` in the database (the API checks); a deduction above net weight is accepted.
- `harvest_reports.corrects_id` is not farm-scoped in the database (the service checks it).
- Truck load list reads loads and lines in two statements; a voided ticket stores the request's fields.
- `NOT_INDEPENDENT` stores only true or false, not which report caused it.
- Missing tests: second start-date `PUT`, `sampleBunches <= 0`, bunch weight order, cross-farm id reuse, the 30-day list boundary, uniqueness and composite foreign keys in the schema.

### Running the tests

**The full test suite was not run after merging `main`** (skipped by the user); the merged code only compiles. Run it first.

A PostgreSQL 16 with PostGIS scratch database is needed. Point `scripts/scratch-db.sh` at your own container (`BUMI_PG_NAME`, `BUMI_PG_PORT`; it deletes the container of that name first), then set `BUMI_IT_DB_URL`, `BUMI_IT_DB_USER`, `BUMI_IT_DB_PASSWORD` and `BUMI_IT_SEEDED=1` and run `mvn test` in `backend/`.

## Global Constraints

- **Start only after `feat/unify-ops` is merged to `main`.** Tasks 8 and 10 need its `GET /attachments/{id}/content`, `AttachmentService.refs` and `api.attachmentContent`. Work on branch `feat/harvest-reconciliation`.
- Migration is `041_harvest_reconciliation.sql`. 036 to 051 are taken by main and other branches.
- Advisory only. App text says "gap" or "not collected", never "theft", except the reason a supervisor picks.
- A blank number stays missing or is refused. It never becomes `0`.
- Records are never updated or deleted.
- Thresholds, exact config keys: `harvest.trip` `{"gap_pct_limit":3,"critical_pct":10,"ticket_hours":24,"independence_days":2}`; `harvest.block` `{"uncollected_days":2}`. Notes start with `PLACEHOLDER:`.
- Alert codes: `HARVEST_WEIGHT_GAP`, `HARVEST_TICKET_MISSING`, `HARVEST_NOT_INDEPENDENT`, `HARVEST_NOT_COLLECTED`, `HARVEST_OVERLOADED`. Dedup key `{subjectId}:{code}`.
- Review reasons: `miscount`, `spill`, `rotten`, `theft_suspected`, `other`.
- API base `/api/v1/farms/{farmId}`, module `crop_plantation`, scope `crop`.
- UI text only in `en.ts`, `id.ts`, `app_en.arb`, `app_id.arb`, with the same keys in both languages.
- "Today" and all dates are farm-local (`farms.timezone`).
- DB tests: `bash scripts/scratch-db.sh && source scripts/scratch-db.env`, then `cd backend && mvn test -Dtest=<Class>`.

## Review Focus

1. Ticket syncs before a bunch weight exists: show "no bunch weight", no gap, and compare by itself once the weight is entered. (Task 6)
2. Harvest report syncs after the load that carried it: the false "loaded more than harvested" alert clears by itself. (Task 6)
3. A load is corrected after its ticket was entered: ticket, photo and alerts stay with the trip. (Task 5)
4. The phone sends the same load or ticket twice after a lost reply: one record, no error. (Task 5)
5. Gross and tare typed the wrong way round: refused with a clear message, before it is queued on the phone. (Tasks 5, 11)

## File Structure

| File | Responsibility |
|---|---|
| `supabase/migrations/041_harvest_reconciliation.sql` | tables, current-record views, config, constraints, RLS |
| `backend/.../harvest/HarvestDtos.java` | request and response records |
| `backend/.../harvest/HarvestSetupService.java` | mills, bunch weights, start date |
| `backend/.../harvest/HarvestRecordService.java` | loads, tickets, harvest corrections |
| `backend/.../harvest/HarvestJobs.java` | which jobs a change enqueues |
| `backend/.../harvest/HarvestRunner.java` | `ModuleRunner`: loads inputs, builds modules |
| `backend/.../harvest/HarvestReviewService.java` | resolve with reason, write-off, "already reviewed" |
| `backend/.../harvest/HarvestQueryService.java` | the reconciliation page's data |
| `backend/.../harvest/HarvestController.java` | endpoints and role checks |
| `backend/.../engine/modules/harvest/TripModule.java`, `BlockModule.java` | pure calculations |
| `frontend/src/components/HarvestPanel.tsx`, `frontend/src/lib/harvest.ts` | web page, its pure helpers |
| `mobile/lib/features/harvest/{harvest_forms,truck_load_screen,mill_ticket_screen}.dart` | phone forms |

`backend/...` is `backend/src/main/java/com/bumi/agropastura`; `test/...` is `backend/src/test/java/com/bumi/agropastura`.

---

### Task 1: Migration and database access rules

**Files:**
- Create: `supabase/migrations/041_harvest_reconciliation.sql`
- Test: `test/harvest/HarvestSchemaTest.java` (set-up as `CoreOpsApiTest`; act as a user as in `FertilizerApiTest:297-301`)

**Interfaces — Produces:**
- Tables, all with `farm_id`, `recorded_by`, `created_at`:
  - `mills(id, name)`, unique index on `(farm_id, lower(name))`
  - `truck_loads(id, root_id, plate, driver_name, loaded_at, corrects_id unique, voided default false)`
  - `truck_load_lines(load_id, zone_id, bunches int > 0)`, primary key `(load_id, zone_id)`
  - `mill_tickets(id, root_id, load_root_id, mill_id, ticket_no, gross_kg, tare_kg, net_kg generated always as (gross_kg - tare_kg) stored check > 0, deduction_kg null >= 0, weighed_at, corrects_id unique, voided)`
  - `bunch_weights(id, zone_id, avg_kg > 0, sample_bunches > 0, effective_from)`, unique `(zone_id, effective_from, created_at)`
  - `harvest_write_offs(id, zone_id, bunches numeric(14,3) > 0, reason, note, alert_id unique)`
  - `harvest_settings(id, start_date)`; the row with the latest `created_at` applies
- `harvest_reports` gains `corrects_id uuid unique references harvest_reports(id)` and `voided boolean not null default false`.
- Views, `with (security_invoker = true)`: `current_truck_loads`, `current_mill_tickets`, `current_harvest_reports`. Each keeps rows that are not voided and that no row corrects.
- `root_id` is the first record of a correction chain (its own id for an original). **The trip's subject id everywhere is the load's `root_id`.**

- [x] **Step 1: Write failing tests**
  - `recordsAreAppendOnly`: update and delete on each new table except `mills` raise an error.
  - `currentViews_hideCorrectedAndVoided`: original → correction gives one current row, the correction; a voided correction gives none.
  - `netMustBePositive`: gross 5000, tare 5000 is refused.
  - `operatorCannotReadHarvestResults`: with one `harvest.trip` and one `water_balance` run, result, input ref, job and alert with a transition, role `authenticated` as OPERATOR sees only the water rows in `calculation_runs`, `calculation_results`, `run_input_refs`, `calc_jobs`, `anomaly_alerts`, `alert_transitions`; SUPERVISOR sees both.
  - `operatorCannotReadTicketTables`: OPERATOR counts 0 in `mill_tickets`, `bunch_weights`, `harvest_write_offs`, `harvest_settings` and in `attachments` of a `mill_ticket`; sees `truck_loads`, `truck_load_lines`, `mills`.
- [x] **Step 2:** `bash scripts/scratch-db.sh && cd backend && mvn test -Dtest=HarvestSchemaTest`. Expected: FAIL, relation does not exist.
- [x] **Step 3: Write the migration**
  - `forbid_mutation` triggers as in `019`. Composite foreign keys `(zone_id, farm_id)` to `zones`.
  - Add `truck_load` to the subject type checks on `calculation_runs`, `calculation_results` (`ck_results_subject_type`) and `calc_jobs` (`ck_calc_jobs_subject_type`). Start from the list in force on `main` at that time; other branches may have extended it.
  - Add `mill_ticket` to the `attachments.subject_type` check.
  - Insert the two `calc_config_versions` rows (version 1, module_version 1, effective `1970-01-01`), as `033` does.
  - Recreate `runs_sel`, `results_sel`, `calc_jobs_sel`, `alerts_sel`, `refs_sel`, `transitions_sel`, `attachments_sel`. Only the role changes, by row:

```sql
auth_has_farm_role(farm_id, case when module like 'harvest.%' then 'supervisor' else 'field_operator' end)
-- module_key on results and jobs; code like 'HARVEST\_%' on alerts; subject_type = 'mill_ticket' on attachments;
-- refs and transitions use the joined run or alert
```

  - RLS select on the new tables: supervisor for `mill_tickets`, `bunch_weights`, `harvest_write_offs`, `harvest_settings`; field_operator for `mills`, `truck_loads`, `truck_load_lines`. Grant select to `authenticated`. No write policies.
- [x] **Step 4:** Rerun Step 2. Expected: PASS. Also `-Dtest=H1FoundationSchemaTest,SeedSmokeTest,GisSchemaTest`: PASS.
- [x] **Step 5:** `git commit -m "feat(harvest): reconciliation tables and supervisor-only access"`

---

### Task 2: Trip calculation

**Files:**
- Create: `backend/.../engine/modules/harvest/TripModule.java`
- Test: `test/engine/HarvestTripGoldenTest.java`

**Interfaces — Produces** (extends `TelemetryModule`, pattern of `SalinityModule`):

```java
public static final String KEY = "harvest.trip";
public record Line(UUID zoneId, String zoneCode, int bunches, Double avgKg) {}
/** ticket null = none; config is the calc_config_versions map */
public record Input(UUID loadId, boolean voided, List<Line> lines, Double netKg, double hoursSinceLoading,
                    boolean sameRecorder, Map<String, Object> config) {}
public static Set<String> signature(String code, Input in)   // what a supervisor reviewed; see Task 7
```

Outputs: `comparison` (`compared|no_ticket|no_bunch_weight|voided`), `bunches`, and only when compared `expectedKg`, `netKg`, `gapKg`, `gapPct`. Alert details carry the same figures plus `signature` (sorted list).

- [x] **Step 1: Write failing tests**, using the config from Global Constraints:

| Test | Input | Expect |
|---|---|---|
| `gapBeyondLimit_warns` | 410 × 15 kg, net 5720 | expected 6150, gapKg -430, gapPct -6.992, `HARVEST_WEIGHT_GAP` WARNING |
| `smallGap_isQuiet` | 380 × 15, net 5650 | gapPct -0.877, no alert, gap code evaluated |
| `limitIsExclusive` | expected 1000: net 970 / 969 | none / WARNING |
| `criticalIsExclusive` | expected 1000: net 900 / 899 | WARNING / CRITICAL |
| `heavierThanExpected_alsoWarns` | expected 1000, net 1050 | WARNING |
| `sumsBlocksWithOwnWeight` | 100 × 10 + 50 × 20, net 2000 | expected 2000, gapPct 0 |
| `missingWeight_givesNoNumber` | one line avgKg null, net set | `no_bunch_weight`, no `expectedKg`/`gapPct` key, gap code **not** evaluated, ticket code evaluated |
| `noTicket_after24h` | net null, 24.0 h / 24.1 h | none / `HARVEST_TICKET_MISSING` WARNING; gap code evaluated and clear |
| `sameRecorder_isInfo` | sameRecorder true | `HARVEST_NOT_INDEPENDENT` INFO |
| `voided_clearsEverything` | voided true | no alerts, all three codes evaluated |

- [x] **Step 2:** `mvn test -Dtest=HarvestTripGoldenTest`. Expected: FAIL to compile.
- [x] **Step 3: Implement** with steps `input_completeness`, `expected_weight`, `weight_gap`, `ticket`, `independence`. The result is always `accepted`: "no ticket" and "no bunch weight" are valid states, and an incomplete run could never close an alert. Signatures: gap `{"expected|net"}` rounded to 0.1 kg; ticket `{"no_ticket"}`; independence `{"same_recorder"}`.
- [x] **Step 4:** Rerun. Expected: PASS.
- [x] **Step 5:** `git commit -m "feat(harvest): trip weight gap calculation"`

---

### Task 3: Block calculation

**Files:**
- Create: `backend/.../engine/modules/harvest/BlockModule.java`
- Test: `test/engine/HarvestBlockGoldenTest.java`

**Interfaces — Produces:**

```java
public static final String KEY = "harvest.block";
/** Totals per farm-local date. notComparedDays: dates with a harvest report in another unit. */
public record Input(LocalDate asOf, SortedMap<LocalDate, Double> harvested, SortedMap<LocalDate, Double> loaded,
                    SortedMap<LocalDate, Double> writtenOff, Set<LocalDate> notComparedDays,
                    Map<String, Object> config) {}
public static Set<String> signature(String code, Input in)
```

Outputs: `harvested`, `loaded`, `writtenOff`, `waiting`, `overdueBunches`, `oldestWaitingDate` (null if none), `surplus` (map date → bunches), `notComparedDays`.

- [x] **Step 1: Write failing tests** (as of 10 Jan, `uncollected_days` 2):

| Test | Input | Expect |
|---|---|---|
| `oldestFruitGoesFirst` | harvest 7 Jan 100, 9 Jan 50; load 9 Jan 120 | waiting 30, oldest 9 Jan, no alert |
| `twoDaysOldIsNotOverdue` | harvest 8 Jan 10 / 7 Jan 10, no load | none / `HARVEST_NOT_COLLECTED` WARNING, overdueBunches 10 |
| `surplusIsNotCarriedForward` | load 5 Jan 40, harvest 5 Jan 30, harvest 6 Jan 20 | surplus {5 Jan: 10}, waiting 20, `HARVEST_OVERLOADED` WARNING |
| `todaysSurplusWaits` | load 10 Jan 5, no harvest | no overloaded alert |
| `loadCannotTakeLaterFruit` | load 5 Jan 10, harvest 6 Jan 10 | surplus {5 Jan: 10}, waiting 10 |
| `otherUnits_skipOverload` | load 5 Jan 10, 5 Jan in notComparedDays | no overloaded alert, day listed |
| `writeOffRemovesOldest` | harvest 5 Jan 30, write-off 9 Jan 30 | waiting 0, no alert |
| `writeOffIsNeverSurplus` | harvest 5 Jan 10, write-off 9 Jan 30 | surplus empty, waiting 0 |

- [x] **Step 2:** `mvn test -Dtest=HarvestBlockGoldenTest`. Expected: FAIL to compile.
- [x] **Step 3: Implement.** Day by day in date order, over all dates up to `asOf`:

```text
waiting[d] += harvested[d]
rest = take(loaded[d]) from the oldest waiting days <= d
if rest > 0 and d < asOf and d not in notComparedDays: surplus[d] = rest
take(writtenOff[d]) from the oldest waiting days; ignore any rest
overdue = sum of waiting[d] where d < asOf - uncollected_days
```

  Both codes are always evaluated; result always `accepted`. Overloaded signature: one entry `"date=bunches"` per surplus day. Not-collected signature: empty set (the write-off removes the fruit instead).
- [x] **Step 4:** Rerun. Expected: PASS.
- [x] **Step 5:** `git commit -m "feat(harvest): uncollected and overloaded block calculation"`

---

### Task 4: Set-up API (mills, bunch weights, start date)

**Files:**
- Create: `backend/.../harvest/{HarvestDtos,HarvestSetupService,HarvestJobs,HarvestController}.java`
- Test: `test/harvest/HarvestSetupApiTest.java`

**Interfaces — Produces:**

```java
record MillRequest(@NotBlank @Size(max=100) String name)                       // -> IdDto
record MillDto(UUID id, String name)
record BunchWeightRequest(@NotNull UUID id, @NotNull UUID zoneId, @NotNull @DecimalMin(value="0", inclusive=false) BigDecimal avgKg,
                          @NotNull @Positive Integer sampleBunches, @NotNull LocalDate effectiveFrom)
record BunchWeightDto(UUID id, UUID zoneId, BigDecimal avgKg, int sampleBunches, LocalDate effectiveFrom)
record SettingsRequest(@NotNull LocalDate startDate)
record SettingsDto(LocalDate startDate)                                        // null when never set

class HarvestJobs {   // reason "late_data"; every method enqueues through JobQueue
  void trip(UUID farmId, UUID loadRootId);          // period = farm-local date of the ORIGINAL load
  void block(UUID farmId, UUID zoneId);             // period = farm-local today
  void tripsWithZone(UUID farmId, UUID zoneId, LocalDate from, LocalDate toOrNull);  // by current loaded_at date
  void everything(UUID farmId);                     // all trips and zones with records since the start date
}
```

The trip's period stays on the original load's date, so correcting `loaded_at` cannot leave an alert behind on another day.

- [x] **Step 1: Write failing tests**
  - `rolesAreEnforced`: OPERATOR may `GET /mills`; `POST /mills`, `GET|POST /bunch-weights`, `GET|PUT /harvest-settings` give 403; SUPERVISOR succeeds on all.
  - `millNameIsUnique_ignoringCase`: "Mill A" then "mill a" gives 409.
  - `firstWeightMayBeBackdated_laterOnesMayNot`: first with a past date 201; second with yesterday 400; second with today 201.
  - `weightQueuesTrips`: a current load of that zone on or after `effectiveFrom` gets a pending `harvest.trip` job; an earlier one does not.
  - `startDateChange_queuesEverything`; a start date in the future gives 400.
- [x] **Step 2:** `mvn test -Dtest=HarvestSetupApiTest`. Expected: FAIL (404).
- [x] **Step 3: Implement.** Role, scope and module check as `CoreOpsController.require`. Zones through `guard.requireZoneInFarm`. Take `LockMapper.lock(farmId + ":harvest")` before the "first weight" check.
- [x] **Step 4:** Rerun. Expected: PASS.
- [x] **Step 5:** `git commit -m "feat(harvest): mills, bunch weights and start date"`

---

### Task 5: Loads, tickets and corrections

**Files:**
- Create: `backend/.../harvest/HarvestRecordService.java`
- Modify: `HarvestController.java`, `HarvestDtos.java`, `dto/CoreOpsDtos.java` (`HarvestRequest`), `service/CropOpsService.java`, `controller/CoreOpsController.java`
- Test: `test/harvest/HarvestRecordApiTest.java`

**Interfaces — Consumes:** `HarvestJobs`. **Produces:**

```java
record LoadLine(@NotNull UUID zoneId, @NotNull @Positive Integer bunches)
record TruckLoadRequest(@NotNull UUID id, @NotBlank @Size(max=20) String plate, @NotBlank @Size(max=100) String driverName,
                        @NotEmpty List<@Valid LoadLine> lines, @NotNull OffsetDateTime loadedAt, UUID correctsId, Boolean voided)
record MillTicketRequest(@NotNull UUID id, @NotNull UUID loadId, @NotNull UUID millId, @NotBlank @Size(max=60) String ticketNo,
                         @NotNull @Positive BigDecimal grossKg, @NotNull @PositiveOrZero BigDecimal tareKg,
                         @PositiveOrZero BigDecimal deductionKg, @NotNull OffsetDateTime weighedAt, UUID correctsId, Boolean voided)
record TruckLoadDto(UUID id, UUID rootId, String plate, String driverName, OffsetDateTime loadedAt, List<LoadLine> lines, boolean hasTicket)
```

`POST /truck-loads`, `POST /mill-tickets` return `IdDto`. `GET /truck-loads?open=true` returns current loads without a ticket; without the flag, the last 30 days. `HarvestRequest` gains nullable `UUID correctsId, Boolean voided` at the end.
A correction, including a void, sends the full record.

- [x] **Step 1: Write failing tests**
  - `sameIdTwice_isOneRecord`: load and ticket posted twice by the same user give 201 twice, one row; same id by another user gives 409.
  - `ticketRules`: second ticket on a load 409; same mill and `" t-1 "` after `"T-1"` 409 (compare trimmed, case-insensitive); same number at another mill 201; after voiding the first ticket the number is free again.
  - `grossMustExceedTare`: gross 3000, tare 8000 gives 400, detail `gross weight must be more than empty weight`.
  - `duplicateBlockInLoad_isRefused`: 400.
  - `onlySupervisorCorrects`: OPERATOR with `correctsId` 403, SUPERVISOR 201, for loads, tickets and harvest reports. `voided` without `correctsId` gives 400.
  - `correctingTwice_conflicts`: a second correction of the same row gives 409; correcting the latest one works.
  - `ticketFollowsCorrectedLoad`: load, ticket, corrected load; `GET /truck-loads` shows the corrected load with `hasTicket` true and the original `rootId`.
  - `voidingALoad_withTicket`: allowed; the ticket is no longer current for duplicates and the load disappears from lists.
  - `operatorListHasNoWeights`: JSON of `GET /truck-loads` contains no `Kg` key.
  - `otherFarm_isForbidden`: zone, load, mill or corrected record of another farm gives 403.
  - `writesQueueJobs`: load → its trip and each zone's block, including zones removed by the correction; ticket → trip; harvest report → block, plus trips with that zone loaded within `independence_days` after it.
- [x] **Step 2:** `mvn test -Dtest=HarvestRecordApiTest`. Expected: FAIL.
- [x] **Step 3: Implement.** One transaction per write, under `LockMapper.lock(farmId + ":harvest")`. Times through `WorkOrderService.deviceTime` (make it public). `ticket.loadId` may be any id in the load's chain; store its `root_id`. A ticket counts for uniqueness only while its load is current. Conflicts throw `ConflictException` with the reason.
- [x] **Step 4:** Rerun, plus `-Dtest=CoreOpsApiTest`. Expected: PASS.
- [x] **Step 5:** `git commit -m "feat(harvest): truck loads, mill tickets and corrections"`

---

### Task 6: Run the calculations

**Files:**
- Create: `backend/.../harvest/HarvestRunner.java`
- Modify: `platform/ModuleRegistry.java` (descriptors `harvest.trip@1` on `truck_load`, `harvest.block@1` on `zone`, no dependencies), `platform/jobs/FieldModuleScheduler.java`
- Test: `test/service/HarvestRunTest.java` (extends `FieldModulesTestBase`)

**Interfaces — Consumes:** Tasks 2, 3, 5. **Produces:** `HarvestRunner implements ModuleRunner`.

- [x] **Step 1: Write failing tests**
  - `gapIsStoredAndAlerted`: weight 15, load 410, ticket net 5720, drain → latest result gapPct -6.992, 5 or more trace steps, one live farm-level `HARVEST_WEIGHT_GAP`.
  - `weightEnteredLate_comparesByItself`: ticket first → `no_bunch_weight`, no alert; then first weight, drain → compared.
  - `lateHarvestReport_clearsOverload`: load yesterday with no harvest → live overloaded alert; post the harvest for yesterday, drain → resolved.
  - `ticketArrives_closesMissingTicket`, also when the zone has no bunch weight.
  - `voidedLoad_closesItsAlerts`.
  - `correctedLoadDate_keepsOneAlert`: move `loaded_at` one day; still exactly one live gap alert.
  - `twoTripsAndBlocks_doNotCloseEachOther`, and a harvest run leaves a live water alert of the same zone untouched.
  - `beforeStartDate_isIgnored`, and no start date set means no run (outcome `skipped`).
  - `independence`: same user records harvest and load of a zone 1 day apart → INFO; 3 days apart → none.
  - `scheduler_enqueuesOncePerDay`: zones with records since the start date (today) and current loads without a ticket (their date); a second tick adds 0.
- [x] **Step 2:** `mvn test -Dtest=HarvestRunTest`. Expected: FAIL, no executor for `harvest.trip`.
- [x] **Step 3: Implement**
  - Read only the `current_*` views; a load root with no current row is `voided`.
  - `hoursSinceLoading` uses the injected `Clock`, not `day.evalAt()`, which stops at the end of the load's day.
  - Bunch weight: latest `effective_from <=` the current load date, newest `created_at` first.
  - Trip alert scope: `zoneId` null, `raise` true, `closedDayOnly` false, `perDay` false. Block: the zone, otherwise the same.
  - `day.ref(...)` for the load, ticket and each bunch weight.
  - The scheduler uses the existing `once(...)` helper.
- [x] **Step 4:** Rerun, plus `-Dtest=SalinityRunTest,HydraulicsLineRunTest,HydraulicsCapacityRunTest`. Expected: PASS.
- [x] **Step 5:** `git commit -m "feat(harvest): run reconciliation through the calculation engine"`

---

### Task 7: Review and write-off

**Files:**
- Create: `backend/.../harvest/HarvestReviewService.java`
- Modify: `controller/ApiController.java` (`act`), `HarvestRunner.java` (`AlertScope.blocked`)
- Test: `test/service/HarvestReviewTest.java`

**Interfaces — Produces:**

```java
AnomalyAlertDto resolve(AnomalyAlert alert, UUID user, String reason);
/** Codes already reviewed with the same facts, and with no live alert. */
Set<String> reviewedCodes(UUID subjectId, Map<String, Set<String>> signatureByCode);
```

- [ ] **Step 1: Write failing tests**
  - `reviewedGap_staysClosed`: resolve with `spill: fell on road`, rerun → no new alert.
  - `changedFacts_raiseAgain`: then correct the ticket to another net beyond the limit → new alert.
  - `newOverloadedDay_raisesAgain`: a reviewed surplus day plus a new one raises; the reviewed day alone does not.
  - `closingNotCollected_writesOff`: 10 overdue of 25 waiting → one write-off of 10 with the reason; rerun: waiting 15, no alert.
  - `liveAlertIsNeverBlocked`: facts go reviewed A → B (alert live) → back to A: the live alert is updated, not left with B's numbers.
  - `reasonIsRequired`: blank gives 400; free text `fell off` is stored as `other: fell off` (the phone sends free text); other modules' alerts resolve as before.
- [ ] **Step 2:** `mvn test -Dtest=HarvestReviewTest`. Expected: FAIL.
- [ ] **Step 3: Implement.** `act` sends `RESOLVED` on a `HARVEST_` code here. A code counts as reviewed when the current signature is non-empty and a subset of `details.signature` of an alert with the same dedup key whose resolving transition has `actor_type = 'user'`. For `HARVEST_NOT_COLLECTED`, insert the write-off from `details.overdueBunches` (what the supervisor saw) in the same transaction, then `HarvestJobs.block`.
- [ ] **Step 4:** Rerun, plus `-Dtest=HarvestRunTest,ApiFlowTest`. Expected: PASS.
- [ ] **Step 5:** `git commit -m "feat(harvest): reviewed gaps stay closed; uncollected fruit is written off"`

---

### Task 8: Hide harvest gaps from field operators; ticket photos

**Files:**
- Modify: `service/AlertService.java` (`list` gains `boolean includeHarvest`), `controller/ApiController.java`, `service/QueryService.java:48`, `gis/mapper/SpatialQueryDao.java` (zone `alert_count`, timeline `'alert'` rows), `dto/FieldOpsDtos.java` and `service/AttachmentService.java` (subject `mill_ticket` → table `mill_tickets`), `controller/FieldOpsController.java` (content)
- Test: `test/harvest/HarvestVisibilityTest.java`

- [ ] **Step 1: Write failing tests**, with a live harvest zone alert, a farm alert and a water alert:
  - `alertList_dependsOnRole`: OPERATOR gets the water alert only, also with `includeResolved` and `updatedSince`; SUPERVISOR gets all.
  - `transitionsOfHarvestAlert_areForbiddenToOperator`: 403; the water alert's still 200.
  - `countsLeaveHarvestOut`: zone summary count, digital twin alert count and timeline ignore harvest alerts for every role.
  - `ticketPhoto`: OPERATOR can upload one for a ticket of the farm; `GET .../content` gives OPERATOR 403 and SUPERVISOR 200; a work order photo still opens for OPERATOR.
- [ ] **Step 2:** `mvn test -Dtest=HarvestVisibilityTest`. Expected: FAIL.
- [ ] **Step 3: Implement.** Then list every reader with `git grep -nE "anomaly_alerts|calculation_results|AnomalyAlertMapper" backend/src/main/java` and confirm each one filters by module or excludes `HARVEST_`. Put the checked list in the commit body.
- [ ] **Step 4:** Rerun, plus `-Dtest=ApiFlowTest,FieldOpsApiTest,H1MobileApiTest` and the `gis` package. Expected: PASS.
- [ ] **Step 5:** `git commit -m "feat(harvest): keep gaps away from field operators; ticket photos"`

---

### Task 9: Reconciliation data for the web page

**Files:**
- Create: `backend/.../harvest/HarvestQueryService.java`
- Modify: `HarvestController.java`, `HarvestDtos.java`
- Test: `test/harvest/HarvestReconciliationApiTest.java`

**Interfaces — Produces:** `GET /harvest-reconciliation?from&to` (supervisor+, at most 92 days, else 400):

```java
record ReconciliationDto(LocalDate startDate, List<TripDto> trips, List<BlockDto> blocks, List<HarvestReportDto> reports)
record TicketDto(UUID id, UUID millId, String millName, String ticketNo, BigDecimal grossKg, BigDecimal tareKg, BigDecimal netKg,
                 BigDecimal deductionKg, OffsetDateTime weighedAt, List<AttachmentRefDto> photos)
record TripDto(UUID rootId, TruckLoadDto load, TicketDto ticket, String comparison, Double expectedKg, Double gapPct,
               boolean beyondLimit, boolean calculating, List<AnomalyAlertDto> alerts)
record BlockDto(UUID zoneId, String zoneCode, double harvested, double loaded, double writtenOff, double waiting,
                LocalDate oldestWaitingDate, List<LocalDate> notComparedDays, boolean calculating, List<AnomalyAlertDto> alerts)
record HarvestReportDto(UUID id, UUID zoneId, BigDecimal quantity, String uom, String grade, String note, OffsetDateTime observedAt)
```

`GET /truck-loads/{rootId}/history` (supervisor+): `record TripHistoryDto(List<Change> loads, List<Change> tickets, List<Map<String,Object>> trace)`, `record Change(UUID id, OffsetDateTime at, String byName, boolean voided, Map<String,Object> values)`; `trace` is the latest result's `calculation_trace_json`.

- [ ] **Step 1: Write failing tests**
  - `showsTripWithGap`: figures of Task 6's first test, the alert included, `calculating` false.
  - `pendingJob_saysCalculating`: right after a ticket, before the worker runs, `calculating` is true.
  - `missingNumbersAreNull`: no bunch weight gives `expectedKg` and `gapPct` null, not 0.
  - `photoOfCorrectedTicket_staysVisible`: photo attached to the original ticket shows on the corrected one.
  - `history_listsEveryVersion`, oldest first, with voids.
  - `operator_isForbidden` on both endpoints; 93 days gives 400.
- [ ] **Step 2:** `mvn test -Dtest=HarvestReconciliationApiTest`. Expected: FAIL (404).
- [ ] **Step 3: Implement.** Trips are chosen by current `loaded_at` date. Blocks are always as of now. `byName` from `user_profiles`, null when unknown. Fixed number of queries, not one per trip.
- [ ] **Step 4:** Rerun. Expected: PASS.
- [ ] **Step 5:** `git commit -m "feat(harvest): reconciliation API"`

---

### Task 10: Web page "Harvest check"

**Files:**
- Create: `frontend/src/components/HarvestPanel.tsx`, `frontend/src/lib/harvest.ts`
- Modify: `types/api.ts`, `api/client.ts`, `App.tsx`, `components/shell/AppShell.tsx`, `components/TraceViewer.tsx` (export its step list as `TraceSteps({ trace, locale })`), `components/ActionQueue.tsx` (reason picker for harvest codes), `lib/format.ts` (labels of the five codes), `i18n/en.ts`, `i18n/id.ts`
- Test: `frontend/src/components/HarvestPanel.test.tsx`

**Interfaces — Consumes:** Task 9 and Tasks 4, 5 endpoints. **Produces** in `lib/harvest.ts`:

```ts
export const REASONS = ['miscount', 'spill', 'rotten', 'theft_suspected', 'other'] as const
export const reasonText = (reason: Reason, note: string) => string        // "spill: fell on road", "spill"
export const formatGap = (pct: number | null, locale: Locale) => string   // "-7.0%" / "-7,0%"; null -> "–"
export type TripStatus = 'calculating' | 'no_ticket' | 'no_bunch_weight' | 'check' | 'reviewed' | 'ok'
export const tripStatus = (t: Trip) => TripStatus  // calculating first; check = live gap alert; reviewed = beyondLimit, none live
export const viewsFor = (role: Role | undefined) => View[]                // Harvest only for supervisor+
```

- [ ] **Step 1: Write failing tests** (vitest, `renderToString`, `vi.mock('../api/client')` as in `InventoryPanel.test.tsx`)
  - Each `tripStatus` value; `formatGap(-6.992, 'en')` is `-7.0%`, `'id'` is `-7,0%`, `null` is `–`; `reasonText` with and without a note.
  - `viewsFor('field_operator')` has no `Harvest`; `viewsFor('supervisor')` has it.
  - `TripTable` shows truck, bunches, expected, net, gap and status, and no `0` for a trip without a ticket.
  - `BlockTable` lists "not compared" days.
  - A correction form starts with the current values and sends a new `id` and `correctsId`.
- [ ] **Step 2:** `cd frontend && npm test -- HarvestPanel`. Expected: FAIL.
- [ ] **Step 3: Implement**
  - Add view `Harvest` to `VIEWS` and `SINGLE_FARM`; AppShell shows `viewsFor(role)`; opening `#/harvest` as an operator shows the dashboard.
  - `SegmentedTabs`: Trips, Blocks, Field counts, Setup. Date range defaults to the last 14 days.
  - A trip row opens `SlideOverDrawer`: `TraceSteps`, ticket photo (`api.attachmentContent`), history, alert buttons, Correct, Cancel record. Cancel asks for confirmation.
  - Closing an alert needs a reason from `REASONS`; for not-collected the dialog states how many bunches will be written off.
  - No start date yet: a notice on top that links to Setup.
  - While any row is `calculating`, reload every 15 seconds.
  - Forms use `ApiForm` with `lines` for blocks.
- [ ] **Step 4:** `npm test && npm run build`. Expected: PASS, including `i18n.test.ts` key parity.
- [ ] **Step 5:** Run backend and web, sign in as supervisor: enter mill, weight, start date, load and ticket; check the gap, close it with a reason, correct the ticket. Then sign in as operator: no menu entry. Check both languages and dark mode.
- [ ] **Step 6:** `git commit -m "feat(web): harvest check page"`

---

### Task 11: Phone forms

**Files:**
- Create: `mobile/lib/features/harvest/{harvest_forms,truck_load_screen,mill_ticket_screen}.dart`
- Modify: `core/network/api_client.dart` (`truckLoads`, `mills`), `core/sync/sync_engine.dart` (`truck_load`, `mill_ticket` → `appendOnly`), `features/work/field_work_controller.dart`, `features/work/sync_sheet.dart` (record names), `features/field_ops/field_ops_launcher_screen.dart`, the router, `l10n/app_en.arb`, `l10n/app_id.arb`
- Test: `mobile/test/harvest_test.dart`

**Interfaces — Produces:**

```dart
/// Null while something required is blank or invalid. lines: zoneId -> typed text.
Map<String, Object?>? buildTruckLoad({required String id, required String plate, required String driver, required Map<String, String> lines, required DateTime loadedAt});
Map<String, Object?>? buildMillTicket({required String id, required String? loadId, required String? millId, required String ticketNo, required String gross, required String tare, required String deduction, required DateTime weighedAt});
/// Cached open loads plus loads still in the queue, minus loads with a queued ticket.
List<OpenLoad> openLoads(List<Map<String, Object?>> cached, List<SyncRecord> queued);
Future<void> submitTruckLoad(Map<String, Object?> body);                       // FieldWorkController
Future<void> submitMillTicket(Map<String, Object?> body, CapturedPhoto? photo);
```

- [ ] **Step 1: Write failing tests**
  - `buildTruckLoad`: blank, `0`, `1.5` or no lines gives null; 410 is sent as int.
  - `buildMillTicket`: gross 3000 / tare 8000 gives null; blank deduction leaves the key out; blank tare gives null.
  - `openLoads` contains a load that is only queued, and not one whose ticket is queued.
  - Sync: load and ticket share group `load:<loadId>`; a refused load holds its ticket; a ticket is sent after its load.
  - Widget: swapped weights show the message and Save stays off; both screens in EN and ID.
- [ ] **Step 2:** `cd mobile && flutter test test/harvest_test.dart`. Expected: FAIL.
- [ ] **Step 3: Implement.** `truck_load` is queued with `holdOnRefusal: true`. Cache docs `open_load` and `mill` with the other crop data in `_syncOnce`. Photo through `queuePhoto('mill_ticket', id, photo)`. Launcher tiles show for scope `crop` with `crop_plantation` on. No gap is shown anywhere on the phone. An empty mill list says a supervisor must add one on the web.
- [ ] **Step 4:** `flutter gen-l10n && flutter analyze && flutter test`. Expected: PASS, including `l10n_parity_test.dart`.
- [ ] **Step 5:** `git commit -m "feat(mobile): truck load and weighbridge ticket forms"`

---

### Task 12: Full check and project document

**Files:**
- Modify: `about_project.md`

- [ ] **Step 1:** Fresh scratch database, then full `mvn test` (including `ContractTest`), `npm test && npm run build`, `flutter test`. Expected: 0 failures. Record the counts.
- [ ] **Step 2:** In `about_project.md`: new section 2.x with data, formulas, alert codes, access rules, screens, tests and known limits (copy the spec's list); add `052` to the migration table and the web and phone guides; remove "Harvest reconciliation" from section 4.
- [ ] **Step 3:** Add to the todo list: harvest thresholds per organization (needs `ConfigResolver`), trips split over two tickets, reminder when a bunch weight sample is old, field review of the placeholder thresholds.
- [ ] **Step 4:** `git commit -m "docs: harvest reconciliation"`
