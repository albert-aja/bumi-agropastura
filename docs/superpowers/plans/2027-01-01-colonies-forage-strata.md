# Colonies, Forage and Strata Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Status:** draft for the owner's review. Nothing is built. The decisions in "Decisions to approve" are proposals.

**Goal:** Let a farm manage bee hives one by one, see how many days of grass each paddock has left, and record more than one crop or fish layer on the same land or water.

**Architecture:** Three separate pull requests in this order: A colonies, B forage, C strata. None needs another's code, so any one can be dropped or moved. Each extends an existing table (`lvs_animals`, `blocks` and `lvs_grazing`, `batches` and `aqua_cohorts`) instead of adding a parallel registry. New observations go into append-only tables.

**Tech Stack:** Spring Boot with `JdbcTemplate`, Supabase Postgres, React with Vite and vitest.

**Spec:** none was written separately. Sections 1 and 2 below are the spec. The general rules are in `CLAUDE.md` and `about_project.md` Part 1.

## 1. What each part means

| Part | For a farmer | What exists today | What is missing |
|---|---|---|---|
| A. Colonies | "Hive 3 gave 400 g of honey. Hive 5 split into two." | Herds of species `bee`, counted by colony; honey output events for the whole herd; individual animals with a tag (`lvs_animals`) | Splitting a hive, hive inspections, honey that names its hive, a list with honey per hive |
| B. Forage | "This paddock feeds 20 goats for 9 more days." | Paddock entry and exit, rest days, grass left at exit (`lvs_grazing.residual_forage_kg_dm_ha`), paddock area (`blocks.area_m2`) | Measuring grass at any time, the herd's daily need, days left |
| C. Strata | "Coconut on top, cocoa below, ginger on the ground." | Polyculture ponds with slots (`aqua_cohorts.sub_slot_key`); cost rules for shared space (`153`); an unused `batches.subarea_key` | A named layer, a way to plant a second crop, harvest per layer |

## 2. Decisions to approve

| # | Question | Proposal | Why |
|---|---|---|---|
| D1 | New hive table, or reuse registered animals? | Reuse `lvs_animals`: one row per hive, `tag` is the hive name, `sex` is `unknown` | Loss and movement events already work per animal, and honey can with a small change to the event rules. A second registry would let two head counts disagree. |
| D2 | How is a lost or merged hive recorded? | With today's head events: `death` for died or absconded, `cull` for merged into another hive, with the reason text | No new event types and the head count stays right. |
| D3 | Where does the herd's grass need come from? | Entered by the manager per herd: kilograms of dry matter per head per day | The app has no verified intake figure per species. A missing value shows `—`. |
| D4 | Does grass growth count in days left? | No. Days left uses only measured grass | A growth rate would be a guess. The result is on the safe side. |
| D5 | Which layers exist? | Crops: `canopy`, `middle`, `ground`. Ponds: `surface`, `midwater`, `bottom` | Short fixed lists are easy to translate and validate. |
| D6 | Do water, fertilizer and stage calculations cover lower crop layers? | No. They keep using the main crop only, and the screen says so | The formulas assume one crop per zone. Adding needs of two crops needs an agronomist. |
| D7 | Phone screens? | Not in these pull requests | The web comes first, as with lineage. Phone entry is a follow-up. |

## Global Constraints

- Append-only facts use `forbid_mutation()`. Never change `inv_ledger`, `calculation_runs` or any `*_profile_versions` row in place.
- A missing value stays `null` and shows `—`. Never `0` and never an invented default.
- Every endpoint calls `FarmAccessGuard.requireScope` and `ModuleConfigService.requireEnabled`. Every new write takes an `Idempotency-Key` through `IdempotencyService.executeAtomic`: the same key and body replays, the same key with another body returns 409.
- New tables: RLS on, `SELECT` only for `authenticated`, file ends with `call public.apply_api_policies();`. New columns on existing tables are nullable.
- Never branch on a species code to choose a rule. Read the trait: `tracking_mode = 'colony'`.
- Web text exists in both `frontend/src/i18n/en.ts` and `id.ts`. Colours come from semantic theme tokens.
- Every new table gets demo rows in `supabase/seed/099_full_demo_dev_seed.sql`.
- Migration numbers below (`161` to `163`) are provisional. Take the next free number across all branches just before merging.
- Each pull request updates `about_project.md`: a new `§2.x` section, the migration row, and the enum or table counts.
- Each pull request stops for merge approval. Do not apply its migration to the shared dev database before the merge.

## Review Focus

