# Feeding, Feed Holds and Species Profiles (Phase 1) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Status:** PR 0 test run done; no feature built. One PR at a time; report to the owner after each PR and wait before the next.

**Goal:** Every feeding is kept and tied to stock, held feed is never issued, and each herd can carry a dated profile such as layer or broiler.

**Architecture:** One `FeedingService` takes feedings from web and phone, draws what stock it can and flags the rest. One SQL function decides whether a stock lot is blocked. Species traits live on immutable profile versions; thresholds stay in `calc_config_versions`.

**Tech Stack:** Java 17+/Spring Boot, `JdbcTemplate`, PostgreSQL 16 + PostGIS, React + TypeScript, Flutter.

**Spec:** the architecture brief and review of 26 December 2026, approved by the owner. The locked decisions are copied below; this file is their only written record.

## Locked decisions

| # | Decision |
|---|---|
| D1 | Short stock: save the feeding, draw what is available, flag the shortfall for a supervisor. Never refuse field truth. |
| D2 | Old phones send free text and no item. Those records are accepted as `unlinked`. Never guess the item from its name. |
| D3 | Inventory module off: save the feeding as `inventory_off`; its cost is incomplete, never 0. |
| D4 | Traits read by code are typed columns with checks. `params` stays for extras. Old versions are immutable: add version 2 rows. |
| D5 | Thresholds live only in `calc_config_versions`. Lookup order: profile code (`POULTRY_LAYER`), then species key (`poultry`). |
| D6 | Existing herds keep no profile. Never guess beef or dairy. Without a profile, results stay exactly as today. |
| D7 | `ConfigResolver` does not change: latest `effective_from` wins, an org row wins a tie, and a row replaces the whole config. |
| D8 | `enabled_calc_modules` stores `fauna.ration`, never `fauna.ration@1`. The config date picks the version. |
| D9 | Hooks shipped now: `tracking_unit` (declared only), `harvest_mode`, `output_types`. |
| D10 | Hooks deferred: `stratum_key`, lineage (use `trace_lot_edges`, not `parent_cohort_id`), `forage_biomass_kg`, partner (use `com_counterparties`). |
| D11 | Dry matter: store one of dry matter or moisture and derive the other; values per lot allowed. Phase 2. |

## Global Constraints

- Advisory only: no endpoint controls equipment.
- `livestock_events`, `inv_ledger`, `calculation_*`, `trace_lot_edges` and `*_profile_versions` are never updated or deleted.
- A missing value stays null and marks the result incomplete. Never 0.
- APIs live under `/api/v1/farms/{farmId}/...` with farm guard, module, scope and role checks. New tables get read-only RLS.
- All user text goes in `frontend/src/i18n/{en,id}.ts` and `mobile/lib/l10n/*.arb`, English and Indonesian.
- Migration numbers below are expected. At merge time take the next free number on `main`.
- A migration that widens a check constraint must keep the values already there (pattern: `042_fauna_ration.sql`).
- Each PR updates `about_project.md` (feature in detail, todo removed) and `docs/api/openapi.json` when routes change.
- Use a separate worktree. Other sessions work in the main folder.

## Review Focus

1. Someone logs a feeding and also issues the same feed from the stock screen: a supervisor can pair them, with no second draw (Task 1).
2. A feeding synced days late: a lot that was good on the feeding day still counts, even if expired today (Task 1).
3. Two phones feed from the last sack at once: stock never goes below 0; the second is flagged short (Task 1).
4. Corn was dried or mixed before the pesticide hold came: the hold still reaches the stock lot (Task 3).
5. A herd changes from grower to layer: earlier days keep the old profile when recalculated (Task 5).

## Test commands

```bash
bash scripts/scratch-db.sh && source scripts/scratch-db.env
cd backend && mvn test                              # full
cd backend && mvn test -Dtest=FeedingServiceTest    # one class
cd frontend && npx tsc --noEmit && npm test && npm run build
cd mobile && flutter gen-l10n && flutter analyze && flutter test
```

`scratch-db.sh` deletes and recreates the `bumi-pg` container. Set `BUMI_PG_NAME` and `BUMI_PG_PORT` to your own values, and adjust the URL, if another session may be using it.

---

### Task 0 (PR 0): Land aquaculture as `071`

