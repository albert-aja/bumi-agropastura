# Cycle Post-Mortem Scorecard Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** When a pond cohort, crop batch or livestock flock closes, the app saves a permanent comparison of plan and result, so the next cycle can be planned better.

**Architecture:** Closing publishes `CYCLE_CLOSED` to the existing outbox in the same transaction. A handler gathers facts per cycle type, pure math builds the metrics, and one append-only `cycle_scorecards` row is stored. A later correction adds a new revision with a reason; it never changes an old one.

**Tech Stack:** Spring Boot + JdbcTemplate, PostgreSQL migrations, React + TypeScript.

**Spec:** this file (sections "What the code shows" and "Decisions"). Item: `about_project.md` §4.3.

## What the code shows

| Area | State on `main` |
|---|---|
| Pond close | Works. `AquacultureService.record` sets `harvested` and `end_date` on a `full_harvest`. |
| Crop close | Missing. `batches.status` allows `closed`, but no code sets it. `end_date` is exclusive. |
| Flock close | Missing. `animal_groups` has no status or end date. Sales trips store heads, not weight. |
| Plan values | Only `aqua_profile_versions.target_fcr` and `species_profile_versions.culling_days`. No planned yield, survival, crop duration or unit cost. |
| Unit cost | `CostingBatchService.analyze(farmId, subjectType, subjectId, from, to, null, null)` accepts any date range. |
| **Defect 1** | `CostingBatchService.queryOutputKg` reads `quantity_kg` and event type `harvest` for ponds. Neither exists in `aqua_cohort_events`, so pond costing fails with an SQL error. Tests mock the database and miss it. |
| **Defect 2** | The same method returns nothing for crop batches (never a unit cost) and adds litres, eggs and kilograms together for herds. |
| **Defect 3** | `queryEquipmentCost` charges the whole farm's equipment cost to every herd and pond. |
| **Defect 4** | `CohortPerformanceService` subtracts harvested fish from survivors, so a fully harvested pond shows about 0% survival. |
| **Defect 5** | `FinanceMarginCalculator` links zone costs only to an `active` batch. Once batches can close, their old costs would move into overhead. `ProductionLotService.activeBatchInfo` has the same limit for late harvest reports. |

The defects come from reading the code; none was reproduced on a database. Task 1 does that first.

**Status:** Tasks 1 to 8 are merged into local `main`, not pushed. The browser check (Task 8, Step 6) is not done. Past pond cycles have no screen because the Profiles page has no aquaculture tab.

- `equipment_logs` has no zone, herd or pond link (batch costing failed on the missing column), so equipment cost is 0 for every cycle. Decision 14 applies to crops too: add `equipment_not_included` to crop scorecards.
- Output is unknown (not a partial sum) when any harvest of a batch or pond has no weight.
- Migration numbers up to `138` are taken; Task 2 takes the next free one.

## Decisions