- A hive is split on a date before it was registered or after it was lost: refuse with 409. (Task A1)
- Two people split the same hive at the same moment: the herd count equals the number of hives made. (Task A1)
- A paddock has no area, or the herd has no daily need: days left is `null` with a named reason, not `0` and not an error. (Task B2)
- Two herds graze the same paddock: days left uses the need of both. If one need is unknown, the result is `null`. (Task B2)
- A harvest is recorded in a zone with two layers and no layer is chosen: it belongs to the main crop, as today, and never to both. (Task C2)

---

## Part A: Colonies (pull request 1, branch `feat/bee-colonies`)

**Files**

- Create: `supabase/migrations/161_bee_colonies.sql`
- Create: `backend/src/main/java/com/bumi/agropastura/colonies/{ColonyDtos,ColonyService,ColonyController}.java`
- Test: `backend/src/test/java/com/bumi/agropastura/colonies/ColonyApiTest.java`
- Create: `frontend/src/components/livestock/ColonyPanel.tsx` and `ColonyPanel.test.tsx`
- Modify: `frontend/src/components/LivestockPanel.tsx`, `frontend/src/api/client.ts`, `frontend/src/types/api.ts`, both i18n files, the demo seed, `about_project.md`

### Task A1: Split a hive

**Interfaces**

- Consumes: `lvs_animals`, `livestock_events`, `HerdEventService.HEAD_COUNT`.
- Produces: column `lvs_animals.parent_colony_id uuid null`, with a foreign key `(parent_colony_id, farm_id)` to `lvs_animals(id, farm_id)` and a check that it differs from `id`.
- Produces: `POST /api/v1/farms/{farmId}/colonies/{colonyId}/split`, body `SplitRequest(String newTag, LocalDate splitOn, String note)`, returns `ColonyDto(UUID id, UUID groupId, String tag, String status, UUID parentColonyId, LocalDate startedOn)`.

- [ ] **Step 1: Write the failing tests** in `ColonyApiTest`

| Test | Must be true |
|---|---|
| `splitAddsOneHiveAndOneHead` | 201; the child has `parentColonyId` = parent and `startedOn` = `splitOn`; the herd head count rises by exactly 1 |
| `splitReplaysSameKey` | the same key and body returns the same child id and the head count rises once; another body returns 409 |
| `splitRefusedForHeadTrackedHerd` | an animal in a cattle herd returns 409 `NOT_COLONY_TRACKED` |
| `splitRefusedForLostHive` | a parent whose status is not `active` returns 409 |
| `splitRefusedBeforeHiveStarted` | `splitOn` before the parent's `birth_date` returns 409 |
| `splitRefusedInFuture` | `splitOn` after today on the farm returns 400 |
| `parallelSplitsKeepCountRight` | two simultaneous splits with different tags give 2 hives and a head count that is 2 higher |
| `splitRefusedForOtherFarm` | a hive of another farm returns 403 |

- [ ] **Step 2: Run them.** `./mvnw test -Dtest=ColonyApiTest` must fail because the route is missing.
- [ ] **Step 3: Write the migration and `ColonyService.split(UUID farmId, UUID colonyId, SplitRequest request, UUID user)`.** In one transaction: lock the herd row, check the trait through the herd's profile version, insert the child, then insert one `birth` event with `head = 1` and `animal_id` = child.
- [ ] **Step 4: Run again.** All tests pass. Run `ContractTest`, `OpenApiTest` and `SchemaParityTest` too.
- [ ] **Step 5: Commit** `feat: split a bee colony into a new one`.

### Task A2: Inspect a hive and list honey per hive

**Interfaces**

- Consumes: `ColonyDto` and the split route from Task A1.
- Produces: append-only table `colony_inspections (id, farm_id, colony_id, inspected_on date, queen_seen boolean null, brood text null, stores text null, temperament text null, pest_note text null, note text null, corrects_id uuid null, recorded_by, created_at)`. `brood` and `stores` accept `none`, `low`, `normal`, `high`. `temperament` accepts `calm`, `nervous`, `aggressive`.
- Produces: `POST /farms/{farmId}/colonies/{colonyId}/inspections` with body `InspectionRequest(LocalDate inspectedOn, Boolean queenSeen, String brood, String stores, String temperament, String pestNote, String note, UUID correctsId)`.
- Produces: `GET /farms/{farmId}/colonies?from=&to=` returning `ColonyListDto(from, to, List<ColonyHerdDto> herds, List<ColonyRowDto> colonies)`. It covers every colony-tracked herd, so the web needs no species check.
- Changes: a honey or beeswax `output` event may name a hive in `animalId`. Before, naming an animal always meant it died or was sold.