**State on 26 December 2026:** the merge is done by another session (`49a43e1`). The migration is `071` and no number is used twice. The full server suite was not run after it.

- [x] **Step 1:** All server, web and phone tests run on `449680a`: server 1,430 run, 4 not passing; web 280/280 and build; phone 201 passed, 1 failed.
- [x] **Step 2:** All five failures also happen on `780ce46`. None is new.
- [ ] **Step 3:** `ContractTest` passes, but `docs/api/openapi.json` lacks the post-production (15) and commerce (23) routes. This gap is older than the merge; not fixed.
- [x] **Step 4:** Reported on 27 December 2026. Details in `about_project.md` §3.6.

A database that already ran the aquaculture file as `065` must be recreated or repaired by hand: Flyway sees a changed history. Ask the owner whether any such database exists.

---

### Task 1 (PR 1): One feeding service on the server

**Files:**
- Create: `supabase/migrations/072_feeding_stock.sql`
- Create: `backend/src/main/java/com/bumi/agropastura/livestock/FeedingService.java`, `FeedingController.java`
- Modify: `livestock/LivestockService.java` (`feed` delegates), `livestock/LivestockController.java`, `livestock/LivestockDtos.java`, `service/HerdEventService.java` (`record` delegates `feeding`), `dto/CoreOpsDtos.java`, `inventory/InventoryService.java`, `finance/FinanceService.java`
- Test: `backend/src/test/java/com/bumi/agropastura/livestock/FeedingServiceTest.java`, `FeedingApiTest.java`; extend `finance/FinanceApiTest.java`

**Schema:**
- `lvs_feeding_stock_entries`, append-only: `id`, `farm_id`, `event_id` (references `livestock_events`), `status` in `posted | short | unlinked | inventory_off | settled`, `item_id` null, `requested_kg` null, `issued_kg` not null default 0, `settle_mode` null in `draw | link_existing | no_stock`, `reason` null, `recorded_by`, `created_at default clock_timestamp()`. Checks: `settle_mode` is set exactly when status is `settled`; `no_stock` needs a reason.
- `lvs_feeding_ledger_links`, append-only: `event_id`, `inv_ledger_id` unique, `farm_id`. One stock line belongs to at most one feeding.
- View `current_lvs_feeding_stock` (security invoker): newest entry per `event_id`.
- Feedings from before `072` get no entry. They read as "not checked"; they are not flagged in bulk.

**Interfaces:**
- Produces:
  - `FeedingDto FeedingService.record(UUID farmId, UUID orgId, UUID user, FeedingCommand c)`
  - `record FeedingCommand(UUID eventId, UUID groupId, UUID itemId, String itemText, BigDecimal quantity, String uom, OffsetDateTime observedAt, Integer head, String note)`; `itemId` null means unlinked; with an `itemId`, `uom` must be the item's own unit
  - `record FeedingDto(UUID id, String stockStatus, BigDecimal requestedKg, BigDecimal issuedKg)`
  - `FeedingDto FeedingService.settle(UUID farmId, UUID orgId, UUID user, UUID eventId, SettleRequest r)`; `record SettleRequest(String mode, UUID itemId, List<UUID> ledgerIds, String reason)`
  - `PartialIssue InventoryService.issueAvailable(UUID farmId, UUID orgId, UUID user, UUID itemId, BigDecimal wanted, UUID herdId, LocalDate usableOn)`; `record PartialIssue(BigDecimal issued, List<UUID> ledgerIds)`
- Routes: `POST /livestock/feedings` (same body, response gains fields but keeps `id`), `GET /livestock/feedings/unsettled` (supervisor; also lists herd issues of `feed` items with no link), `POST /livestock/feedings/{eventId}/settle` (supervisor, `Idempotency-Key`).