| # | Decision | Reason |
|---|---|---|
| 1 | Cover ponds, crop batches and flocks. Ponds ship first. | Chosen by the owner. |
| 2 | Targets are optional and typed per cycle: end date, yield kg, survival %, FCR, cost per kg. Profile FCR (ponds) and culling age (poultry with `placed_on`) are prefilled. An empty target shows "No target set". | Chosen by the owner. No figure is invented. |
| 3 | Targets are locked when the cycle closes. Until then each change adds a row; the newest one counts. | A target typed after the result is worthless. |
| 4 | Scorecards are append-only. Revision 1 is automatic. A supervisor can add a revision with a written reason, for example after late sales or a corrected harvest. All revisions stay visible. | "Immutable", while field data often arrives late. |
| 5 | Cycles closed before this feature get no automatic scorecard. The same supervisor action creates revision 1 for them. | No silent backfill. |
| 6 | Closing a crop or flock needs supervisor and the module's scope. It cannot be undone in this version. | Same level as other reviews. |
| 7 | A flock closes only with 0 head left and no open trip; otherwise `409`. | Every animal must be explained, and jobs then have nothing to calculate. |
| 8 | A closed flock refuses new events dated after `closed_on`. Earlier-dated events from a phone that synced late are accepted if they do not change the head count; otherwise `409`. | Keeps late feed records without reviving a flock. |
| 9 | Duration = last day − first day + 1. | One rule for all three types. |
| 10 | Pond survival = harvested count ÷ stocked count. Flock survival = 1 − deaths ÷ (initial + incoming heads). Sales, culls and transfers out are not deaths. Crops have no survival or FCR row. | Standard meaning after harvest. |
| 11 | Flock yield is the total live weight typed in the close form. If empty: sold heads × last average weight, marked "estimated". Crop yield is the sum of non-voided `trace_lots.weight_kg`. | Trips have no weight. |
| 12 | A missing input gives an empty value plus a reason code, never zero. | Existing platform rule. |
| 13 | Unit cost needs manager and the `ag_business` module, as in finance. Others see the scorecard without the cost row. | Existing finance rule. |
| 14 | Pond and flock costs carry the notes `labour_not_included` and `equipment_not_included`. | Those records have no pond or herd link. |
| 15 | Alerts: at most 5 codes, sorted by severity, then occurrences, then code. Costing alerts are left out. | They reveal finance data. |
| 16 | No total score, grade or worker name. Each row shows the difference and "better", "worse" or "on target". | Advice, not judgement of people. |
| 17 | Profiles are never changed automatically. The profile page lists past cycles; a person makes a new version. | Profile versions are immutable and expert-owned. |

**Not included:** garden cycles (`hort_cycles`), black soldier fly batches, oil palm blocks (no cycle end), phone screens, reopening a cycle.

## Global Constraints

- All user text in `frontend/src/i18n/en.ts` and `id.ts` with equal keys.
- New tables: row level security on, `authenticated` may only select, append-only trigger `forbid_mutation()`, then `call public.apply_api_policies();`.
- The migration takes the next free number at merge time (`135` or later). `feat/care-cues`, `worktree-procurement` and the loss sign-off plan also need numbers and touch livestock, aquaculture and `099_full_demo_dev_seed.sql`; merge them first or rebase.
- Database tests run only with `BUMI_IT_DB_URL` set. A skipped test is not a pass; report it as not run.
- Run only tests affected by a task.
- Dates use the farm's time zone (`farms.timezone`).
- Java paths below are relative to `backend/src/main/java/com/bumi/agropastura/`, tests to `backend/src/test/java/com/bumi/agropastura/`.

## Review Focus

1. A crop closes and a phone then syncs a harvest from before the close: the lot still belongs to the closed batch, and the supervisor can add a revision. (Task 5)
2. A crop closes and a new one starts in the same zone: each batch keeps its own costs, and dates cannot overlap. (Task 5)
3. The scorecard fails while a full harvest is being saved: the harvest is stored anyway and the scorecard is retried. (Task 3)
4. The outbox delivers `CYCLE_CLOSED` twice, or two supervisors revise at once: no duplicate revision. (Task 3)
5. A cycle has no targets, no weights and no prices: the card still opens and says what is missing. (Tasks 3, 4)

---

## Slice A: ponds

### Task 1: Correct the figures the scorecard depends on

**Files:**
- Modify: `finance/CostingBatchService.java`, `aquaculture/CohortPerformanceService.java`
- Test: create `finance/CostingBatchDbTest.java`; extend `aquaculture/AquaculturePerformanceTest.java`

**Interfaces — produces:**
- `CostingBatchService.analyze(UUID farmId, String subjectType, UUID subjectId, LocalDate from, LocalDate to, Double quotedPricePerKg, Double targetMarginPct, Double outputKgOverride)`. The 7-argument method stays and passes `null`.
- `CohortPerformanceDto.survivalPct` for a `harvested` cohort = harvested count × 100 ÷ stocked count, scale 2.