- [ ] **Step 1: Write the failing tests**

| Test | Must be true |
|---|---|
| `honeyIsSummedPerHive` | outputs of 0.4 kg and 0.3 kg on hive 3 give `honeyKg` 0.7 |
| `hiveWithoutHarvestHasNullHoney` | `honeyKg` is `null`, not 0 |
| `honeyInAnotherUnitIsNotSummed` | an output in `L` leaves `honeyKg` `null`; litres are never turned into kilograms |
| `correctionReplacesInspectionInList` | `lastInspection` is the correcting row; the first row is still in the table |
| `emptyInspectionIsRefused` | a body with only the date returns 400 |
| `inspectionRowsCannotBeChanged` | an SQL `update` and `delete` both fail |

- [ ] **Step 2: Run them** and see them fail.
- [ ] **Step 3: Add the table, `ColonyService.inspect(...)` and `ColonyService.list(UUID farmId, UUID groupId, LocalDate from, LocalDate to)`.**
- [ ] **Step 4: Run again** until they pass.
- [ ] **Step 5: Commit** `feat: record hive inspections and honey per hive`.

### Task A3: Web panel, demo data and documentation

- [ ] **Step 1: Write failing tests** in `ColonyPanel.test.tsx` with `renderToStaticMarkup`: a hive without honey shows `—`; a child hive shows its parent's tag; the Indonesian render has no English text.
- [ ] **Step 2: Build `ColonyPanel({ farm, groupId, locale })`.** It lists the hives with honey, last inspection and parent, and has forms to split and inspect. `LivestockPanel` shows it only when the herd's `trackingMode` is `colony`.
- [ ] **Step 3: Add demo data:** one `BEE_TRIGONA` herd, three hives, one of them split from another, two inspections, one honey output.
- [ ] **Step 4: Check.** Web tests, `npx tsc -b` and a build pass. Load the seed on a fresh scratch database.
- [ ] **Step 5: Update `about_project.md` and commit** `feat(web): show bee colonies`.

---

## Part B: Forage (pull request 2, branch `feat/forage-budget`)

**Files**

- Create: `supabase/migrations/162_forage_measurements.sql`
- Create: `backend/src/main/java/com/bumi/agropastura/forage/{ForageDtos,ForageMath,ForageService,ForageController}.java`
- Test: `backend/src/test/java/com/bumi/agropastura/forage/{ForageMathTest,ForageApiTest}.java`
- Modify: `frontend/src/components/LivestockInsightsCard.tsx` and its test (the paddock rest table), `client.ts`, `api.ts`, both i18n files, the demo seed, `about_project.md`

### Task B1: Record grass and daily need

**Interfaces**

- Produces: append-only `forage_measurements (id, farm_id, block_id, measured_on date, forage_kg_dm_ha numeric >= 0, method text, corrects_id uuid null, note, recorded_by, created_at)`. `method` accepts `cut_and_weigh`, `plate_meter`, `visual`.
- Produces: append-only `herd_forage_needs (id, farm_id, group_id, effective_from date, kg_dm_head_day numeric > 0, source_note text not null, recorded_by, created_at)`. The latest row on or before the day applies; for the same date, the latest `created_at`.
- Produces: nullable `blocks.min_residual_kg_dm_ha numeric >= 0`, the grass that must stay in the paddock.
- Produces: `POST /farms/{farmId}/forage/measurements`, `POST /farms/{farmId}/forage/needs` and `PUT /farms/{farmId}/forage/paddocks/{blockId}/min-residual`. All three need the manager role except measurements, which a supervisor may record.

- [ ] **Step 1: Write failing tests** in `ForageApiTest`: `measurementOfZeroIsKept` (a real 0 stays 0), `futureMeasurementIsRefused` (400), `needWithoutSourceIsRefused` (400), `workerCannotSetNeed` (403), `sameKeyReplays` and `sameKeyOtherBodyConflicts` (409), `otherFarmsPaddockIsRefused` (403), `rowsCannotBeChanged`.
- [ ] **Step 2: Run them** with `./mvnw test -Dtest=ForageApiTest` and see them fail.
- [ ] **Step 3: Add the migration and the three writes in `ForageService`.**
- [ ] **Step 4: Run again** until they pass, with the contract and parity tests.
- [ ] **Step 5: Commit** `feat: record paddock forage and herd forage need`.

### Task B2: Days of grass left

**Interfaces**