**Rules:**
- Event, stock lines, links and entry are one transaction. Short stock is a normal result, not an exception.
- `issueAvailable` takes the item lock first, then draws `min(wanted, unreserved usable stock)`. With nothing free it returns 0 and no lines.
- Expiry is judged on the farm-local feeding day. The stock line is still dated now, so its cost falls on the sync day. This is a known limit; state it in `about_project.md`.
- `POST /animal-groups/{id}/events` accepts an optional `itemId`. A repeated event id returns the same id and draws nothing.
- `POST /livestock/feedings` moves from `execute` to `executeAtomic`.
- A plain stock issue to a herd does **not** create a feeding: moving feed to a pen store is not feeding. It appears in the unsettled list for pairing.
- `draw` draws the still-missing amount and, if stock is still short, writes a new `short` entry. `link_existing` accepts only unlinked herd issues of the same farm and herd.
- Finance: a herd with a feeding whose newest status is `short`, `unlinked` or `inventory_off` gets `unsettled_feedings` in its missing list.
- Finance double count: the transfer query in `marginSummary` adds `and inv_ledger_id is null`. Cost of a stock-moving transfer comes from the stock issue only.

- [ ] **Step 1: Write the failing tests** (10 kg asked unless stated):

```java
fullStock_postsAndLinksEveryFefoLine()      // lots 6 + 9 kg: status "posted", issued 10, 2 links
shortStock_savesFeedingAndDrawsWhatIsThere() // 4 kg: 1 event of 10 kg, "short", issued 4, on hand 0
noStock_savesFeeding()                       // 0 kg: "short", issued 0, 0 ledger lines
freeTextFromOldPhone_isUnlinked()            // itemId null, "jagung", uom "piece": 201, "unlinked", 0 lines
inventoryOff_savesFeeding()                  // "inventory_off"
sameEventIdTwice_drawsOnce()                 // 1 event, on hand falls once
sameIdempotencyKeyTwice_drawsOnce()          // web route
twoAtOnceOnLastSack_neverNegative()          // 2 threads, 10 kg on hand: issued sum 10, 1 posted, 1 short
lateSync_usesLotGoodOnFeedingDay()           // lot expired yesterday, fed 3 days ago: "posted"
reservedStock_isNotTaken()                   // 10 on hand, 8 reserved: issued 2
settleLinkExisting_drawsNothingMore()        // on hand unchanged, "settled"
settleByOperator_isForbidden()               // 403
settleLedgerLineOfOtherFarm_isRefused()      // 403
shortFeeding_marksHerdCostIncomplete()       // missing contains "unsettled_feedings"
transferIssuedToHerd_isCostedOnce()          // 10 kg at 5,000: herd known cost 50,000
```

- [ ] **Step 2:** Run both feeding classes and `FinanceApiTest`. Expected: the new tests fail.
- [ ] **Step 3:** Write the migration, then `issueAvailable`, then `FeedingService`; point both old write paths at it.
- [ ] **Step 4:** Apply the two finance rules.
- [ ] **Step 5:** Run the new tests plus `LivestockApiTest`, `CoreOpsApiTest`, `InventoryApiTest`, `TransfersApiTest`, `FaunaRationServiceTest`. Expected: pass. A test that expects 409 for short feed stock changes to the D1 result; no other old assertion may change.
- [ ] **Step 6:** Docs, OpenAPI, commit `feat(livestock): one feeding service with flagged shortfalls`. Report and stop.

---

### Task 2 (PR 2): Web and phone pick a real feed item

**Files:**
- Modify: `frontend/src/components/FieldDataPages.tsx`, `LivestockOperations.tsx`, `frontend/src/api/client.ts`, `types/api.ts`, `i18n/en.ts`, `i18n/id.ts`
- Create: `frontend/src/components/livestock/UnsettledFeedings.tsx` and its test
- Modify: `mobile/lib/features/ops/ops_forms.dart`, `ops_screen.dart`, `mobile/lib/l10n/app_en.arb`, `app_id.arb`; test `mobile/test/ops_test.dart`

**Interfaces:** consumes Task 1's routes and `itemId` on herd events.

**Rules:**
- The feed field lists stock items of category `feed`; the unit follows the item and is not typed.
- "Not in the list" lets the worker type a name; that record is sent without `itemId`.
- With no cached item list, or inventory off, the form falls back to typed name and unit. Feeding is never blocked.
- The generic web event form no longer offers `feeding`; it links to the feeding form.
- After saving, show the shortfall in plain words. Supervisors see the unsettled list with the three settle choices.

- [ ] **Step 1: Write the failing tests**

```dart
// ops_test.dart
'feed with a picked item sends itemId and the unit of the item'  // body['itemId'] == 'i1', body['uom'] == 'kg'
'feed not in the list sends the typed name and no itemId'        // body.containsKey('itemId') == false
'a feeding queued by the old form is sent unchanged'             // same path and body
```