- [ ] **Step 1:** Write failing database tests, annotated like `AquaculturePerformanceTest`:
  - `pondCostUsesHarvestWeight`: 1,000,000 IDR stock issues, cutting 40 kg + full 60 kg → `outputKg` 100, `unitCostPerKg` 10,000. A superseded harvest does not count.
  - `cropCostUsesLotWeight`: lots of 300 kg and 200 kg plus one voided → `outputKg` 500.
  - `herdOutputCountsOnlyKg`: 50 kg, 20 l and 30 pieces → `outputKg` 50.
  - `farmEquipmentIsNotChargedToAPondOrHerd`: one equipment log of 500,000 IDR → `equipmentCost` 0 for both.
  - `equalOverheadCountsSubjectsOfThePeriod`: a batch closed inside the range still counts in the divisor; one closed before it does not.
  - `overrideReplacesOutput`: override 250 → `outputKg` 250.
  - In `AquaculturePerformanceTest`, `harvestedPondSurvival`: 1,000 stocked, 100 dead, 850 harvested → `85.00`; a harvest without a count → `null` and `count_incomplete`.
- [ ] **Step 2:** `cd backend; mvn -q "-Dtest=CostingBatchDbTest,AquaculturePerformanceTest" test` → new tests fail; `pondCostUsesHarvestWeight` with a "column does not exist" error.
- [ ] **Step 3:** Fix `queryOutputKg`, `queryEquipmentCost` (0 when there is no zone) and `countActiveSubjects(farmId, from, to)`; fix survival. The active-pond formula does not change.
- [ ] **Step 4:** Run again together with `CostingBatchServiceTest` and `CostingBatchTriggerTest` → pass.
- [ ] **Step 5:** Commit `fix(finance): correct output, equipment and overhead in cycle costing`.

### Task 2: Tables and targets

**Files:**
- Create: `supabase/migrations/135_cycle_scorecards.sql`; `cycles/{CycleDtos,CycleTargetService,CycleController}.java`
- Test: `cycles/CycleTargetApiTest.java`

**Interfaces — produces:**
- `cycle_targets(id, farm_id, subject_type, subject_id, target_end_on, target_yield_kg, target_survival_pct, target_fcr, target_unit_cost_idr, set_by, created_at)`; amounts > 0, survival 0–100.
- `cycle_scorecards(id, farm_id, subject_type, subject_id, subject_label, profile_kind, profile_id, profile_version_id, revision, reason, started_on, ended_on, metrics jsonb, alerts jsonb, notes text[], cost jsonb, created_by, created_at)`; unique `(subject_type, subject_id, revision)`; `reason` required when `revision > 1`; `created_by` null means automatic.
- `subject_type in ('aqua_cohort','batch','herd')`. Direct select: targets and scorecards need manager, because both can hold cost.
- `animal_groups.closed_on date`, `animal_groups.sold_weight_kg numeric check (sold_weight_kg > 0)`.
- `enum CycleType { AQUA_COHORT, BATCH, HERD }` with `dbValue()` and `scope()` (`aquaculture`, `crop`, `livestock`).
- `record CycleTargets(LocalDate endOn, BigDecimal yieldKg, BigDecimal survivalPct, BigDecimal fcr, BigDecimal unitCostIdr)`.
- `CycleTargetService.current(UUID farmId, CycleType type, UUID subjectId): CycleTargetsDto` (values, prefilled suggestions, `locked`) and `save(UUID farmId, CycleType type, UUID subjectId, CycleTargets t, UUID user)`.
- `GET/PUT /api/v1/farms/{farmId}/cycles/{type}/{subjectId}/targets`; read field operator, write supervisor.