- Consumes: the tables of Task B1, open `lvs_grazing` rows and `HEAD_COUNT`.
- Produces: `ForageMath.daysLeft(BigDecimal forageKgDmHa, BigDecimal minResidualKgDmHa, BigDecimal areaM2, List<HerdNeed> herds) -> Result(BigDecimal usableKgDm, BigDecimal dailyNeedKgDm, BigDecimal daysLeft, String missing)`, where `HerdNeed(int heads, BigDecimal kgDmHeadDay)`.
- Produces: `GET /farms/{farmId}/forage/budget?asOf=` returning `List<ForageBudgetDto(UUID blockId, String blockCode, LocalDate measuredOn, Integer measurementAgeDays, BigDecimal usableKgDm, BigDecimal dailyNeedKgDm, BigDecimal daysLeft, String missing)>`.

The formula, rounded down to one decimal:

```
usable    = max(0, forage - minResidual) * areaM2 / 10000
dailyNeed = sum(heads * kgDmHeadDay)
daysLeft  = usable / dailyNeed
```

`missing` names the first missing input in this order: `NO_MEASUREMENT`, `NO_MIN_RESIDUAL`, `NO_AREA`, `NO_HERD`, `NO_NEED`.

A measurement only counts if it was taken on or after the day the current herds entered. Otherwise the herd has already eaten part of it, and the result is `NO_MEASUREMENT`. Days already passed since the measurement are subtracted, but never below 0.

- [ ] **Step 1: Write failing tests** in `ForageMathTest`

| Test | Input | Result |
|---|---|---|
| `daysForOneHerd` | 1500 kg/ha, leave 600, 5000 m², 20 head at 1.2 kg | usable 450, need 24, days 18.7 |
| `twoHerdsShareThePaddock` | the same, plus 10 head at 2.1 kg | need 45, days 10.0 |
| `oneUnknownNeedMakesItUnknown` | the second herd has a `null` need | days `null`, `NO_NEED` |
| `grassBelowMinimumIsZeroDays` | 500 kg/ha, leave 600 | usable 0, days 0 |
| `noAreaIsUnknown` | area `null` | days `null`, `NO_AREA` |

In `ForageApiTest`: `measurementBeforeEntryDoesNotCount`, `daysPassedAreSubtracted` (18.7 measured 3 days ago gives 15.7) and `correctedMeasurementIsIgnored`.

- [ ] **Step 2: Run them** and see them fail.
- [ ] **Step 3: Implement `ForageMath` without database or clock access, then `ForageService.budget(UUID farmId, LocalDate asOf)`.**
- [ ] **Step 4: Run again** until they pass.
- [ ] **Step 5: Commit** `feat: estimate days of grazing left per paddock`.

### Task B3: Web, demo data and documentation

- [ ] **Step 1: Write failing tests:** the paddock table shows `18.7`; a missing input shows `—` and its reason in both languages; the screen says growth is not counted.
- [ ] **Step 2: Add the columns to `PaddockRestTable`** and forms for a measurement, the herd need and the minimum to leave.
- [ ] **Step 3: Add demo data:** two measurements, one herd need, one minimum. Mark the need as demo data in `source_note`.
- [ ] **Step 4: Check** web tests, typecheck, build and the seed on a scratch database.
- [ ] **Step 5: Update `about_project.md`,** including the formula in `§1.6`, and commit `feat(web): show grazing days left`.

---

## Part C: Strata (pull request 3, branch `feat/strata`)

This part carries the most risk, because many calculations assume one crop per zone. The main crop therefore keeps `subarea_key = ''`. A lower layer uses `subarea_key = 'layer:<stratum>'`. The existing constraint `batches_no_overlap` then already stops two crops in the same layer at the same time.

**Files**

- Create: `supabase/migrations/163_strata.sql`
- Create: `backend/src/main/java/com/bumi/agropastura/strata/{StrataDtos,StrataService,StrataController}.java`
- Test: `backend/src/test/java/com/bumi/agropastura/strata/{StrataApiTest,MainCropUnchangedTest}.java`
- Modify: the crop readers in Task C1, `ProductionLotService.java`, the harvest report request, `AquacultureService.java`
- Create: `frontend/src/components/ZoneLayers.tsx` and its test. Modify `AquaculturePanel.tsx`, `client.ts`, `api.ts`, both i18n files, the demo seed, `about_project.md`

### Task C1: Plant a second layer without changing the main crop

**Interfaces**

- Produces: nullable `batches.stratum` (`canopy`, `middle`, `ground`) and a check that a `layer:` key always matches its stratum. Existing rows stay `null`.
- Produces: `POST /farms/{farmId}/zones/{zoneId}/layers`, body `LayerRequest(String stratum, UUID cropProfileVersionId, LocalDate startDate, String stage)`, and `GET /farms/{farmId}/zones/{zoneId}/layers` returning `List<LayerDto(UUID batchId, String stratum, boolean mainCrop, String cropCode, LocalDate startDate, String status)>`.

