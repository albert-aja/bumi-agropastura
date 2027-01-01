# Biological Care & Stage-Aware Cues Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Status:** proposed on 31 December 2026. Nothing is built. The §4.3 items need the owner's approval before any task starts.

**Goal:** Show field workers the right care reminder at the point of action, offline, for all eleven items under "Biological Care & Stage-Aware Cues".

**Architecture:** The server turns recorded dates, stages, and readings into *cues*: a code, a subject, and a start and end time. One endpoint returns every cue of a farm for the next 14 days. The phone caches that list, picks the cues whose time window covers "now", and shows them in one shared banner on Home, Asset Passport, tasks, and forms. Thresholds live in one dated configuration, `care.cues`.

**Tech Stack:** PostgreSQL migrations, Spring Boot (`JdbcTemplate`), React + Vitest, Flutter + Riverpod.

**Spec:** the eleven items under "Biological Care & Stage-Aware Cues" in [about_project.md §4.3](../../../about_project.md#s-4-3). The decisions below complete that spec.

## What the code shows

| # | Item in §4.3 | State on `main` | Task |
|---|---|---|---|
| 1 | Mother and newborn care | Due dates, heat checks, and birth links exist. The rest is missing, as described. | 10, 11, 12 |
| 2 | Fasting before transport or harvest | `lvs_trips.planned_on` exists and phones already cache trips. `aqua_cohorts` has no planned harvest date. | 4 |
| 3 | Flock age and feed stage | `animal_groups` has no placement date. | 6 |
| 4 | Pond grading and feed tray | Only static text exists. `aqua_cohorts.start_date` can be used. | 5 |
| 5 | Critical crop stages | The global Tier 2 stage lists added in `086` are empty (`{"stages":{}}`). | 9 |
| 6 | New arrival and post-weaning | **No longer blocked:** purchase and birth forms are on `main`. | 7 |
| 7 | *TBM* / *TM* tree cues | Phones already cache `plantingYear` per block. Age bands are seeded for oil palm only. | 8 |
| 8 | Time since harvest | Harvest times are stored. Carcass lots store only a date. | 13 |
| 9 | Sick animal care plans | **Already built** (migration `119`, §2). Only demo seed rows are missing. | 1 |
| 10 | Spray and re-entry banner | **Half built:** `crop_treatments.rei_hours` and `reentry_allowed_at` are stored, and the web shows them. The phone shows them only while a spray is being entered. | 2 |
| 11 | Pre-feed pond check | The rule exists (`AquaGrowthService.isWaterUnsafe`), but the phone never sees the result. | 3 |

## Decisions

| # | Decision | Reason |
|---|---|---|
| 1 | One cue endpoint and one phone cache, not eleven separate changes. | Eleven extra requests would worsen the open `P2` sync-traffic item. |
| 2 | The server sends time windows; the phone compares them with its clock. | A phone that has been offline for days still starts and ends each reminder correctly. |
| 3 | Cues are computed on read and never stored. They create no alerts and no push messages. | They are reminders. A stored copy could disagree with the record behind it. |
| 4 | A missing date, stage, or setting produces no cue. Nothing is guessed. | Required by the spec. |
| 5 | A cue based on unconfirmed settings carries `placeholder: true`, shown as "Not yet confirmed by an expert". | Same honesty rule as the calculation layer. |
| 6 | Cues never block saving. | Existing holds (quarantine, withdrawal, pre-harvest) keep blocking as they do today. |
| 7 | If a spray has no recorded re-entry time, the phone says "Recently sprayed, re-entry time not recorded. Ask your supervisor." | Silence would look like permission. |
| 8 | Crop stage names come only from an agronomist's crop profile version. The plan ships the mechanism and a demo profile, not real stages. | Required by the spec. A new stage also needs a `kc` value, or water-balance results change. |
| 9 | Feed factors for pregnancy and lactation ship switched off. | A manager may already have raised the ration; turning the factor on would count it twice. |
| 10 | Feed-tray checks show for every shrimp feeding. The text names molting and low appetite. | Molting is not recorded, so it cannot be detected. |

## Draft values for expert review

These go into the global `care.cues` row, marked `PLACEHOLDER`. An expert must confirm them before pilot use. `null` means the cue stays hidden.

| Key | Draft | Reviewer |
|---|---|---|
| `horizon_days` | 14 | none (technical) |
| `recent_spray_hours` (spray without a re-entry time) | 24 | agronomist |
| `arrival_watch_days`, `post_weaning_watch_days` | 14, 14 | veterinarian |
| `fasting_days_before.livestock`, `.poultry`, `.aqua` | 1, 1, 1 | veterinarian, aquaculture specialist |
| `flock.<species profile code>`: `brooding_until_day`, `grower_from_day`, `late_growth_from_day` | `null` for every code | veterinarian |
| `grading_every_days.CATFISH`, `.TILAPIA` | 14, 30 | aquaculture specialist |
| `harvest_lookback_hours` | 72 | none (technical) |
| `harvest_target_hours.palm_ffb`, `.fish`, `.carcass`, `.wet_corn`, `.cocoa` | `null` (elapsed time shows without a target) | agronomist, quality lead |
| `late_pregnancy_days`, `heat_check_soon_days` | 60, 3 | veterinarian |

## Global Constraints

- Every user-facing string goes in `mobile/lib/l10n/app_en.arb` and `app_id.arb`, or `frontend/src/i18n/en.ts` and `id.ts`, with full EN/ID key parity. The server sends codes, never sentences.
- Cues are advisory and non-diagnostic. No text names a disease, declares food safe, or gives a dose.
- Missing values show as `—` or hide the cue. They are never `0`.
- Day-based windows start and end at midnight in the farm's time zone.
- Migrations take the next free number at merge time (`124` when this was written) and end with `call public.apply_api_policies();`. New tables are append-only (`forbid_mutation()`), have row-level security, and use composite `(id, farm_id)` foreign keys.
- `species_profile_versions` and `crop_profile_versions` are immutable: add nullable columns, then insert a new version, as `084` does.
- New tables and columns get rows in `supabase/seed/099_full_demo_dev_seed.sql` (fixed UUIDs, `on conflict do nothing`).
- Touch targets are at least 48dp. No overflow at text scale 1.5 on a 360×640 screen.
- When a task ships, move its description to Part 2 of `about_project.md`, update Part 1 for migrations and formulas, and delete or shorten its §4.3 item.
- Regenerate `openapi.json` after every endpoint or DTO change.
- Tests: `mvn test -Dtest=<Class>` in `backend/`; `npx vitest run <file>` in `frontend/`; `flutter test <file>` in `mobile/`. API tests need `BUMI_IT_DB_URL`, `BUMI_IT_DB_USER`, and `BUMI_IT_DB_PASSWORD`, and are skipped without them. Report skipped tests as skipped.

## Review Focus

1. The phone was last synced before a spray, so it has no cue for it: the banner area shows "as of" time instead of implying the zone is clear (Task 2).
2. The phone has a queued spray or pond reading the server has not seen: the local entry counts (Tasks 2 and 3).
3. A worker has only the `crop` scope: no livestock or pond cue is in the response (Task 1).
4. A trip is cancelled, or a pregnancy check is corrected to "not pregnant": the related cues disappear at the next sync (Tasks 4 and 10).
5. A farm in `Asia/Jayapura` (UTC+9): a day-based cue starts at local midnight, not at UTC midnight (Task 1).

## File map

| File | Responsibility |
|---|---|
| `backend/.../care/CareCueDtos.java` | `CareCueDto`, `CareCueListDto` |
| `backend/.../care/CareCueConfig.java` | parses `care.cues`; missing keys become null |
| `backend/.../care/CueRule.java` | interface: one rule family returns a list of cues |
| `backend/.../care/CareCueService.java`, `CareCueController.java` | collects rules, applies module and scope checks |
| `backend/.../care/rules/*.java` | one class per rule family and module, listed in each task |
| `mobile/lib/features/care/care_cue.dart` | model, `activeCues(...)`, local cues from queued records |
| `mobile/lib/features/care/care_cue_banner.dart` | `CareCueBanner`, `CareTodaySection`, code-to-text mapping |
| `frontend/src/components/care/CareCueList.tsx` | web list used on **Today** and in **Livestock** |

`backend/...` stands for `backend/src/main/java/com/bumi/agropastura`. Tests sit in the matching test folders.

## Order

| Slice | Tasks | Size | Why here |
|---|---|---|---|
| A. Foundation and safety | 1, 2, 3 | `M` | People's safety first, and the data already exists |
| B. Feeding | 4, 5 | `S` | Adds one column |
| C. Flocks and arrivals | 6, 7 | `S` | Adds one column |
| D. Trees and crops | 8, 9 | `S–M` | Real use of Task 9 waits for an agronomist |
| E. Mothers and newborns | 10, 11, 12 | `M` | Largest; adds a table and a ration version |
| F. Time since harvest | 13 | `S` | Independent |

Slice A comes first. The others need only Task 1, except Task 7 (post-weaning part), which needs the weaning trait from Task 10. Use one branch and worktree per slice. Slices all edit `aqua_forms.dart`, `ops_screen.dart`, or the language files, so merge them one at a time.

**Before Slice A:** `perf/sync-and-web-load` is not merged and changes the same phone sync code (`field_work_controller.dart`). Merge it first, or expect a conflict in Task 1. `feat/water-network-unified-model` may also take migration `124`.

---

## Slice A: foundation and safety

### Task 1: Cue endpoint, phone cache, and shared banner (also closes item 9)

**Files:**
- Create: `supabase/migrations/124_care_cues.sql`, the five foundation files in `backend/.../care/`, `care_cue.dart`, `care_cue_banner.dart`, `CareCueList.tsx`
- Modify: `CalcConfigService.java` (add `care.cues` to `MANAGED_MODULES`), `mobile/lib/core/network/api_client.dart`, `field_work_controller.dart`, `home_screen.dart`, `asset_passport_screen.dart`, `frontend/src/api/client.ts`, `frontend/src/types/api.ts`, all four language files, the dev seed, `about_project.md`
- Test: `CareCueServiceTest.java`, `CareCueApiTest.java`, `mobile/test/care_cue_test.dart`, `CareCueList.test.tsx`

**Interfaces:**
- Produces: `record CareCueDto(String id, String code, String subjectType, UUID subjectId, String subjectLabel, OffsetDateTime showFrom, OffsetDateTime showUntil, Map<String, Object> params, boolean placeholder)`. `id` is `code:subjectId:showFrom`. `subjectType` is `zone`, `block`, `herd`, `animal`, `water_unit`, or `aqua_cohort`.
- Produces: `record CareCueListDto(OffsetDateTime generatedAt, List<CareCueDto> cues)`
- Produces: `interface CueRule { String module(); String scope(); List<CareCueDto> cues(CueContext ctx); }` and `record CueContext(UUID farmId, ZoneId zone, Instant now, CareCueConfig config)`. A rule that serves two modules is split into two classes.
- Produces: `GET /api/v1/farms/{farmId}/care-cues`, readable by every farm member
- Produces (phone): `List<CareCue> activeCues(List<CareCue> all, DateTime now, {String? subjectId})`, `FieldWorkState.careCues`, `FieldWorkState.careCuesAt`, cached document type `care_cue`
- Produces (phone): `CareCueBanner({required List<CareCue> cues, DateTime? asOf})`; an unknown code renders nothing

- [ ] **Step 1: Write failing server tests** in `CareCueServiceTest` with fake rules: `cuesOutsideHorizon_areDropped`; `ruleOfDisabledModule_isNotCalled`; `ruleOutsideCallerScope_isNotCalled`; `oneFailingRule_doesNotHideTheOthers` (the failure is logged); `dayWindow_startsAtFarmMidnight` (for `2027-01-10` in `Asia/Jayapura`, `showFrom` is `2027-01-09T15:00:00Z`).
- [ ] **Step 2: Run** `mvn test -Dtest=CareCueServiceTest`. Expected: compilation fails.
- [ ] **Step 3: Write the migration.** Insert `care.cues` version 1 into `calc_config_versions` with the draft values above, `is_placeholder = true`, and note `PLACEHOLDER pending expert review`, following the `livestock.calendar` row in `085`.
- [ ] **Step 4: Implement** the server types. `CareCueConfig.from(Map<String,Object>)` returns null for each missing key. Load it with `RuntimeCalcConfig.forFarm(jdbc, "care.cues", day, farmId)`.
- [ ] **Step 5: Write `CareCueApiTest`:** `fieldOperator_canRead`, `memberOfOtherFarm_gets403`, `cropOnlyMember_seesNoLivestockCue`. Run both classes. Expected: pass.
- [ ] **Step 6: Write failing phone tests:** `activeCues` includes a cue at exactly `showFrom` and excludes it at `showUntil`; an unknown code draws nothing; a 404 from an older server keeps the cached list and does not fail the sync; the banner fits at 360×640 with text scale 1.5.
- [ ] **Step 7: Implement the phone side.** Add one `SyncStep('care_cues', ...)` with one request, outside the module-specific steps. `CareTodaySection` sits below `NeedsCareTodaySection` on Home, shows at most five cues with "Show all", and opens the subject's passport. The passport shows `CareCueBanner` above the header card, both online and from cache.
- [ ] **Step 8: Implement `CareCueList.tsx`** on web **Today**, with a test for an empty list and an unknown code.
- [ ] **Step 9: Close item 9.** Add demo rows for `lvs_care_cases` and `lvs_care_case_events` to the dev seed (one active case on an animal, one recovering case on a flock). Delete the "Sick animal care plans" item from §4.3; §2 already describes it.
- [ ] **Step 10: Run** `flutter test test/care_cue_test.dart test/l10n_parity_test.dart test/home_screen_test.dart test/asset_passport_test.dart`, `npx vitest run src/components/care`, and `mvn test -Dtest=CareCue*`. Expected: pass. Commit.

### Task 2: Spray and re-entry banner (item 10)

**Files:** create `rules/SprayRules.java`; modify `care_cue.dart`, `ops_screen.dart`, `work_order_screen.dart`; test `SprayRulesTest.java`, `care_cue_test.dart`

**Interfaces:**
- Consumes: Task 1 types, and the phone's existing `computeReentryAllowedAt(DateTime, Object?)`
- Produces: `REENTRY_CAUTION` (params `product`, `reentryAllowedAt`) and `RECENT_SPRAY_NO_REENTRY` (params `product`, `appliedAt`), subject `zone`
- Produces (phone): `List<CareCue> localSprayCues(List<SyncRecord> records)`

- [ ] **Step 1: Write failing tests:** a spray at 08:00 with a 24-hour interval gives `REENTRY_CAUTION` from 08:00 to 08:00 the next day; two sprays on one zone give one cue with the later end; a spray with no interval gives `RECENT_SPRAY_NO_REENTRY` for `recent_spray_hours`; an interval of `0` gives no cue; a null `recent_spray_hours` gives no cue for the second code.
- [ ] **Step 2: Implement `SprayRules`** from `crop_treatments` (module and scope as the zone list endpoint uses for crops).
- [ ] **Step 3: Write failing phone tests:** a queued spray that is not a conflict produces the same cue as the server would; the same spray is not shown twice after it syncs; with cues last fetched more than 24 hours ago, the zone passport shows `careCueStaleNotice` ("Spray information last updated {time}. Check with your supervisor before entering.").
- [ ] **Step 4: Show the banner** on the zone passport, at the top of every `ops` form with a selected zone, and on work orders linked to a zone. Use the critical tone and an icon, not color alone.
- [ ] **Step 5: Run** `mvn test -Dtest=SprayRulesTest` and `flutter test test/care_cue_test.dart test/ops_test.dart test/crop_treatment_test.dart`. Expected: pass. Commit.

### Task 3: Pond water check before feeding (item 11)

**Files:** create `aquaculture/PondWaterStatusService.java`, `rules/PondRules.java`; modify `AquaGrowthService.java`, `aqua_forms.dart`; test `PondRulesTest.java`, `AquacultureGrowthTest.java`, `aquaculture_test.dart`

**Interfaces:**
- Produces: `record PondWaterStatus(boolean unsafe, List<String> reasons, OffsetDateTime readingAt)` with reasons `DO_LOW`, `TEMP_OUT_OF_BAND`, `PH_OUT_OF_BAND`, `SALINITY_OUT_OF_BAND`; `PondWaterStatusService.status(UUID farmId, UUID waterUnitId)`. `isWaterUnsafe` moves here as `unsafe` and `AquaGrowthService` calls it, so there is one rule. `unsafe` stays limited to oxygen and temperature, so `aqua.growth@1` results do not change; the cue shows for any reason.
- Produces: `POND_WATER_CHECK`, subject `water_unit`, params `reasons`, `readingAt`; ends 24 hours after the reading, which is the existing `FRESH_WINDOW`

- [ ] **Step 1: Write failing tests:** oxygen below the strictest active cohort limit gives the cue; a pH outside its limits gives the cue but leaves `unsafe` false; a normal reading gives none; a simulated reading gives none; a pond whose limits are all null gives none; a reading 25 hours old gives none. Existing `AquacultureGrowthTest` stays green.
- [ ] **Step 2: Extract the rule and implement `PondRules`.** Batch the queries: at most three per farm, not per pond.
- [ ] **Step 3: Write failing phone tests:** the banner is the first element of the feeding form for a cohort in that pond; it is absent for other event types; changing the cohort changes the banner; a newer reading waiting to sync adds "A newer reading is waiting to be sent"; saving still works.
- [ ] **Step 4: Implement in `AquaEventForm`** above the cohort selector, with a button that opens the water reading form.
- [ ] **Step 5: Run** `mvn test -Dtest=PondRulesTest+AquacultureGrowthTest` and `flutter test test/aquaculture_test.dart`. Expected: pass. Commit.

> Global pond profiles have empty oxygen limits until the `A1` expert sign-off (§4.1). Until an organization sets its own limits, this banner cannot appear.

---

## Slice B: feeding

### Task 4: Fasting reminder before transport or harvest (item 2)

**Files:** create `supabase/migrations/<next>_aqua_planned_harvest.sql`, `rules/FeedingRules.java`, `rules/AquaFeedingRules.java`; modify `AquacultureDtos.java`, `AquacultureService.java`, `AquacultureController.java`, `AquaculturePanel.tsx`, `ops_screen.dart`, `aqua_forms.dart`, the dev seed; test `FeedingRulesTest.java`, `AquacultureApiTest.java`, `ops_test.dart`

**Interfaces:**
- Produces: nullable column `aqua_cohorts.planned_harvest_on date`, with a check that it is not before `start_date`
- Produces: `PATCH /aquaculture/cohorts/{cohortId}/planned-harvest`, body `{"plannedHarvestOn": "2027-02-01"}` or null; `supervisor+`; also a new field `plannedHarvestOn` in `AquaCohortDto`
- Produces: `HOLD_FEED`, subject `herd` or `aqua_cohort`, params `reason` (`transport`, `slaughter`, `harvest`), `plannedOn`

- [ ] **Step 1: Write failing rule tests** with a one-day window and a trip planned for 10 January: the cue covers 9 January 00:00 to 11 January 00:00 farm time; a trip with status `left`, `closed`, or `cancelled` gives none; a trip without `planned_on` gives none; a herd named through a tagged animal and through a head count gives one cue; purpose `there_and_back` gives none.
- [ ] **Step 2: Implement `FeedingRules`** from `lvs_trips` joined to `lvs_trip_heads` and `lvs_trip_animals`. When only tagged animals of a herd travel, add param `animalTags` so the notice names them instead of the whole herd.
- [ ] **Step 3: Add the column, endpoint, and web date field.** API tests: `plannedHarvestBeforeStart_is400`, `fieldOperator_is403`, `null_clearsTheDate`.
- [ ] **Step 4: Implement `AquaFeedingRules`** for active cohorts that use feed.
- [ ] **Step 5: Show the banner** on the livestock and pond feeding forms: "Hold feed, keep water available" for livestock, and "Hold feed before harvest" for ponds. Test that the pond text does not mention drinking water.
- [ ] **Step 6: Run** the listed tests. Expected: pass. Commit.

### Task 5: Pond grading and feed-tray cues (item 4)

**Files:** extend `rules/PondRules.java`, `aqua_forms.dart`, language files; test `PondRulesTest.java`, `aquaculture_test.dart`

**Interfaces:** produces `GRADE_SIZES` (subject `aqua_cohort`, params `ageDays`) and `CHECK_FEED_TRAY` (subject `aqua_cohort`, no params)

- [ ] **Step 1: Write failing tests:** a catfish cohort started on 1 January with a 14-day interval gives cues starting on 15 and 29 January, each three days long; the start day itself gives none; a species without an interval gives none; a planned or harvested cohort gives none; a `crustacean` cohort gives `CHECK_FEED_TRAY` for the whole horizon.
- [ ] **Step 2: Implement.** `GRADE_SIZES` appears on Home and the pond passport. `CHECK_FEED_TRAY` appears only on the feeding form, so it does not fill Home every day.
- [ ] **Step 3: Run** the listed tests. Expected: pass. Commit.

---

## Slice C: flocks and arrivals

### Task 6: Flock placement date and age cues (item 3)

**Files:** create `supabase/migrations/<next>_flock_placement.sql`, `rules/FlockRules.java`; modify `CoreOpsDtos.java`, `HerdEventService.java` (creates and updates groups) and its controller, `LivestockPanel.tsx`, the dev seed; test `FlockRulesTest.java`, `LivestockApiTest.java`

**Interfaces:**
- Produces: nullable columns `animal_groups.placed_on date` and `placed_age_days int not null default 0 check (placed_age_days between 0 and 1000)`; `GroupDto` gains `LocalDate placedOn` and `Integer ageDays` (null without a date)
- Produces: `PATCH /farms/{farmId}/livestock/groups/{groupId}/placement`, `supervisor+`
- Produces: `BROODING_CHECK`, `FEED_STAGE_CHANGE`, `LATE_GROWTH_HEAT`, subject `herd`, param `ageDays`

- [ ] **Step 1: Write failing tests** with settings 14 / 21 / 28 and placement at age 0: brooding covers ages 0–14; the feed change covers ages 21–23; late growth starts at 28; placement at age 10 shifts all three; no placement date gives none; a null setting hides only its own cue; a flock with zero heads gives none; a non-poultry herd gives none.
- [ ] **Step 2: Implement.** Resolve the species profile code through the dated herd profile assignment, then look up `flock.<code>`. Without an assignment, give no cue: a layer and a broiler must not share values.
- [ ] **Step 3: Add the date field** to the web group form and the API tests `futurePlacement_is400` and `fieldOperator_is403`. Existing groups stay without a date.
- [ ] **Step 4: Run** the listed tests. Expected: pass. Commit.

### Task 7: New-arrival and post-weaning watch (item 6)

**Files:** create `rules/ArrivalRules.java`; test `ArrivalRulesTest.java`

**Interfaces:**
- Consumes: `weaning_age_days` from Task 10 for the post-weaning part
- Produces: `NEW_ARRIVAL_WATCH` (subject `herd`, params `arrivedOn`, `heads`) and `POST_WEANING_WATCH` (subject `animal`, param `weanedOn`)

- [ ] **Step 1: Write failing tests:** a `purchase` event on 1 January with a 14-day window gives a cue until 15 January; heads received through a movement trip count as arrivals; two purchases in one herd give two cues, not a merged window; an animal born 100 days ago with a weaning age of 90 gives `POST_WEANING_WATCH` for 4 more days; a species without a weaning age gives none; a dead or sold animal gives none.
- [ ] **Step 2: Implement** from `livestock_events` and `lvs_animals.birth_date`. If more than five animals of one herd are in the post-weaning window, return one herd cue with param `count`.
- [ ] **Step 3: Show** both on Home, the passport, and the livestock feeding form. Run the tests. Expected: pass. Commit.

---

## Slice D: trees and crops

### Task 8: *TBM* and *TM* tree cues (item 7)

**Files:** create `rules/TreeRules.java`; modify `PlantationService.java`, `asset_passport_screen.dart`; test `TreeRulesTest.java`, `PlantationAgeBandTest.java`, `asset_passport_test.dart`

**Interfaces:**
- Produces: `Optional<AgeBandRules> PlantationService.resolveAgeBands(UUID farmId, String cropCode)`; `resolveOilPalmAgeBands` calls it and keeps its default. Other crops have no default.
- Produces: `TREE_IMMATURE_CARE` and `TREE_MATURE_CARE`, subject `block`, params `cropCode`, `ageYears`, `ageGroup`

- [ ] **Step 1: Write failing tests:** a 2-year-old oil palm block is immature; a 4-year-old one is mature; a cocoa block without bands gives none; a block without `planting_year` gives none; a planting year in the future gives none; a block with two different tree crops gives none.
- [ ] **Step 2: Implement.** Take the crop from the active batches of the block's zones, and use oil palm when the block has palm harvest or stand records.
- [ ] **Step 3: Write the text.** Oil palm immature: *kastrasi*, circle weeding, cover crop. Oil palm mature: pruning, circle and path access, loose-fruit pickup. Other crops use a general immature and mature text without *kastrasi* or loose fruit.
- [ ] **Step 4: Show** the cues on the block passport and in palm forms only. They last for years, so they do not appear on Home. Add `block` to the passport's offline lookup, which today supports only zone, herd, and animal.
- [ ] **Step 5: Run** the listed tests. Expected: pass. Commit.

### Task 9: Critical crop-stage badges (item 5)

**Files:** create `rules/CropStageRules.java`; modify `ops_screen.dart`, `CropTreatmentForm.tsx`, the dev seed; create `docs/agronomy-stage-sign-off.md`; test `CropStageRulesTest.java`, `CropTreatmentForm.test.tsx`, `care_cue_test.dart`

**Interfaces:**
- Produces: optional key in crop profile `params`: `"critical_stages": {"<stage name>": "transplanting" | "silking" | "flowering" | "fruit_set"}`. Unknown values are ignored.
- Produces: `CRITICAL_STAGE`, subject `zone`, params `kind`, `stage`, `cropCode`, `expectedOn` (null when the stage is current)

- [ ] **Step 1: Write failing tests:** an active batch whose current stage is mapped gives the cue; a mapped stage expected in 5 days, from the existing stage forecast, gives a cue that starts 3 days before with `expectedOn` set; a profile without the key gives none; `{"stages":{}}` gives none; a closed batch gives none.
- [ ] **Step 2: Implement,** reusing the timeline logic in `CropOpsService` so there is one forecast.
- [ ] **Step 3: Show** the badge on Home and on both spray forms: "Corn is silking. Check with your supervisor before spraying." It never disables the save button.
- [ ] **Step 4: Add one demo organization profile** (corn with a `silking` stage and a `kc`) to the dev seed, marked `PLACEHOLDER`. Do not add global stages.
- [ ] **Step 5: Write the sign-off sheet:** for rice, corn, and chili, the agronomist fills in stage names, order, typical days, `kc`, irrigation cutoff, and which stage is critical.
- [ ] **Step 6: Run** the listed tests. Expected: pass. Commit.

---

## Slice E: mothers and newborns (item 1)

### Task 10: Pregnancy checks, species traits, and mother state

**Files:** create `supabase/migrations/<next>_pregnancy_checks.sql`, `livestock/MotherCareMath.java`; modify `LivestockService.java`, `LivestockController.java`, `LivestockDtos.java`, `LivestockMath.java`, the dev seed; test `MotherCareMathTest.java`, `LivestockMathTest.java`, `LivestockApiTest.java`

**Interfaces:**
- Produces: append-only table `lvs_pregnancy_checks`: `id`, `farm_id`, `mating_id`, `checked_on date`, `result` (`pregnant`, `not_pregnant`, `unsure`), `method` (`palpation`, `ultrasound`, `observation`, `other`), `note`, `recorded_by`, `created_at`. The latest `checked_on`, then `created_at`, wins.
- Produces: nullable columns on `species_profile_versions`: `dry_off_days_before_due`, `lactation_days`, `weaning_age_days`, `rebreed_after_days`, plus new global versions for the four codes in `084` with these columns **null**, noted `PLACEHOLDER pending veterinary/husbandry review`. `BreedingTraits` gains the same four fields.
- Produces: `POST /farms/{farmId}/livestock/pregnancy-checks` with an idempotency key; `supervisor+` or `vet`
- Produces: `record MotherState(boolean pregnant, boolean lactating, boolean dry, LocalDate dueOn, LocalDate dryOffOn, LocalDate weanOn, LocalDate nextBreedingOn)` and `static MotherState MotherCareMath.state(MatingFact latestMating, String latestCheckResult, LocalDate lastBirthOn, BreedingTraits traits, LocalDate asOf)`

Rules:

```text
pregnant       = latest check of the latest mating is 'pregnant' and no birth since that mating
dryOffOn       = dueOn - dry_off_days_before_due       (pregnant only)
dry            = pregnant and asOf >= dryOffOn
lactating      = lastBirthOn exists, asOf < lastBirthOn + lactation_days, and not dry
weanOn         = lastBirthOn + weaning_age_days
nextBreedingOn = lastBirthOn + rebreed_after_days      (only while not pregnant)
any missing input makes that one value null or false
```

- [ ] **Step 1: Write failing math tests:** one per rule; a dam both pregnant and lactating before dry-off; a birth after the mating clears `pregnant`; `unsure` is not pregnant; each trait set to null affects only its own output.
- [ ] **Step 2: Write failing calendar tests:** `not_pregnant` removes the `due` event of that mating; `pregnant` removes the `heat_check` event; no check keeps today's behaviour exactly.
- [ ] **Step 3: Write failing API tests:** a check dated before the mating is 400; a future date is 400; another farm's mating is 403; `field_operator` is 403; the same idempotency key stores one row.
- [ ] **Step 4: Implement.** Herds pinned to an older profile version keep null traits until a manager assigns the new version; state this in the release note.
- [ ] **Step 5: Run** the three test classes. Expected: pass. Commit.

### Task 11: Badges, dates, and newborn link on screens

**Files:** create `rules/MotherRules.java`; modify `PassportDtos.java`, `PassportService.java`, `AssetPassportDrawer.tsx`, `asset_passport_screen.dart`, `LivestockOperations.tsx`, `LivestockService.java`; test `MotherRulesTest.java`, `PassportServiceTest.java`, and the matching web and phone tests

**Interfaces:**
- Consumes: `MotherCareMath.state(...)`
- Produces: `AssetPassportDto.motherState` (nullable) and `AssetPassportDto.newborns: List<NewbornDto(UUID id, String tag, LocalDate bornOn, int ageDays)>`; `AnimalDto.motherState` so badges work offline from the cached animal list
- Produces: `HEAT_CHECK_DUE`, `BIRTH_DUE`, `DRY_OFF_DUE`, `WEANING_DUE`, `REBREED_DUE`, subject `animal`, param `date`

- [ ] **Step 1: Write failing tests:** each cue starts 3 days before its date and ends 7 days after it, except `BIRTH_DUE`, which starts 14 days before and ends when a birth is recorded or after the existing overdue grace period; a dam with no mating or birth has a null `motherState`; `newborns` lists only offspring younger than the weaning age, or none when it is unset.
- [ ] **Step 2: Implement** with set-based queries; the animal list must not run one query per animal. Test with 200 animals that the query count stays constant.
- [ ] **Step 3: Add the web form** for a pregnancy check beside the breeding calendar, and badges **Pregnant**, **Lactating**, **Dry**, and **Mated, not checked** on web and phone. Workers see badges only.
- [ ] **Step 4: Run** the listed tests. Expected: pass. Commit.

### Task 12: Optional feed factors

**Files:** create `supabase/migrations/<next>_ration_stage_factors.sql`, `engine/modules/fauna/FaunaRationV3Module.java`; modify `FaunaRationService.java`, `MrpForecastService.java`, `about_project.md` (`#s-1-6`); test `FaunaRationV3ModuleTest.java`, `FaunaRationV2ModuleTest.java`, `FaunaRationGoldenTest.java`, `FaunaRationServiceTest.java`, `MrpForecastServiceTest.java`

**Interfaces:**
- Consumes: `MotherState`, `late_pregnancy_days`
- Produces: `fauna.ration@3`, equal to `@2` plus optional config keys `late_pregnancy_factor` and `lactation_factor` (range 1.0–2.0, null by default)
- Produces: `static double herdStageFactor(int heads, int latePregnant, int lactating, Double latePregnancyFactor, Double lactationFactor)`

$$f_{\text{stage}} = \frac{n_{\text{late}} \cdot f_{\text{late}} + n_{\text{lact}} \cdot f_{\text{lact}} + (N - n_{\text{late}} - n_{\text{lact}})}{N}$$

A dam that is both late-pregnant and lactating counts once, with the higher factor. A null factor counts as 1. The result multiplies the planned amount beside the existing heat factor.

- [ ] **Step 1: Write failing tests:** 10 heads, 2 late-pregnant at 1.2, and 3 lactating at 1.5 give `1.19`; both factors null give exactly the `@2` result for the same input; zero heads give no division error; the trace shows the head counts and factors used.
- [ ] **Step 2: Implement** the module and select it by the configuration's module version. `@1` and `@2` stay unchanged, so old runs stay reproducible.
- [ ] **Step 3: Apply the same function** to each day in the 90-day forecast, using the expected state on that day. Test that a due date inside the horizon moves a dam from late-pregnant to lactating.
- [ ] **Step 4: Add a warning** beside the setting: "Leave empty if your ration plan already includes extra feed for pregnant or lactating animals."
- [ ] **Step 5: Run** `mvn test -Dtest=FaunaRation*+MrpForecast*`. Expected: pass. Commit.

---

## Slice F: time since harvest

### Task 13: Elapsed time on load and dispatch cards (item 8)

**Files:** create `rules/PalmHarvestAgeRule.java`, `rules/AquaHarvestAgeRule.java`, `rules/CropHarvestAgeRule.java`, `rules/CarcassAgeRule.java`; modify `truck_load_screen.dart`, `HarvestPanel.tsx`, `CommercePanel.tsx`; test `HarvestAgeRulesTest.java`, `harvest_test.dart`, `HarvestPanel.test.tsx` (new), `CommercePanel.test.tsx`

**Interfaces:**
- Produces: `SINCE_HARVEST`, params `commodity` (`palm_ffb`, `fish`, `wet_corn`, `cocoa`, `carcass`), `harvestedAt` or `harvestedOn`, `targetHours` (null when unset)
- Produces (phone and web): `sinceHarvest(params, now)` returns hours below 48 hours, otherwise days; a date-only source always returns days

- [ ] **Step 1: Write failing tests:** two palm harvests at 06:00 and 09:00 with no load since use 06:00; a load at 10:00 that includes the block ends the cue; a harvest older than `harvest_lookback_hours` gives none; a voided load does not count; a carcass lot shows "1 day", never hours; a null target shows elapsed time with no color judgement; a passed target uses the warning tone.
- [ ] **Step 2: Implement.** Use `palm_harvest_entries.observed_at`, aquaculture harvest event time, `harvest_reports.observed_at` for corn and cocoa zones, and `cold_chain_lots.slaughtered_or_packed_on`.
- [ ] **Step 3: Show** the value per selected block on the truck-load form, on the web load list, and on dispatch cards whose lots have a harvest date. Harvests still queued on the phone count too.
- [ ] **Step 4: State the limit in the card:** palm loads are recorded per zone and are not linked to single harvest entries, so the label reads "Oldest harvest not yet loaded", not "Age of this load".
- [ ] **Step 5: Run** the listed tests. Expected: pass. Commit.

---

## After the last slice

- [ ] Run the full server, web, and phone suites, and list failures that already exist on `main` separately.
- [ ] Do one phone pass in airplane mode: sync, go offline, move the phone clock forward two days, and check that cues start and end correctly.
- [ ] Add `care.cues`, the four species traits, and the crop stage sheet to the `A1` expert sign-off item in §4.1.
- [ ] Check that the whole "Biological Care & Stage-Aware Cues" heading is gone from §4.3, including its two introduction paragraphs.

## Open questions for the owner

1. **Pregnancy checks:** the plan lets supervisors and vets record them. Should field operators also be allowed to? The default is no.
2. **Fasting windows:** trips store a day, not an hour, so the shortest reminder is a whole day. Is that enough? An hour-based window would need a departure time on trips.