```ts
// UnsettledFeedings.test.tsx
'shows asked, drawn and missing kg'          // 10, 4, 6
'hides settle buttons from field operators'
'asks for a reason when stock was not used'  // no_stock without reason: not sent
```

- [ ] **Step 2:** Run them. Expected: fail.
- [ ] **Step 3:** Build the forms and texts in both languages.
- [ ] **Step 4:** Run the web and phone commands. Expected: pass, including `l10n_parity_test`, `i18n.test.ts` and `sync_engine_test`.
- [ ] **Step 5:** Try it in the running web app: one full, one short and one unlisted feeding.
- [ ] **Step 6:** Docs, commit `feat(livestock): pick feed from stock and settle shortfalls`. Report and stop.

---

### Task 3 (PR 3): Held lots are never issued

**Files:**
- Create: `supabase/migrations/073_inventory_lot_holds.sql`
- Modify: `inventory/InventoryService.java`, `InventoryController.java`, `InventoryDtos.java`, `transfers/TransferService.java`, `service/FaunaRationService.java` (`stock`), `livestock/FeedingService.java`, `frontend/src/components/InventoryPanel.tsx`, i18n files
- Test: `backend/src/test/java/com/bumi/agropastura/inventory/LotHoldTest.java`; extend `InventoryPanel.test.tsx`

**Schema:**
- `inv_lot_hold_events`, append-only: `id`, `farm_id`, `lot_id`, `action` in `hold | release`, `reason` not blank, `recorded_by`, `created_at default clock_timestamp()`.
- `inv_lot_trace_links`, append-only: `inv_lot_id`, `trace_lot_id`, `farm_id`, primary key on both ids. Backfill from `internal_transfers` rows with `stock_action = 'receive'`, linking the transfer lot and the source lot.
- Function `inv_lot_blocked(p_lot uuid) returns boolean`, stable: true when the newest hold event is `hold`, or when a linked trace lot or any ancestor through `trace_lot_edges` is `quarantined` or `voided`. Walk ancestors with a recursive `union`, not `union all`, so a loop ends.

**Interfaces:**
- Consumes: `issueAvailable`, `FeedingDto` (Task 1).
- Produces: `POST /inventory/lots/{lotId}/hold` and `/release` (supervisor, body `{reason}`); `LotDto` gains `blocked` and `blockReason` (`manual` or `trace_lot`); `FeedingDto` gains `heldStockPresent`.

**Rules:**
- `inv_lot_blocked` is the only definition. `stockLots` and the stock query in `FaunaRationService` both use it, so issue, reserve, feeding and feed runway agree.
- Moving between bins, stock counts and disposal by adjustment stay possible for a held lot.
- A manual release does not lift a trace-lot hold; that is lifted on the trace lot.
- Feeding while the only stock is held: save the feeding as `short` with `heldStockPresent = true`, and show it first in the unsettled list. Animals may have eaten held feed.
- No automatic QA hold on harvest feed yet; that belongs to Phase 2.

- [ ] **Step 1: Write the failing tests**

```java
heldLot_isSkippedByFefo()                      // held 10 + free 5, ask 5: all from the free lot
heldLot_cannotBeReserved()                     // 409
releasedLot_isUsableAgain()
lateCropHold_blocksCornAlreadyInStock()        // corn lot received, then quarantined: issue 409
holdReachesStockThroughProcessing()            // corn -> dried corn -> stock: blocked
releasingManualHold_keepsTraceHold()           // still blocked
rationRunway_leavesOutHeldStock()              // 40 kg, 20 held, need 20 a day: 1 day
feedingWithOnlyHeldStock_isSavedAndMarked()    // "short", heldStockPresent true
holdOnLotOfOtherFarm_isRefused()               // 403
```

- [ ] **Step 2:** Run `LotHoldTest`. Expected: fail.
- [ ] **Step 3:** Write the migration, switch both stock queries, then add the routes, link writing in `TransferService` and web controls in both languages.
- [ ] **Step 4:** Run it plus `InventoryApiTest`, `TransfersApiTest`, `FaunaRationServiceTest`, `FeedingServiceTest` and the web commands. Expected: pass.
- [ ] **Step 5:** Docs, commit `feat(inventory): lot holds that follow trace lots`. Report and stop.