- [ ] **Step 1:** Write failing tests: `newestTargetWins`; `pondSuggestsProfileFcr`; `broilerSuggestsPlacedOnPlusCullingDays` (placed 1 June, 35 days → end 5 July, 35 days long); `closedCycleRefusesTargets` (`409`); `endBeforeStartIsRefused` (`400`); `survivalOnACropIsRefused` (`400`); `fieldOperatorCannotSave` (`403`); `supervisorDoesNotSeeOrSetCost` (field absent on read, `403` on write); `otherFarmIsRefused` (`403`).
- [ ] **Step 2:** `mvn -q "-Dtest=CycleTargetApiTest" test` → fails to compile.
- [ ] **Step 3:** Write the migration, service and controller. When a supervisor saves, carry over the existing cost target unchanged.
- [ ] **Step 4:** Run again → pass.
- [ ] **Step 5:** Commit `feat(cycles): targets per cycle`.

### Task 3: Build and store the scorecard

**Files:**
- Create: `cycles/{ScorecardMath,CycleFacts,CycleFactsSource,AquaCycleFacts,CycleAlertQuery,CycleScorecardService,CycleClosedHandler}.java`
- Modify: `events/DomainEventPublisher.java`, `aquaculture/AquacultureService.java`, `cycles/CycleController.java`
- Test: `cycles/ScorecardMathTest.java`, `cycles/CycleScorecardApiTest.java`

**Interfaces:**
- Consumes: Task 1 `analyze(...)`, `CohortPerformanceService.performance(farmId, cohortId)`; Task 2 types.
- Produces:
  - `DomainEventPublisher.CYCLE_CLOSED = "CYCLE_CLOSED"`, aggregate = the cycle, payload `{"type": dbValue}`.
  - `record CycleFacts(String label, String profileKind, UUID profileId, UUID profileVersionId, LocalDate startedOn, LocalDate endedOn, BigDecimal yieldKg, BigDecimal survivalPct, BigDecimal fcr, Set<String> missing, Set<String> notes)`.
  - `interface CycleFactsSource { CycleType type(); CycleFacts load(UUID farmId, UUID subjectId); }`; `load` throws `ConflictException` when the cycle is still open.
  - `record Metric(String key, BigDecimal planned, BigDecimal actual, BigDecimal diff, String verdict, List<String> missing)`; keys `duration_days`, `yield_kg`, `survival_pct`, `fcr`, `unit_cost_idr`; verdict `better|worse|on_target|null`.
  - `ScorecardMath.metrics(CycleType type, CycleFacts facts, CycleTargets targets, BigDecimal unitCost, List<String> costMissing): List<Metric>`.
  - `CycleAlertQuery.top(UUID farmId, CycleType type, UUID subjectId, LocalDate from, LocalDate to): List<TopAlert>`; `record TopAlert(String code, String severity, int occurrences, LocalDate firstSeen, LocalDate lastSeen)`.
  - `CycleScorecardService.createFirst(UUID farmId, CycleType type, UUID subjectId)` (does nothing if revision 1 exists) and `revise(UUID farmId, CycleType type, UUID subjectId, String reason, UUID user): ScorecardDto`.
  - `GET .../cycles/{type}/{subjectId}/scorecards` (newest first), `POST` the same path with `{reason}` and `Idempotency-Key` (supervisor).

- [ ] **Step 1:** Write failing `ScorecardMathTest`:
  - Lower is better for `fcr` and `unit_cost_idr`; higher is better for `yield_kg` and `survival_pct`: FCR 1.2 planned, 1.35 actual → diff `0.15`, `worse`; yield 1,000 → 1,100 → `100`, `better`.
  - `duration_days` has a diff but verdict `null`, because longer is not always worse. 1 March to 30 April → 61.
  - No target → `planned`, `diff` and `verdict` null, `actual` kept. No actual → reasons kept, nothing is 0.
  - A crop returns only `duration_days`, `yield_kg`, `unit_cost_idr`.