These readers find crops by zone and do not look at `subarea_key` today. Each needs the stated behaviour:

| Reader | Required behaviour |
|---|---|
| `care/rules/CropHarvestAgeRule.java:51` | main crop only, until the harvest names a batch (Task C2) |
| `cropprotection/CropProtectionCatalogService.java:345` | checks every layer: a spray reaches all of them |
| `cycles/CycleCloseService.java:39` | lists every layer and shows its stratum |
| `finance/CostingBatchTrigger.java:146` | queues every layer; correct today, pin it with a test |
| `passport/PassportService.java:214` and `:653` | lists every layer and shows its stratum |
| `milestones/MilestoneEstimatorService.java:309` | main crop only |

Before starting, search again for every query on `batches`, including those that join on `farm_id` only. Add any other reader to this table with its behaviour.

- [ ] **Step 1: Write `MainCropUnchangedTest` first.** For one zone, save the results of the water, fertilizer, stage timeline and milestone calculations. Add a `ground` layer. Every result must be identical.
- [ ] **Step 2: Write failing tests** in `StrataApiTest`: `secondLayerIsAccepted`, `sameLayerTwiceConflicts` (409), `layerWithoutMainCropIsRefused` (409 `NO_MAIN_CROP`), `unknownStageIsRefused` (400), `protectionChecksEveryLayer`, `closingOneLayerKeepsTheOther`, and the access and idempotency cases used in Part A.
- [ ] **Step 3: Run them** and see them fail.
- [ ] **Step 4: Add the migration, `StrataService` and the reader changes.**
- [ ] **Step 5: Run again** with every test class that covers a changed reader.
- [ ] **Step 6: Commit** `feat: plant several crop layers in one zone`.

### Task C2: Harvest per layer

**Interfaces**

- Consumes: `LayerDto.batchId` from Task C1.
- Produces: nullable `harvest_reports.batch_id`, set only on insert. `null` means the main crop.

- [ ] **Step 1: Write failing tests:** `harvestNamesItsLayer` (the lot's `source_batch_id` is that layer), `harvestWithoutLayerGoesToMainCrop`, `harvestOfAnotherZonesLayerIsRefused` (409), `harvestOutsideTheLayersDatesIsRefused` (409), and `costPerKgUsesOnlyTheLayersOwnHarvest`.
- [ ] **Step 2: Run them** and see them fail.
- [ ] **Step 3: Pass the batch through the harvest report into `ProductionLotService`.** With a batch id, use that batch. Without one, keep `activeBatchInfo` as it is.
- [ ] **Step 4: Run again** until they pass, with the harvest and costing tests.
- [ ] **Step 5: Commit** `feat: record a harvest for one crop layer`.

### Task C3: Pond layers, web, demo data and documentation

**Interfaces**

- Produces: nullable `aqua_cohorts.water_layer` (`surface`, `midwater`, `bottom`), allowed only when `culture_mode` is `polyculture`. It is a label. `sub_slot_key` still decides what may share the pond.

- [ ] **Step 1: Write failing tests:** `waterLayerNeedsPolyculture` (400), `twoCohortsMayShareAWaterLayer` (201), and in the web a zone with two layers shows both with the note that water and fertilizer figures cover the main crop only.
- [ ] **Step 2: Add the column, the request field, `ZoneLayers.tsx` and the pond field.**
- [ ] **Step 3: Add demo data:** a cocoa `middle` layer below an existing main crop, and water layers on the demo polyculture pond, if the seed has one. If not, add one.
- [ ] **Step 4: Check** web tests, typecheck, build and the seed on a scratch database.
- [ ] **Step 5: Update `about_project.md`.** State under open gaps that water and fertilizer needs of lower layers are not calculated. Commit `feat: show crop and pond layers`.

---

## 3. Left out on purpose

- Phone screens for all three parts.
- Grass growth forecasts and satellite estimates of grass.
- Shade or root competition between layers.
- Automatic cost splitting between layers. The rules of migration `153` stay a separate, manual choice.
- Honey in litres converted to kilograms.

## 4. Needs a person

| Who | What | For |
|---|---|---|
| Owner | Approve or change D1 to D7 | every part |
| Vet or animal nutritionist | Daily dry matter need per herd | real use of Part B |
| Agronomist | Minimum grass to leave, per paddock | real use of Part B |
| Agronomist | How lower layers change water and fertilizer needs | a later step after Part C |
