# Aquaculture, Phases 2 to 4 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Status:** decisions A1 to A7 approved by the owner on 27 December 2026. Nothing built. One pull request per task; report after each and wait.

**Goal:** Make aquaculture usable every day (Phase 2), tie it to stock, lots and cost (Phase 3), then add sensors and calculated advice (Phase 4).

**Architecture:** Everything extends the `aquaculture` package from Phase 1. Alerts, stock, lots, finance, sensors and calculations reuse the platform services that exist; no second copy is made. Records stay append-only.

**Tech Stack:** Java 21 / Spring Boot, `JdbcTemplate`, PostgreSQL 16, React + TypeScript, Flutter + SQLite.

**Spec:** [about_project.md §2.91](../../../about_project.md#s-2-91) (what Phase 1 does) and its todo list in §4, "Aquaculture, after Phase 1". No separate design exists. The decisions below are approved and are the only written record.

## Phases at a glance

| Phase | Task | Size | Migration | Waits for |
|---|---|---|---|---|
| 2. Daily use | 1. Profile limits and module switch | `M` | `076` | nothing |
| | 2. Water-limit alerts | `M` | none | task 1 |
| | 3. Phone screens | `M` | none | nothing |
| 3. Stock, lots, cost | 4. Feed from stock | `M` | `077` | [feeding plan](2026-12-26-feeding-and-species-profiles.md) tasks 1 and 3 |
| | 5. Harvest lots and size grades | `M` | `078` | nothing |
| | 6. Feed conversion and cohort cost | `M` | none | tasks 4 and 5 |
| 4. Sensors and advice | 7. Water probes | `M` | `079` | task 2 |
| | 8. Biomass and feed advice | `L` | `080` | tasks 1, 4 and 6; expert figures |

Order: 1, 2, 3, 5, then 4, 6, 7, 8. Migration numbers are expected; take the next free number on `main` when merging (`072` to `075` belong to the feeding plan).

Task 4 replaces the line "stock-linked aquaculture feeding" in Phase 3 of the feeding plan. Build it once, here.

## Approved decisions

| # | Decision | Why |
|---|---|---|
| A1 | Global starter profiles stay read-only. An organization copies one, then adds versions to its copy. | One company's limits must not change another's. |
| A2 | A cohort keeps its pinned profile version. A supervisor moves it to another version on purpose, and the move is recorded. | New limits must not silently change a running cohort. |
| A3 | A water alert fires when a value is outside the band of **any** live cohort in the unit. | Polyculture shares one water. |
| A4 | Short feed stock never refuses the feeding. Same rule as D1 to D3 in the feeding plan. | Field truth comes first. |
| A5 | One harvest event makes one lot. Size grades are lines on that event. Deeper grading uses the existing post-production grading run on the lot. | Farms without the post-production module still get grades. |
| A6 | Feed conversion = feed kg / (harvested kg + standing kg − stocked kg). Any missing part gives no number and says what is missing. | A guessed figure looks like a real one. |
| A7 | No limit, survival rate or feeding rate is invented. The owner names the expert who supplies them. | Same rule as Phase 1. |

## Global Constraints

- Advisory only: no endpoint controls a pump, aerator, feeder or other equipment.
- `aqua_profile_versions`, `aqua_cohort_events`, `water_quality_readings`, `inv_ledger`, `calculation_runs` and `calculation_results` are never updated or deleted (only `is_current` on a reading may be cleared).
- A missing value stays null and marks the result incomplete. Never 0, `NaN` or `Infinity`.
- Bivalves and seaweed (`uses_feed = false`) never get feeding, feed conversion or feed advice.
- APIs live under `/api/v1/farms/{farmId}/aquaculture/...` and go through `AquacultureController.require` (module, scope `aquaculture`, role). New tables get read-only RLS like those in `071`.
- Writes that field workers send use `Idempotency-Key` through `IdempotencyService.executeAtomic`.
- Text goes in `frontend/src/i18n/{en,id}.ts` and `mobile/lib/l10n/app_{en,id}.arb`, English and Indonesian. Colors come from `theme/colors.ts` and `app_colors.dart`.
- A migration that widens a check constraint keeps every value already there.
- An event with a correction pointing at it (`superseded`) counts nowhere.
- Each task updates `about_project.md` (feature in detail, todo removed), and `docs/api/openapi.json` when routes change.
- Work in a separate worktree.

## Review Focus

1. A phone syncs a three-day-old bad reading after newer good ones: no alert is raised for the old one (Task 2).
2. A reading leaves oxygen empty while an oxygen alert is open: the alert stays open (Task 2).
3. A treatment is entered late, after the harvest it should have blocked: the harvest lot is quarantined (Task 5).
4. A feeding is corrected from 50 kg to 5 kg: stock is not drawn twice, and conversion uses 5 kg (Tasks 4 and 6).
5. A cohort is sampled once and then not for months: the standing weight is shown as old, not as today's (Task 6).

## Test commands

```bash
export BUMI_PG_NAME=bumi-pg-aqua BUMI_PG_PORT=55471   # own container; another session may use the default
bash scripts/scratch-db.sh && source scripts/scratch-db.env
cd backend && mvn test -Dtest='Aquaculture*Test,ContractTest,OpenApiTest'
cd frontend && npx tsc --noEmit && npm test && npm run build
cd mobile && flutter gen-l10n && flutter analyze && flutter test
```

Check that `BUMI_IT_DB_URL` points at your own port. Regenerate `openapi.json` with `BUMI_WRITE_API_DOCS=1`.

**Before Task 1:** the full server suite has never run with aquaculture in `main`. That run is Task 0 of the feeding plan. Do it first, or old failures cannot be told from new ones.

---

# Phase 2: Daily use

### Task 1: Profile limits and module switch

**Files:**
- Create: `supabase/migrations/076_aqua_profile_changes.sql`
- Create: `backend/src/main/java/com/bumi/agropastura/aquaculture/AquaProfileService.java`; test `backend/src/test/java/com/bumi/agropastura/aquaculture/AquacultureProfileTest.java`
- Modify: `aquaculture/AquacultureController.java`, `AquacultureDtos.java`, `AquacultureService.java` (`profiles` moves to the new service)
- Create: `frontend/src/components/aquaculture/ProfileLimits.tsx`, `frontend/src/components/ModuleSwitches.tsx`, one test file each
- Modify: `AquaculturePanel.tsx`, `App.tsx`, `api/client.ts`, `types/api.ts`, `i18n/en.ts`, `i18n/id.ts`

**Schema:** `aqua_cohort_profile_changes`, append-only: `id`, `farm_id`, `cohort_id` (composite key to `aqua_cohorts`), `from_version_id`, `to_version_id`, `reason` not blank, `changed_by`, `created_at`.

**Interfaces:**
- Produces:
  - `AquaProfileDto AquaProfileService.copy(UUID farmId, UUID profileId)`: organization copy with the same `code` and group, version 1 with the source's values. A second copy gives 409.
  - `AquaProfileDto AquaProfileService.addVersion(UUID farmId, UUID profileId, ProfileVersionRequest r)`; the request has every limit field of `AquaProfileDto` plus `effectiveFrom`
  - `AquaCohortDto AquaProfileService.moveCohort(UUID farmId, UUID cohortId, MoveProfileRequest r, UUID user)`; `record MoveProfileRequest(UUID profileVersionId, String reason)`
- Routes: `POST /aqua-profiles/{id}/copy` and `POST /aqua-profiles/{id}/versions` (farm owner role), `PATCH /cohorts/{id}/profile-version` (supervisor). The switch uses the existing `PUT /api/v1/organizations/{organizationId}/modules/{moduleKey}`.

**Rules:**
- Organization copies are shared by all its farms. A profile of another organization answers like one that does not exist (403).
- A minimum above its maximum is refused with 400. All limits may be empty.
- A cohort moves only to a version in the same `commodity_group`, visible to its organization, and only while `planned`, `active` or `quarantined`.
- The module screen is for the organization owner. It lists every key returned by the API, and asks for confirmation before switching one off. Data stays when a module is off.

- [ ] **Step 1: Write the failing tests**

```java
copyThenAddVersion_isSeenOnlyByOwnOrganization()
addVersionToGlobalProfile_isRefused()            // 403
secondCopyOfSameProfile_isConflict()             // 409
minAboveMax_isBadRequest()                       // phMin 9, phMax 7: 400
newVersion_leavesRunningCohortUnchanged()        // cohort still has the old version id
moveCohort_updatesVersionAndWritesOneChangeRow()
moveCohortToOtherCommodityGroup_isRefused()      // CATFISH to VANNAMEI: 400
supervisorCannotAddVersion()                     // 403
densityStatus_isOverAfterMoveToLowerLimit()      // stocked 120/m3, limit 100
```

```ts
'module switch asks before turning a module off'
'empty limit is sent as null, not 0'
```

- [ ] **Step 2:** Run them. Expected: fail.
- [ ] **Step 3:** Migration, service, routes.
- [ ] **Step 4:** Both screens, in both languages.
- [ ] **Step 5:** Run the server and web commands. Expected: pass.
- [ ] **Step 6:** In the browser: switch the module on, copy `CATFISH`, set limits, move a cohort.
- [ ] **Step 7:** Docs, commit `feat(aquaculture): profile limits and module switch`. Report and stop.

---

### Task 2: Water-limit alerts

> **Superseded / absorbed on 28 December 2026:** Build this once as **Slice 2 (`aqua.water_quality@1`)** in [2026-12-28-f4-f7-and-irrigation-planner.md](2026-12-28-f4-f7-and-irrigation-planner.md) so Emerson unionized ammonia (`mg/L TAN` → `mg/L NH3-N`), DO, temperature, pH, salinity, and biomass density run through one Calculation Engine + `AlertLifecycle` path (preserving all 11 test rules below, including 24h freshness and skipping `simulated` readings).

**Files:**
- Create: `aquaculture/WaterLimitAlerts.java`; test `aquaculture/AquacultureAlertTest.java`
- Modify: `aquaculture/AquacultureService.java` (`addReading`, `changeStatus`, `record`), `AquaProfileService.moveCohort`, `AquaculturePanel.tsx`, alert texts in web and phone language files

**Interfaces:**
- Consumes: `AlertService.raiseSystemAlert(UUID farmId, UUID zoneId, String dedupKey, String code, String severity, String message, Map<String,Object> details, LocalDate date)` with `zoneId` null.
- Produces: `void WaterLimitAlerts.check(UUID farmId, UUID waterUnitId)`, called in the same transaction as the write. Task 7 calls it too.

**Rules:**
- Code `AQUA_WATER_LIMIT`, severity `WARNING`. Dedup key `{farmId}:AQUA_WATER_LIMIT:{waterUnitId}:{metric}`; metric is `temp_c`, `do_mg_l`, `ph`, `salinity_psu` or `nh3_mg_l`.
- Details: `waterUnitId`, `unitCode`, `metric`, `value`, `min`, `max`, `readingAt`, `cohortCodes`.
- For each metric, judge the newest current reading that **has** that metric. Skip readings with source `simulated` and those older than 24 hours.
- Live cohorts are `active` or `quarantined`. With several, the band is the highest minimum and the lowest maximum. A limit nobody set is not checked. A value equal to a limit is fine.
- Resolve the alert when the judged value is back inside, or no live cohort is left. Follow the resolve pattern in `fertilizer/FertilizerExpiryAlerts.check`.
- With no reading in 24 hours an open alert stays open. Old data does not prove the water is good.

- [ ] **Step 1: Write the failing tests** (oxygen minimum 4 unless stated):

```java
lowOxygen_opensOneAlert()                    // 3.0: 1 open, details value 3.0, min 4
secondLowReading_keepsOneAlert()             // occurrence_count 2
goodReading_resolves()                       // 5.0
readingWithoutOxygen_keepsAlertOpen()        // only pH sent
valueEqualToLimit_isFine()                   // 4.0: none
noLimit_noAlert()                            // starter profile
lateOldBadReading_doesNotAlert()             // 3 days old, newer good one exists
correctedReading_isJudgedByNewRevision()     // 3.0 revised to 6.0: resolved
polyculture_usesStrictestBand()              // minimums 3 and 5, value 4: alert
closingLastCohort_resolves()
simulatedReading_doesNotAlert()
```

- [ ] **Step 2:** Run them. Expected: fail.
- [ ] **Step 3:** Write `WaterLimitAlerts` and call it from the listed writes.
- [ ] **Step 4:** Mark values outside the band in the water-quality table, with text as well as color.
- [ ] **Step 5:** Run the aquaculture tests and every test class with `Alert` in its name, then the web and phone commands. Expected: pass.
- [ ] **Step 6:** Docs, commit `feat(aquaculture): water-limit alerts`. Report and stop.

---

### Task 3: Phone screens

**Files:**
- Create: `mobile/lib/features/aquaculture/aqua_models.dart`, `aqua_screen.dart`, `aqua_forms.dart`; test `mobile/test/aquaculture_test.dart`
- Modify: `mobile/lib/features/field_ops/field_ops_launcher_screen.dart`, `mobile/lib/features/work/field_work_controller.dart`, `mobile/lib/core/network/api_client.dart`, `mobile/lib/l10n/app_en.arb`, `app_id.arb`

**Interfaces:** consumes the Phase 1 routes. The queue sends `Idempotency-Key` already. Record types `aqua_reading` (group = unit id) and `aqua_event` (group = cohort id).

**Rules:**
- The entry shows only when `enabledModules` holds `aquaculture` and the scope is `aquaculture` or `all`.
- Units and cohorts are kept in the existing `cached_docs` table for offline use. No new phone table.
- Water form: five optional numbers, using `tri_state_number_field.dart`. An empty field is left out of the body, never sent as 0. All empty asks "nothing measured?" before saving.
- Event form: `feeding` is hidden when `usesFeed` is false; `drying_yield` shows only for seaweed; harvest is disabled while `withdrawalActive`, with the end date shown.
- `treatment`, `mortality` and both harvests are queued with `holdOnRefusal: true`, so a refused record stays visible.
- Creating units and cohorts stays on the web.

- [ ] **Step 1: Write the failing tests**

```dart
'menu entry is hidden without the module or the scope'
'empty oxygen is not in the body'                  // body.containsKey('doMgL') == false
'typed zero is sent as 0'                          // body['nh3MgL'] == 0
'mussel cohort offers no feeding'
'harvest is disabled during withdrawal and shows the date'
'offline event is queued with the cohort as group'
'refused harvest stays in the list as held'
```

- [ ] **Step 2:** Run them. Expected: fail.
- [ ] **Step 3:** Build models, forms, screen and texts.
- [ ] **Step 4:** Run the phone commands. Expected: pass, including `l10n_parity_test` and `sync_engine_test`.
- [ ] **Step 5:** On a phone or emulator: record one reading and one feeding offline, reconnect, and see both on the web.
- [ ] **Step 6:** Docs, commit `feat(mobile): aquaculture readings and events`. Report and stop.

**Phase 2 is done when** a worker can log water and events on the phone without signal, and a supervisor sees an alert for bad water.

---

# Phase 3: Stock, lots and cost

### Task 4: Feed from stock

**Start only after** the feeding plan's tasks 1 (`issueAvailable`) and 3 (lot holds) are in `main`. If their signatures changed, follow the code.

**Files:**
- Create: `supabase/migrations/077_aqua_feeding_stock.sql`, `aquaculture/AquaFeedingService.java`; test `aquaculture/AquacultureFeedingTest.java`
- Modify: `AquacultureService.record`, `AquacultureDtos.java`, `AquacultureController.java`, `inventory/InventoryService.java`, `AquaculturePanel.tsx`, `mobile/lib/features/aquaculture/aqua_forms.dart`, language files

**Schema:**
- Add `aqua_cohort` to `ck_inv_ledger_reference_type`. Leave reservations as they are.
- `aqua_feeding_stock_entries` and `aqua_feeding_ledger_links`: the same columns and checks as `lvs_feeding_stock_entries` and `lvs_feeding_ledger_links`, with `event_id` pointing at `aqua_cohort_events`. View `current_aqua_feeding_stock` gives the newest entry per event.

**Interfaces:**
- Consumes: `PartialIssue InventoryService.issueAvailable(...)`. Replace its `UUID herdId` parameter with `String referenceType, UUID referenceId`; the livestock caller passes `"herd"`.
- Produces: `CohortEventRequest` gains optional `itemId`; `CohortEventDto` gains `stockStatus`, `requestedKg`, `issuedKg` (null when not a feeding). `GET /feedings/unsettled` and `POST /feedings/{eventId}/settle` (supervisor), with the feeding plan's `SettleRequest`.

**Rules:**
- Statuses and settle choices are those of the feeding plan: `posted`, `short`, `unlinked`, `inventory_off`, `settled`.
- `itemId` is allowed only on `feeding`, and the item must be of category `feed` with unit kg.
- Correcting a feeding draws or returns nothing by itself. The corrected event gets status `unlinked` with the old event's stock lines shown beside it; a supervisor settles it with `link_existing`, which here also accepts lines linked to the event it corrects. A wrong stock amount is fixed by a stock adjustment.
- Feedings from before this task have no entry and read as "not checked".

- [ ] **Step 1: Write the failing tests** (10 kg asked):

```java
fullStock_postsAndLinks()                    // "posted", issued 10
shortStock_savesFeeding()                    // 4 kg there: "short", issued 4, on hand 0
withoutItem_isUnlinked()
inventoryOff_savesFeeding()                  // "inventory_off"
sameKeyTwice_drawsOnce()
heldLot_isNotDrawn()
correction_drawsNothing()                    // 10 corrected to 5: on hand unchanged, "unlinked"
correctionCanLinkLinesOfOldEvent()           // "settled"
itemOnMortality_isBadRequest()               // 400
nonFeedItem_isBadRequest()                   // 400
musselFeeding_isStillRefused()               // 400, no ledger line
operatorCannotSettle()                       // 403
```

- [ ] **Step 2:** Run them. Expected: fail.
- [ ] **Step 3:** Migration, `issueAvailable` change, `AquaFeedingService`.
- [ ] **Step 4:** Web and phone: feed item list with "not in the list", shortfall text, unsettled list on the web.
- [ ] **Step 5:** Run the aquaculture tests plus `FeedingServiceTest`, `FeedingApiTest`, `InventoryApiTest` and `FinanceApiTest`, then web and phone. Expected: pass.
- [ ] **Step 6:** Docs in both plans, commit `feat(aquaculture): feedings draw stock`. Report and stop.

---

### Task 5: Harvest lots and size grades

**Files:**
- Create: `supabase/migrations/078_aqua_harvest_lots.sql`; test `aquaculture/AquacultureHarvestTest.java`
- Modify: `lots/ProductionLotService.java`, `lots/LotController.java` (scope for the new origin), `AquacultureService.record`, `AquacultureDtos.java`, `AquaculturePanel.tsx`, the lot screen's kind labels, language files

**Schema:**
- Add `aquaculture_output` to the `lot_kind` check on `trace_lots`.
- `aqua_harvest_grades`, append-only: `id`, `farm_id`, `event_id`, `size_class` (not blank, 40 characters), `weight_kg > 0`, `count_qty` null or `> 0`, unique (`event_id`, `size_class`).

**Interfaces:**
- Produces: `HarvestWriteDto ProductionLotService.onAquacultureOutput(UUID farmId, UUID eventId, UUID cohortId, BigDecimal weightKg, Long count, OffsetDateTime harvestedAt, UUID correctsEventId, UUID user)`; constant `ORIGIN_AQUACULTURE = "aquaculture_output"`; `CohortEventRequest.grades` as `List<HarvestGrade>`, `record HarvestGrade(String sizeClass, BigDecimal weightKg, Long countQty)`; `CohortEventDto` gains `lotId`, `lotCode`, `lotStatus`, `grades`.

**Rules:**
- `cutting_harvest` and `full_harvest` each make one lot, code prefix `AQU`, in the event's transaction. The product is the profile code. Quantity is in kg; a harvest counted only by head uses the head unit of `onLivestockOutput` and leaves the weight empty.
- When the cohort has an `origin_lot_id`, add a `harvest_origin` edge from it.
- Correcting a harvest makes a new lot and a `correction` edge, and handles the old lot exactly as a corrected crop harvest does. If the old lot was already dispatched or processed, refuse with 409.
- A treatment recorded late, whose withdrawal window covers a past harvest day, quarantines the active lots of that harvest with reason `RETRO_WITHDRAWAL_HOLD`.
- Grade weights may not exceed the harvest weight; the rest is shown as ungraded. Grades need a harvest weight.
- `drying_yield` makes no lot. Drying for sale uses a post-production processing run on the harvest lot, which keeps the mass balance.
- Old harvests get no lot in bulk. State this in `about_project.md`.

- [ ] **Step 1: Write the failing tests**

```java
partialHarvest_makesOneActiveLot()           // 120 kg, code starts "AQU"
sameKeyTwice_makesOneLot()
countOnlyHarvest_hasNoWeight()               // weight_kg null, not 0
lateTreatment_quarantinesPastLot()           // harvest day 10, treatment day 8 for 5 days
treatmentAfterHarvest_leavesLotActive()      // treatment day 11
correction_replacesLot()                     // 1 usable lot, 1 "correction" edge
correctionOfDispatchedLot_isConflict()       // 409
gradesAboveHarvest_areRefused()              // 100 kg, grades 60 + 50: 400
gradesBelowHarvest_showUngraded()            // 60 + 30: 10 ungraded
fryLot_isLinkedAsOrigin()
operatorWithLivestockScopeOnly_cannotSeeLot() // 403
```

- [ ] **Step 2:** Run them. Expected: fail.
- [ ] **Step 3:** Migration, lot method, late-treatment rule, web form with grade lines and a link to the lot.
- [ ] **Step 4:** Run the aquaculture tests and every class with `Lot`, `PostProduction` or `Commerce` in its name, then web. Expected: pass.
- [ ] **Step 5:** In the browser: harvest with two grades, open the lot, start a grading run from it.
- [ ] **Step 6:** Docs, commit `feat(aquaculture): harvest lots and size grades`. Report and stop.

---

### Task 6: Feed conversion and cohort cost

**Files:**
- Create: `aquaculture/CohortPerformanceService.java`, `frontend/src/components/aquaculture/CohortPerformance.tsx`; tests `aquaculture/AquaculturePerformanceTest.java` and `CohortPerformance.test.tsx`
- Modify: `AquacultureController.java`, `AquacultureDtos.java`, `finance/FinanceService.java` (`marginSummary`), finance labels, language files

**Interfaces:**
- Produces: `GET /cohorts/{id}/performance` (field operator) returning `record CohortPerformanceDto(UUID cohortId, BigDecimal stockedKg, BigDecimal feedKg, BigDecimal harvestedKg, Long aliveCount, BigDecimal survivalPct, BigDecimal standingKg, LocalDate sampledOn, BigDecimal fcr, BigDecimal targetFcr, List<String> missing)`. No money in it. Finance gets unit type `aqua_cohort` in `marginSummary`.

**Rules:**
- Alive count = stocked count − deaths − harvested count. Stocked figures come from `stocking` events; without any, from the cohort's initial figures. Never both.
- If a death or harvest was recorded only by weight, the alive count is null with `count_incomplete`.
- Standing kg = alive count × newest sample weight. A harvested cohort has standing kg 0. No sample gives null with `no_sample`; a sample older than 14 days still computes, with `old_sample` and its date.
- `fcr` follows A6. It is null with `no_stocked_weight`, `no_harvest_weight` (a harvest recorded by count only), `no_sample`, `count_incomplete` or `no_gain` (gain is 0 or less). For `uses_feed = false` it is null with an empty reason, and the screen hides it.
- Finance: cost of a cohort is its `inv_ledger` issues with `reference_type = 'aqua_cohort'`. A feeding that is `short`, `unlinked` or `inventory_off` adds `unsettled_feedings` to `missing`. A lot with no price keeps the existing "price missing" behaviour. Cost is visible only to roles that see finance today.
- Overhead is not spread over cohorts in this task; add `overhead_not_allocated` to `missing`.

- [ ] **Step 1: Write the failing tests**

```java
harvestedCohort_fcr()              // stocked 10, fed 180, harvested 130: 1.50
growingCohort_fcr()                // stocked 10 kg/1000, 50 dead, sample 100 g, fed 127.5: standing 95, fcr 1.50
countOnlyHarvest_hasNoFcr()        // null, "no_harvest_weight"
noSample_hasNoFcr()                // null, "no_sample"
oldSample_isMarked()               // 20 days: value and "old_sample"
correctedFeeding_countsOnce()      // 50 corrected to 5: feedKg 5
stockingEventAndInitial_notDoubled()
noGain_hasNoFcr()                  // "no_gain", no Infinity
seaweed_hasNoFcrAndNoReason()
shortFeeding_marksCostIncomplete() // "unsettled_feedings"
cohortCost_isLedgerSum()           // 10 kg at 9,000: 90,000
operatorSeesNoMoney()
```

- [ ] **Step 2:** Run them. Expected: fail.
- [ ] **Step 3:** Service, route, finance unit.
- [ ] **Step 4:** Cohort detail card: survival, standing weight with its sample date, conversion against target, and plain words for each missing reason.
- [ ] **Step 5:** Run the aquaculture and `Finance` tests, then web. Expected: pass.
- [ ] **Step 6:** Docs, commit `feat(aquaculture): cohort performance and cost`. Report and stop.

**Phase 3 is done when** one cohort can be followed from fry lot to feed drawn, harvest lot, feed conversion and feed cost.

---

# Phase 4: Sensors and advice

Review this phase again before starting it. Real use of Phases 2 and 3 may change it.

### Task 7: Water probes

**Files:**
- Create: `supabase/migrations/079_water_probes.sql`, `aquaculture/ProbeReadings.java`; test `aquaculture/AquacultureProbeTest.java`
- Modify: `iot/DeviceService.java` (`attach`, target names), `dto/IotDtos.java` (`AttachRequest` pattern), `iot/SensorViewService.java`, `iot/agg/AggregationService.java`, the device screen's target list, language files

**Schema:** add `water_unit` to the target check of `device_attachments` and to any subject check on `telemetry_features`; new device type `WATER_QUALITY`, version 1, channels `temp_c` (−5 to 60), `do_mg_l` (0 to 50), `ph` (0 to 14), `salinity_psu` (0 to 100) and `battery_v`, sampled every 900 seconds, stale after 60 minutes. No ammonia channel: cheap probes do not measure it well, so it stays a manual or lab value.

**Interfaces:**
- Consumes: hourly rows in `telemetry_features`; `WaterLimitAlerts.check` (Task 2).
- Produces: `void ProbeReadings.fromHour(UUID farmId, UUID waterUnitId, OffsetDateTime hourStart)`, called after the hour is aggregated.

**Rules:**
- Each complete hour becomes one `water_quality_readings` row with source `iot_sensor`, at the start of the hour, using the hourly mean. Raw samples stay in the telemetry tables.
- If the hour is aggregated again with new values, write a new revision. With the same values, write nothing.
- If a manual or lab reading already exists at that same time, the probe does not replace it.
- An hour with no valid sample writes no row. Silence is shown by the existing stale-device status.
- `water_unit` needs the `aquaculture` module and scope as well as `sensors`.
- The job has no user, but `recorded_by` is required today. The migration makes it nullable with a check: empty only when source is `iot_sensor`.

- [ ] **Step 1: Write the failing tests**

```java
hour_becomesOneReading()             // samples 4, 5, 6: do_mg_l 5, source iot_sensor
reaggregation_makesRevisionOnlyOnChange()
manualReadingAtSameTime_isKept()
missingChannel_staysNull()
lowOxygenFromProbe_opensAlert()
probeOnUnitOfOtherFarm_isRefused()   // 403
manualReadingWithoutUser_isRefusedByDatabase()
```

- [ ] **Step 2:** Run them. Expected: fail.
- [ ] **Step 3:** Migration, attach target, `ProbeReadings`.
- [ ] **Step 4:** Unit page: a line per metric with the band shaded, and gaps left as gaps.
- [ ] **Step 5:** Run the aquaculture tests and every class in the `iot` test package, then web. Expected: pass.
- [ ] **Step 6:** Docs, commit `feat(aquaculture): water probes`. Report and stop.

---

### Task 8: Biomass and feed advice (`aqua.growth@1`)

**Blocked until** a named expert supplies, per profile, the feeding rate by body weight and the daily growth rate, with a source. Without them, do not start.

**Files:**
- Create: `supabase/migrations/080_aqua_growth.sql`, `engine/modules/aqua/AquaGrowthModule.java`, `aquaculture/AquaGrowthService.java`; tests `AquaGrowthModuleTest.java`, `AquacultureGrowthTest.java`
- Modify: `AquacultureController.java`, `CohortPerformance.tsx`, phone cohort screen, language files

**Schema:** add `aqua_cohort` to the subject checks on `calculation_runs`, `calculation_results` and `calc_jobs` (start from the lists in `041_harvest_reconciliation.sql` and any later migration). The expert figures go in `calc_config_versions`, looked up by profile code.

**Interfaces:**
- Consumes: `CohortPerformanceService` (Task 6), `current_aqua_feeding_stock` (Task 4), newest water reading. Follow `FaunaRationModule` and `FaunaRationService` for structure, trace and job.
- Produces: daily result per cohort: `estimatedAvgWeightG`, `estimatedBiomassKg`, `feedAdviceKg`, `feedStockDays`, `missing`; route `GET /cohorts/{id}/growth`.

**Rules:**
- Weight grows from the newest sample at the configured daily rate, for 30 days at most. After that the result is `no_recent_sample` with no numbers.
- Feed advice = estimated biomass × rate for that weight band. When the newest oxygen or temperature value (within 24 hours) is outside the band, give no amount and say "check the water first".
- Estimates are always labelled as estimates and never enter feed conversion (Task 6 uses samples only).
- `feedStockDays` leaves out held stock and is empty when inventory is off.
- No config for the profile gives `no_config`, never a default from another species.
- Fed cohorts only.

- [ ] **Step 1: Write the failing tests** (figures are test values, not farm advice):

```java
grows_fromSample()             // 100 g, 2 %/day, 10 days: 121.90 g
advice_usesWeightBand()        // 950 alive x 100 g = 95 kg, 3 %: 2.85 kg
sampleOver30Days_givesNoNumbers()
lowOxygen_givesNoAmount()
noConfig_givesNoConfig()
seaweedCohort_isSkipped()
heldFeed_isNotCounted()        // 28.5 kg free + 20 held, need 2.85: 10 days
rerunSameDay_supersedesOldResult()
```

- [ ] **Step 2:** Run them. Expected: fail.
- [ ] **Step 3:** Migration, module, service, job, route.
- [ ] **Step 4:** Show the advice on web and phone with the sample date it rests on.
- [ ] **Step 5:** Run the aquaculture, engine and `FaunaRation` tests, then web and phone. Expected: pass.
- [ ] **Step 6:** Docs, commit `feat(aquaculture): growth estimate and feed advice`. Report and stop.

---

## Not in this plan

- Control of aerators, feeders or pumps.
- Hatchery and broodstock, tides, and cage mooring checks.
- Feed nutrient values: [feeding plan](2026-12-26-feeding-and-species-profiles.md), its Phase 2.
- Selling: harvest lots work with the existing commerce orders after Task 5.
- 💡 Water exchange and pond preparation log (liming, drying between cohorts), after Phase 2.
- 💡 Fish health records in the health module, after Phase 3.

## Questions for the owner

1. Decisions A1 to A7: approved 27 December 2026.
2. Who supplies the water, density and feeding figures (A7)? Task 1 can be built without them; alerts stay silent until they are entered, and Task 8 cannot start.
3. Which profile is used first? Test Phase 2 with that one.