- [ ] **Step 2:** `mvn -q "-Dtest=ScorecardMathTest" test` → fails to compile.
- [ ] **Step 3:** Implement `ScorecardMath`; run → passes.
- [ ] **Step 4:** Write failing `CycleScorecardApiTest`: `fullHarvestCreatesRevisionOne` (after running the outbox dispatcher); `deliveredTwiceStoresOnce`; `failingScorecardKeepsTheHarvest` (facts source throws → harvest stored, event still pending); `correctionDoesNotChangeRevisionOne`; `reviseNeedsReason` (`400`); `reviseTwiceGivesTwoAndThree`; `parallelReviseHasNoDuplicate`; `openPondIsRefused` (`409`); `oldHarvestedPondGetsRevisionOneByHand`; `emptyPondListsWhatIsMissing`; `alertsOfOtherPondsAndPeriodsAreLeftOut`; `costingAlertsAreLeftOut`; `costHiddenBelowManagerAndWhenBusinessIsOff`; `rowCannotBeUpdated`.
- [ ] **Step 5:** Implement the rest:
  - Publish `CYCLE_CLOSED` next to the update that sets `harvested`.
  - Lock the cycle row before reading the highest revision.
  - Copy target values into `metrics`. Store the unit cost metric and cost breakdown only in `cost`; the API merges it for callers with finance access.
  - Call `analyze` from first to last day with the facts' yield as override.
  - Alerts: same farm, `first_seen_date <= to and last_seen_date >= from`. Pond: `dedup_key` contains the water unit id or cohort id. Crop: `zone_id`, or `dedup_key` contains the batch id. Flock: `dedup_key` contains the group id, or `details->>'groupId'` equals it.
- [ ] **Step 6:** `mvn -q "-Dtest=ScorecardMathTest,CycleScorecardApiTest,Aquaculture*Test" test` → pass.
- [ ] **Step 7:** Commit `feat(cycles): save a scorecard when a pond is harvested`.

### Task 4: Web for ponds

**Files:**
- Create: `frontend/src/components/cycles/{CycleTargetsForm,CycleScorecard}.tsx` with `.test.tsx` files
- Modify: `components/aquaculture/CohortPerformance.tsx`, `api/client.ts`, `types/api.ts`, `i18n/{en,id}.ts`

**Interfaces — produces:** `<CycleTargetsForm farmId type subjectId canEdit canSeeCost />`, `<CycleScorecard farmId type subjectId canRevise />`; `type CycleType = 'aqua_cohort' | 'batch' | 'herd'`.

What a manager sees:

```
Cycle result: POND-A1 · Catfish            Revision 1 · automatic
1 Mar to 30 Apr 2027
                    Plan       Result     Difference
Duration            60 days    61 days    +1 day
Harvest             1,000 kg   1,100 kg   +100 kg    Better
Survival            90%        85%        −5 pts     Worse
Feed per kg (FCR)   1.20       1.35       +0.15      Worse
Cost per kg         No target  Rp 18,400
                    Labour and equipment are not included.
Most frequent alerts
Critical · Low oxygen · 4 times
[Update with newer data]
```

- [ ] **Step 1:** Write failing tests: the table above renders in English and Indonesian; "No target set" for an empty target; a missing result shows its reason, not 0; no cost row when the API omits it; "Update with newer data" needs a reason and is hidden without `canRevise`; the revision picker shows older revisions; prefilled values are marked "from profile" and saved only when submitted; the form is read-only when locked; no scorecard yet shows "The result is being prepared", and for an old closed cycle a "Create result" button.
- [ ] **Step 2:** `cd frontend; npx vitest run src/components/cycles` → fails.
- [ ] **Step 3:** Implement. "Better" and "Worse" are written as text, not shown by colour alone. Every reason code and note has an EN and ID string.
- [ ] **Step 4:** Run again with `AquaculturePanel.test.tsx`, then `npx tsc --noEmit` → pass.
- [ ] **Step 5:** Commit `feat(cycles): show targets and results for ponds`.

## Slice B: crops

### Task 5: Close a crop batch

**Files:**
- Create: `cycles/{CycleCloseService,CropCycleFacts}.java`
- Modify: `cycles/CycleController.java`, `finance/FinanceMarginCalculator.java`, `lots/ProductionLotService.java`, `setup/FarmSetupService.java`
- Test: `cycles/CropCloseApiTest.java`