---

### Task 4 (PR 4): Close the read leak, add traits, fix soilless zones

**Files:**
- Create: `supabase/migrations/074_species_traits.sql`
- Modify: `entity/SpeciesProfile.java`, `entity/SpeciesProfileVersion.java`, `service/QueryService.java`, `service/RunService.java`, `platform/jobs/NightlyScheduler.java`, `frontend/src/types/api.ts` and the screens that read soil values
- Test: `backend/src/test/java/com/bumi/agropastura/SpeciesProfileSchemaTest.java`, `SoillessZoneTest.java`; update `SeedSmokeTest.java`

**Schema:**
- Replace `spec_v_read`, `crop_v_read` and `soil_v_read`: readable when the parent profile is global or the user has a role in its organization.
- `species_profiles` gains `species_key` (same list as `animal_groups.species`; required) and `purpose` null in `meat | egg | dairy | breeder`. Fill `cattle` and `goat` for the two old rows.
- `species_profile_versions` gains, all nullable: `tracking_mode` (`individual | batch_flock | colony | area_mass`), `tracking_unit` (`head | kg | colony | tray | bag | line_m | unit`), `uses_feed` boolean, `feed_mode` (`dmi_ration | fcr_batch | substrate_waste | none`), `harvest_mode` (`terminal | recurring | mixed`), `output_types text[]` (locked to `'milk' | 'egg' | 'wool' | 'live_animal'` matching `ck_livestock_events_product`; extend both later when bees/honey land), `allowed_event_types text[]`, `enabled_calc_modules text[]`.
- Checks: `uses_feed = false` allows only `feed_mode` `none` or null; no `enabled_calc_modules` entry contains `@`.
- No stocking or capacity columns: units and limits stay in `calc_config_versions` (D5).
- Seeds, global: Tier 1 only — version 2 of `CATTLE` and `GOAT`, and four new profiles at version 1. Notes say "PLACEHOLDER pending veterinary/husbandry review".

| Code | species_key | purpose | harvest_mode | output_types | feed_mode |
|---|---|---|---|---|---|
| `CATTLE_BEEF` | cattle | meat | terminal | `{live_animal}` | dmi_ration |
| `CATTLE_DAIRY` | cattle | dairy | recurring | `{milk}` | dmi_ration |
| `POULTRY_BROILER` | poultry | meat | terminal | `{live_animal}` | fcr_batch |
| `POULTRY_LAYER` | poultry | egg | recurring | `{egg}` | fcr_batch |

**Soilless rules:**
- `zoneSummaries` returns the zone with null `soilCode`, `fieldCapacityMm` and `wiltingPointMm`. The web shows "Soilless", not 0.
- A water balance run on such a zone raises `RunFailure("zone has no soil profile")`, the same path as a zone with no batch.
- The nightly job skips zones with no soil profile.

- [ ] **Step 1: Write the failing tests**

```java
orgProfileVersion_isHiddenFromOtherOrganizations()  // species, crop and soil: 0 rows as an outsider, 1 as a member
globalProfileVersion_isReadableByAll()
moduleNameWithVersion_isRefused()                   // '{fauna.ration@1}' violates the check
oldSpeciesVersion_isUnchanged()                     // CATTLE version 1: all trait columns null
soillessZone_isListedWithNullSoil()
soillessZone_doesNotHideOtherZones()                // soil zone in the same farm still listed
soillessZone_waterBalanceFailsWithReason()          // RunFailure text, no NullPointerException
nightly_skipsSoillessZone()                         // 0 jobs
```

- [ ] **Step 2:** Run them. Expected: fail; the soilless tests should show the null error seen in the code (`QueryService.java:44`, `RunService.java:213`). If one passes already, keep it and record that.
- [ ] **Step 3:** Write the migration, entities and the soilless fix. Change the seed count in `SeedSmokeTest` from 11 to 15.
- [ ] **Step 4:** Run the full server and web tests. Expected: no new failure.
- [ ] **Step 5:** Docs, commit `feat(profiles): species traits, private org versions, soilless zones`. Report and stop.

---

### Task 5 (PR 5): Dated herd profiles