**Interfaces — produces:**
- `CycleCloseService.closeCrop(UUID farmId, UUID batchId, LocalDate lastDay, UUID user)`: sets `status = 'closed'`, `end_date = lastDay + 1`, publishes `CYCLE_CLOSED`.
- `POST /api/v1/farms/{farmId}/crop-batches/{batchId}/close` with `{lastDay}` and `Idempotency-Key`.

- [ ] **Step 1:** Write failing tests:
  - `closeSetsExclusiveEndAndMakesScorecard`; `futureOrBeforeStartIsRefused` (`400`); `secondCloseIsConflict`; `fieldOperatorCannotClose` (`403`).
  - `lastDayBeforeAnExistingHarvestIsRefused` (`409`): otherwise that harvest falls outside its own cycle.
  - `lateHarvestBelongsToClosedBatch`: report dated before the last day, synced after closing → `source_batch_id` is the closed batch.
  - `zoneCostsStayWithClosedBatch`: margin summary of the period is the same before and after closing.
  - `nextBatchKeepsItsOwnCosts`: two batches in one zone, one issue in each period → each gets its own.
  - `newBatchCannotStartInsideClosedOne`: `SetupException("CROP_START_OVERLAP", ...)`.
  - `lotWithoutWeightMakesYieldUnknown`: a lot counted in bunches → yield null with `no_harvest_weight`.
  - `zoneWithoutCropStillRunsDailyJobs`: water balance for the zone after closing gives the same result as for a zone that never had a crop.
- [ ] **Step 2:** `mvn -q "-Dtest=CropCloseApiTest" test` → fails.
- [ ] **Step 3:** Implement. In `FinanceMarginCalculator` replace `zoneToActiveBatch` with a lookup by zone **and date** across `active` and `closed` batches (costs, transfers and income). In `activeBatchInfo` accept `closed`; its date condition is already correct. List every other `status = 'active'` query on `batches` in the commit message with "keep" or "changed" and why.
- [ ] **Step 4:** Run again with `Finance*Test`, `ProductionLot*Test`, `FarmSetup*Test` → pass.
- [ ] **Step 5:** Commit `feat(cycles): close a crop batch and save its result`.

## Slice C: flocks

### Task 6: Close a flock

**Files:**
- Create: `cycles/HerdCycleFacts.java`
- Modify: `cycles/{CycleCloseService,CycleController}.java`, `service/HerdEventService.java`, `livestock/HerdLedger.java`, `livestock/FeedingService.java`, `dto/CoreOpsDtos.java`
- Test: `cycles/HerdCloseApiTest.java`

**Interfaces — produces:**
- `CycleCloseService.closeHerd(UUID farmId, UUID groupId, LocalDate closedOn, LocalDate placedOn, BigDecimal soldWeightKg, UUID user)`; `placedOn` is required only when the flock has none.
- `HerdEventService.requireOpen(UUID groupId, LocalDate day, int headDelta)`: applies decision 8.
- `POST /api/v1/farms/{farmId}/animal-groups/{groupId}/close` with `{closedOn, placedOn, soldWeightKg}` and `Idempotency-Key`.
- `GroupDto` gains `closedOn`.

- [ ] **Step 1:** Write failing tests:
  - `headsLeftIsRefused` and `openTripIsRefused` (`409`, message names the remaining heads or the trip); `missingPlacedOnIsRefused` (`400`); `closedBeforeLastEventIsRefused` (`409`).
  - `survivalCountsOnlyDeaths`: 1,000 initial, 40 dead, 10 culled, 950 sold → `96.00`.
  - `typedWeightWins` (1,900 kg typed → yield 1,900) and `weightIsEstimatedFromLastWeighing` (950 sold × 2.0 kg → 1,900 with note `yield_estimated`); no weighing → null with `no_sale_weight`.
  - `fcrComesFromPerformance`: equals `LivestockService.performance(...).fcr()`; fewer than two weighing days → null with `no_weighing`.
  - `eventAfterCloseIsRefused`; `lateFeedBeforeCloseIsAccepted`; `lateDeathBeforeCloseIsRefused`, on every write path: herd event, web head event, transfer, feeding, vaccination, trip arrival.
  - `closedFlockHasNoRationRunOrVaccineReminder`.
- [ ] **Step 2:** `mvn -q "-Dtest=HerdCloseApiTest" test` → fails.
- [ ] **Step 3:** Implement. Grep for every `insert into livestock_events` and call `requireOpen` after the group lock. The profile version is the newest `herd_profile_assignments` row with `effective_from <= closed_on`.
- [ ] **Step 4:** Run again with `Livestock*Test`, `Trip*Test`, `Vaccination*Test`, `FaunaRation*Test` → pass.
- [ ] **Step 5:** Commit `feat(cycles): close a flock and save its result`.

### Task 7: Web for crops and flocks

**Files:**
- Create: `components/cycles/CloseCycleDialog.tsx` (+ test)
- Modify: `components/{ZoneAgronomyCard,HerdIntelligence,LivestockOperations,FieldDataPages}.tsx`, `api/client.ts`, `types/api.ts`, `i18n/{en,id}.ts`

**Interfaces:** consumes Task 4 components and the two close routes. Produces `<CloseCycleDialog farmId type subjectId label onClosed />`.

- [ ] **Step 1:** Write failing tests: the dialog says that closing cannot be undone and that targets will be locked; the flock form asks for sold weight and, only if missing, the placement date; a `409` text stays visible with the entered values; double click sends one idempotency key; the button is hidden for field operators; closed flocks leave the active list and appear under "Closed cycles"; a closed crop still shows its scorecard.
- [ ] **Step 2:** `npx vitest run src/components/cycles` → fails.
- [ ] **Step 3:** Implement.
- [ ] **Step 4:** Run again with the tests of the edited components, then `npx tsc --noEmit` → pass.
- [ ] **Step 5:** Commit `feat(cycles): close crops and flocks on the web`.

## Slice D: use the results

### Task 8: Compare cycles per profile, seed data and documentation

**Files:**
- Create: `components/cycles/ProfileCycleHistory.tsx` (+ test)
- Modify: `cycles/{CycleScorecardService,CycleController}.java`, `components/ProfilesPanel.tsx`, `supabase/migrations/099_full_demo_dev_seed.sql`, `i18n/{en,id}.ts`, `about_project.md`, `docs/superpowers/plans/README.md`
- Test: `cycles/ProfileHistoryApiTest.java`

**Interfaces — produces:** `GET /api/v1/farms/{farmId}/cycle-history?profileKind=crop|species|aqua&profileId=...` → latest revision of each cycle, newest first, at most 20: `{subjectId, subjectType, label, profileVersionId, startedOn, endedOn, metrics, notes}`.

- [ ] **Step 1:** Write failing tests: `onlyLatestRevisionOfEachCycle`; `cyclesOfOlderVersionsAreIncludedAndLabelled`; `scopeOfOtherModulesIsRefused`; `costHiddenBelowManager`; the web list shows an average only for rows with a value and names how many cycles it covers ("FCR 1.32, average of 3 cycles"); it offers no button that changes a profile by itself.
- [ ] **Step 2:** `mvn -q "-Dtest=ProfileHistoryApiTest" test` and `npx vitest run src/components/cycles` (run both at the same time) → fail.
- [ ] **Step 3:** Implement. Seed one closed pond, crop and flock, each with targets and a scorecard, one of them with two revisions.
- [ ] **Step 4:** Run both again plus `SeedSmokeTest` and `OpenApiTest` → pass.
- [ ] **Step 5:** Update `about_project.md`: new `§2.x` with formulas for duration, survival and unit cost; the migration table in `§1.7`; `§3` for labour and equipment not being linked to ponds and herds; delete the item from `§4.3`. Check anchors and `<details>` tags.
- [ ] **Step 6:** In the browser, close one cycle of each type in English and Indonesian as supervisor and as manager.
- [ ] **Step 7:** Commit `feat(cycles): compare past cycles on the profile page`.