**Files:**
- Create: `supabase/migrations/075_herd_profile_assignments.sql`, `backend/src/main/java/com/bumi/agropastura/livestock/HerdProfileService.java`
- Modify: `livestock/LivestockController.java`, `service/FaunaOccupancy.java`, `service/FaunaAnalyticsService.java`, `service/FaunaRationService.java`, `service/FaunaRecalcService.java`, `service/FaunaRationTrigger.java`, the three modules in `engine/modules/fauna/`, `service/HerdEventService.java` (`createGroup`), `frontend/src/components/HerdIntelligence.tsx`, i18n files
- Test: `backend/src/test/java/com/bumi/agropastura/livestock/HerdProfileTest.java`; extend `HerdIntelligence.test.tsx`

**Schema:** `herd_profile_assignments`, append-only: `id`, `farm_id`, `group_id`, `species_profile_version_id`, `effective_from date`, `created_by`, `created_at default clock_timestamp()`. A trigger refuses a profile whose `species_key` differs from the herd's species, or one owned by another organization. `run_input_refs.ref_type` also allows `species_profile_version`.

**Interfaces:**
- Produces: `Optional<HerdProfile> HerdProfileService.profileOn(UUID farmId, UUID groupId, LocalDate day)`; `record HerdProfile(UUID versionId, String code, String harvestMode, List<String> calcModules)`. Latest `effective_from <= day` wins, then newest `created_at`.
- Routes: `GET /livestock/profiles`, `GET` and `POST /livestock/groups/{groupId}/profile` (post: supervisor, body `{speciesProfileVersionId, effectiveFrom}`).
- `FaunaOccupancy.Group`, `FaunaStockingModule.Group` and `RationInput` gain `thresholdKey`: the profile code when the config has that key, else the species.

**Rules:**
- Modules stay pure: the service resolves the key and passes it in. Run output gains `thresholdKey` only when a profile is set (D6).
- `harvest_mode` other than `terminal` skips weight-gain FCR with the reason "weight-gain feed conversion does not fit this herd's purpose". Appetite and feed runway still run.
- A module missing from a non-null `enabled_calc_modules` is not run for that herd. Pen modules leave that herd out only if no enabled herd needs it.
- Assigning a profile queues THI, stocking and ration again from `effective_from`, within `bumi.jobs.max-cascade-days`.
- New herds with species `fish` are always refused; the message points to aquaculture. Remove `bumi.livestock.aquaculture-enabled`. Old fish herds stay readable.
- The herd form shows the profile as optional, with "Not set" as the default.

- [ ] **Step 1: Write the failing tests**

```java
noProfile_givesTheSameOutputsAsBefore()       // THI, stocking, ration: stored JSON equal to the pre-change fixture
layerKeyInConfig_winsOverPoultry()            // species_max_fcr has both keys: layer value used
layerKeyMissing_fallsBackToPoultry()
profileChange_keepsEarlierDays()              // broiler to 31 May, layer from 1 June; rerun 31 May uses broiler
layerHerd_skipsWeightGainFcr()                // no FCR_DEGRADED, skip reason present, runway present
runCitesTheProfileVersion()                   // 1 input ref 'species_profile_version'
profileOfAnotherSpecies_isRefused()
profileOfAnotherOrganization_isRefused()
operatorCannotAssign()                        // 403
newFishHerd_isRefused()
```

- [ ] **Step 2:** Capture the pre-change fixture for the first test on the code before this PR. Run the rest. Expected: fail.
- [ ] **Step 3:** Write the migration, service, key lookup, recalculation and form.
- [ ] **Step 4:** Run the full server and web tests. Expected: no new failure.
- [ ] **Step 5:** Docs, commit `feat(livestock): dated herd profiles`. Report and stop.

---

## After Phase 1

- **Phase 2:** feed nutrient specs (D11), automatic QA hold for harvest feed, `fauna.ration@2`, mixing on top of `pp_processing_runs`.
- **Phase 3:** stock-linked aquaculture feeding (`inv_ledger.reference_type` needs a cohort value), then BSF and mushrooms. The aquaculture feeding part is planned as Task 4 of [the aquaculture plan](2026-12-27-aquaculture-next-phases.md); build it once, there.
- **Not covered:** creature checks through `field_report_templates` need a herd link on `field_reports`; today reports link only to a zone.
