# F4–F7 Scientific Calculations & Irrigation Planner Implementation Plan

> **For agentic workers:** Execute each slice in its own dedicated branch and git worktree with an isolated scratch PostGIS container (`BUMI_PG_NAME`, `BUMI_PG_PORT`). Never touch dirty files from parallel sessions. Take the next free migration number on `main` at merge time. **One worktree/PR per slice — report after each slice and wait for owner approval before starting the next.**

**Date:** 28 December 2026  
**Status:** **Approved by owner on 28 December 2026.** Nothing built yet (`0 of 8` slices). Execute strictly in order: **Slice 1 → Slice 2 → Slice 3A → Slice 3B → Slice 4A → Slice 4B → Slice 5A → Slice 5B** (1 worktree/PR per slice; report and wait after each).  
**Specs & References:**
- [Scientific calculation layer design (`2026-12-18`)](../specs/2026-12-18-calculation-layer-design.md) (§2–§9)
- [Aquaculture phases 2–4 plan (`2026-12-27`)](2026-12-27-aquaculture-next-phases.md) (Task 2 absorbed by Slice 2 below)
- [Garden & hydroponics design (`063`)](../specs/2026-12-26-h2-garden-hydroponics-design.md)
- [Post-production design (`065`–`067`)](../specs/2026-12-26-h4-post-production-design.md)
- [Budgets & margin design (`064`)](../specs/2026-12-26-h2-budgets-margin-design.md)
- [Biogas & manure plan (`040`)](2026-12-26-biogas-and-manure.md) and [`flora.npk@1` plan (`032`, `047`)](2026-12-26-flora-npk-phase4c.md)
- [about_project.md §4.7](../../../about_project.md#s-4-7)

---

## 1. Approved Owner Decisions & Guardrails (28 December 2026)

| # | Decision | Approved Rule |
|---|---|---|
| **D1** | **`flora.yield@1` vs `053` water v1 pin** | Strictly require `water_balance@2` (`tActMm` and `tPotMm` separated from soil evaporation `Ke`). Return `incomplete` (`missing: ["water_balance_v2_transpiration"]`) on days governed by `water_balance@1`. **No single-ET fallback.** |
| **D2** | **`aqua.water_quality@1` ammonia basis & Task 2 unification** | Both `tan_mg_l` and `nh3_max_mg_l` use the **nitrogen basis (`mg/L NH3-N`)**. Explicitly label all UI fields, DTOs, and Trace v2 units as `"mg/L TAN"` and `"mg/L NH3-N"`. Absorbs Aquaculture Phase 2 Task 2 (`WaterLimitAlerts`): also checks `temp_c`, `ph`, and `salinity_psu` bands, **skips `source = 'simulated'` readings**, and enforces the **24-hour freshness rule** for live alerts. |
| **D3** | **F6 Cold Chain module & scope gating** | Keep simple carcass and cold-lot entry open **without** requiring `post_production`, and **do NOT gate on `water_iot`** (currently idle). Gate `meat.carcass@1` and carcass lot entry by `livestock` module + `livestock` scope; gate cold-room specs, energy logs, cold-lot storage movements, and `cold.*@1` runs by existing `sensors` / `inventory` scopes (with manager-only cost masking on `cold.unit_cost@1` and carcass cost/kg). Link `pp_storage_units.cold_room_id` optionally when `post_production` is enabled. |
| **D4** | **Irrigation Planner auto-suggestion status** | Use dedicated `'suggested'` status (distinct from operator-created `'pending_approval'`). On recalculation replace, transition the old untouched `'suggested'` row to `'superseded'` **before** inserting the new `'suggested'` row, then link `superseded_by_plan_id` in the same transaction so `ux_irrigation_plans_live_suggestion` never collides. |
| **D5** | **Execution & PR cadence** | Build in exact order **Slice 1 → Slice 2 → Slice 3A → Slice 3B → Slice 4A → Slice 4B → Slice 5A → Slice 5B**, one isolated git worktree/PR per slice, reporting real test outputs after each slice and waiting for owner go-ahead. |

---

## 2. Architecture Overview & Slice Order

All calculation modules follow the platform invariants established in F0–F3:
1. **Pure calculation engine (`backend/.../engine/modules/**`):** Zero DB, clock, network, or randomness. Input resolvers load versioned parameters and provenance-tagged inputs, invoke `CalculationEngine`, and persist append-only `calculation_runs` + `calculation_results` + `run_input_refs` via `ModuleRunRecorder`.
2. **Trace v2:** Every step produces one numeric output with an explicit unit (`TraceStep`). Skipped steps record `outputValue: null` and `note: "skipped: <reason>"`.
3. **Zero-vs-missing integrity:** Blank or unrecorded required inputs yield `acceptance_status = 'incomplete'` (`is_latest_accepted = false`), rendered as `—` in Web and Mobile. Never coerce `NULL` to `0`, `NaN`, or `Infinity`; any zero denominator halts the step cleanly as `incomplete` / validation failure.
4. **Explicit fallbacks:** Any approved formula fallback (e.g., `RH_mean` instead of `RH_min`/`RH_max` in VPD, feedstock profile NPK instead of lab-tested manure lot NPK in compost) emits an explicit flag and sets `completeness.resultQuality = "estimated"`.
5. **Advisory-only & non-banking guardrails:** Zero actuator/pump/valve/aerator/chiller/dosing endpoints; `flora.disease@1` reports microclimate risk index only (never diagnoses plant disease); `cold.unit_cost@1` and `costing.batch@1` compute management cost and margin only (no banking, payment disbursement, or double-entry general ledger).
6. **Database & tenancy defense-in-depth:**
   - Every new parameter/spec table uses `forbid_mutation()` and includes `is_placeholder boolean not null generated always as (coalesce(notes, '') ~* '(placeholder|pending)') stored` (`053_january_safety.sql`).
   - Every migration creating a table enables RLS, grants read-only `select` to `authenticated` (`auth_has_farm_role` / `auth_has_org_role`), revokes `insert, update, delete` from `authenticated`, and ends with `call public.apply_api_policies();` (`082_api_role.sql`).

```mermaid
flowchart LR
    WB["water_balance@1/@2"] --> IP["Slice 1: Irrigation Planner\n(suggest / approve / reject / replace)"]
    WB2["water_balance@2\n(T_act, T_pot, HEAT_STRESS)"] --> FY["Slice 3A: flora.yield@1 (FAO-33)"]
    TEL["telemetry_features\n(temp, RH, leaf wetness, cold room)"] --> F4["Slice 3A: flora.gdd@1 / vpd@1 / disease@1"]
    HORT["063 hort_cycles +\nhort_nutrient_readings"] --> FH["Slice 3B: flora.hydro_solution@1"]
    AQUA["071 water_units + cohorts +\nwater_quality_readings (switch)"] --> F5["Slice 2: aqua.water_quality@1\n(Emerson NH3-N + full water limits)"]
    LOTS["057 trace_lots + cold_rooms +\nproduct_profile_versions"] --> F6["Slice 4A/4B: meat.carcass@1 +\ncold.heat_load / storage / unit_cost@1"]
    MAN["040 manure_lots +\n011/047 fertilizer_batches"] --> FC["Slice 5A: circular.compost@1"]
    FIN["064 farm_expenses / income /\ninv_ledger / crews / transfers"] --> CB["Slice 5B: costing.batch@1"]
    F6 --> CB
```

### Approved Slice & PR Order

Migration numbers `072`–`080` are reserved by the feeding and aquaculture plans, and `081`–`085` exist or are active. Slices below take the next free number (`086+`) at merge time.

| Order | Slice / Branch | Scope | Est. Migration | Depends On |
|---|---|---|---|---|
| **1** | `feat/calc-irrigation-planner` | **Irrigation Planner:** auto-suggest dry-zone plans (`status = 'suggested'`) from `water_balance`, approve, reject, replace (`superseded` lineage), Web + Mobile actions | `086_irrigation_planner.sql` | Existing `water_balance@1/@2`, `hydraulics.capacity@1` |
| **2** | `feat/calc-f5-aqua-wq` | **F5 Animals:** `aqua.water_quality@1` (Emerson unionized `mg/L NH3-N` from `mg/L TAN`, DO, temp/pH/salinity bands, biomass density, 24h freshness, skip `simulated`) behind `aquaculture` org switch | `087_aqua_water_quality_calc.sql` | `071_aquaculture_foundation.sql` (supersedes Aquaculture Phase 2 Task 2) |
| **3A** | `feat/calc-f4-flora-agronomy` | **F4 Crops (Part A):** `flora.gdd@1` (with forward day-by-day cascade), `flora.vpd@1`, `flora.disease@1`, `flora.yield@1` (strict `water_balance@2` FAO-33) + `crop_agronomy_param_versions` | `088_flora_agronomy_modules.sql` | `021` (`WaterBalanceV2Module`), `003` (`telemetry_features`) |
| **3B** | `feat/calc-f4-hydro-solution` | **F4 Crops (Part B):** `flora.hydro_solution@1` (EC@25°C compensation, Stock A/B top-up & constant-volume drain-and-replace dilution with `EC_source >= EC_target` guard, pH/DO/flush checks) on `hort_cycles` | `089_hydro_nutrient_solution.sql` | `063_garden_hydroponics.sql` |
| **4A** | `feat/calc-f6-carcass-lots` | **F6 Cold Chain (Part A):** `product_profile_versions` seed/scoping, simple carcass & cold-room lot movement ledger (`livestock` + `inventory`/`sensors` scopes), `meat.carcass@1` | `090_carcass_and_cold_lots.sql` | `002` (`product_profiles`), `018` (`cold_rooms`), `057` (`trace_lots`) |
| **4B** | `feat/calc-f6-cold-storage` | **F6 Cold Chain (Part B):** `cold_room_spec_versions`, `cold.heat_load@1`, `cold.storage@1` (MKT, defrost suppression, daily `SHRINK_ADJ`), `cold.unit_cost@1` | `091_cold_storage_physics.sql` | Slice 4A, `018` (`COLD_ROOM_SENSOR`), `064` (`FinanceService`) |
| **5A** | `feat/calc-f7-circular-compost` | **F7 Circular (Part A):** `circular.compost@1` on `fertilizer_batches` + `manure_lots` (feedstock NPK resolution, curing mass/N loss, C:N & QA checks) | `092_circular_compost_calc.sql` | `040` (`manure_lots`), `011`/`047` (`fertilizer_batches`, `flora.npk@1`) |
| **5B** | `feat/calc-f7-batch-costing` | **F7 Costing (Part B):** `costing.batch@1` across `batch`, `herd`, `lot`, `aqua_cohort` (`unit_cost`, `margin`, `NEGATIVE_MARGIN` alert) | `093_costing_batch_calc.sql` | `064` (`FinanceService`), Slice 4B (`cold.unit_cost@1`) |

---

## 3. Detailed Track Designs & Tasks

---

### Slice 1 — Irrigation Planner (`feat/calc-irrigation-planner`)

**Goal:** Automatically suggest an advisory irrigation plan (`status = 'suggested'`) whenever an accepted water balance snapshot shows a dry zone (`recommended_irrigation_mm > 0` and not in harvest cutoff), and support **approve**, **reject**, and **replace** alongside existing manual creation and cancel.

#### Existing State & Constraint Alignment
- `irrigation_plans` (`001`, `024`, `033`, `037`, `053`) already has `status in ('pending_approval', 'planned', 'cancelled', 'superseded')`, `approved_by/at`, `cancelled_by/at`, `cancel_reason`, `start_time`, `duration_min`, and `irrigation_plans_schedule_check`: `((start_time is null) = (duration_min is null) and (start_time is null or irrigation_line_id is not null))`.
- `ApiController` + `InputService` already implement `POST /irrigation-plans`, `POST /irrigation-plans/{planId}/approve`, and `POST /irrigation-plans/{planId}/cancel`.

#### Schema (`086_irrigation_planner.sql`)
1. Widen `irrigation_plans_status_check` to `('suggested', 'pending_approval', 'planned', 'rejected', 'cancelled', 'superseded')`.
2. Add columns to `irrigation_plans`:
   - `source text not null default 'manual' check (source in ('manual', 'system_suggested'))`
   - `source_snapshot_id uuid references water_balance_snapshots(id)`
   - `rejected_by uuid`, `rejected_at timestamptz`, `reject_reason text`
   - `superseded_by_plan_id uuid references irrigation_plans(id)`, `superseded_by uuid`, `superseded_at timestamptz`, `replace_reason text`
   - Completeness checks: `num_nonnulls(rejected_at, rejected_by, reject_reason) in (0, 3)` and `(status <> 'rejected' or rejected_at is not null)`.
   - Partial unique index `ux_irrigation_plans_live_suggestion on irrigation_plans (zone_id, plan_date) where status = 'suggested'` so a zone never accumulates duplicate active suggestions for the same date.
3. Add `guard_irrigation_plans()` trigger:
   - Forbids `DELETE`.
   - Keeps core facts (`farm_id`, `zone_id`, `irrigation_line_id`, `plan_date`, `planned_depth_mm`, `start_time`, `duration_min`, `source`, `source_snapshot_id`, `created_by`, `created_at`) immutable.
   - Permits only legal state transitions (`suggested -> planned | rejected | superseded`, `pending_approval -> planned | rejected | cancelled | superseded`, `planned -> cancelled | superseded`) plus the one-time linkage update setting `superseded_by_plan_id` from `NULL` to a non-null UUID on a `'superseded'` row within the superseding transaction.

#### Backend Logic (`IrrigationPlannerService` + `InputService`)
- **Suggestion hook:** Invoked after `RunService` stores an accepted `WaterBalanceSnapshot` for `calcDate >= farmToday.minusDays(1)`:
  - Target `planDate = calcDate.plusDays(1)` (matching `WaterBalanceV2Module` step 11 tomorrow-recommendation rule; skip if `planDate < farmToday`).
  - Lock `(zone_id, plan_date)` advisory lock inside the transaction.
  - If `recommendedIrrigationMm > 0` and not in harvest cutoff:
    - Skip if the zone already has a `planned` or `pending_approval` plan on `planDate`, or a `rejected` plan referencing the same `source_snapshot_id` (or rejected on `planDate` with `planned_depth_mm >= recommendedIrrigationMm`).
    - **Collision-free replacement order:** If an untouched `suggested` plan already exists on `(zone_id, plan_date)`:
      - If `planned_depth_mm` and default `irrigation_line_id` match, leave it untouched.
      - If changed by a late-data recalculation: **first** update the old `suggested` row to `status = 'superseded'` (`superseded_at = now`, `replace_reason = 'recalculated_water_balance'`) so `ux_irrigation_plans_live_suggestion` clears immediately; **second** insert the new `suggested` row (`newId`); **third** update `superseded_by_plan_id = newId` on the superseded row in the same transaction.
    - If `recommendedIrrigationMm == 0` (e.g., late rain cleared the deficit) and an untouched `suggested` plan exists on `planDate`, transition it to `superseded` (`replace_reason = 'deficit_cleared'`, `superseded_by_plan_id = null`).
    - **Schedule constraint compliance:** New `suggested` rows set `irrigation_line_id` to the zone's sole active line (or `null` when multiple lines exist), and leave `start_time = null, duration_min = null` so `irrigation_plans_schedule_check` holds; `IrrigationPlanDto` includes `candidateLines: [{lineId, code, flowLMin, estimatedDurationMin}]` computed from `zone_irrigation_lines` + efficiency $\eta$.
- **Transitions (`SUPERVISOR`, `water` scope):**
  - `POST /api/v1/farms/{farmId}/irrigation-plans/{planId}/approve`: transitions `suggested | pending_approval -> planned`, sets `approved_by/at`, enqueues `water_balance` (`lateData`) and `hydraulics.capacity@1` (for `planDate >= today`).
  - `POST /api/v1/farms/{farmId}/irrigation-plans/{planId}/reject` (`{reason}` required, non-blank): transitions `suggested | pending_approval -> rejected` (`rejected_by/at`, `reject_reason`). No capacity recalc needed because unapproved plans never entered `hydraulics.capacity`.
  - `POST /api/v1/farms/{farmId}/irrigation-plans/{planId}/replace` (`IrrigationPlanReplaceRequest`: new `irrigationLineId`, `planDate`, `plannedDepthMm`, `startTime`, `durationMin`, `note`, `reason` required): transitions the target (`suggested | pending_approval | planned`) to `superseded` **first**, inserts the replacement `planned` row (`approved_by = user`, `approved_at = now`), sets `superseded_by_plan_id = newId`, and enqueues `water_balance` + `hydraulics.capacity` across the union of old and new `plannedDays`.

#### Web & Mobile UI
- **Web (`IrrigationPlans.tsx`, `ZoneWorkspace.tsx`):** Status filter pills (`Suggested`, `Pending approval`, `Planned`, `History`), candidate line/duration badge on suggested rows, 1-click **Approve**, **Reject** modal (reason required), and **Replace** modal (pre-filled with suggested depth + candidate line duration calculator when `startTime` is entered).
- **Mobile (`mobile/lib/screens/` water/irrigation view):** Offline-safe list of suggested/pending/planned rows with supervisor Approve, Reject, and Replace actions queued with `Idempotency-Key`.

#### Verification
- Unit & DB tests (`IrrigationPlannerTest`, `ApiFlowTest`): dry snapshot creates `suggested` row; recalculation with changed depth supersedes old `suggested` row before inserting new `suggested` row without unique-index collision; late rain clears `suggested` row; rejected suggestion is not recreated on unchanged re-run; `approve` triggers `hydraulics.capacity@1`; `replace` links `superseded_by_plan_id` and recalculates capacity on both old and new dates; concurrent approve/reject/replace returns `409`; `ContractTest`, Vitest `IrrigationPlans.test.tsx`, `flutter test`.

---

### Slice 2 — F5 Animals: `aqua.water_quality@1` (`feat/calc-f5-aqua-wq`)

**Goal:** Deliver the versioned `aqua.water_quality@1` module (Emerson unionized ammonia on nitrogen basis `mg/L NH3-N` from `mg/L TAN`, dissolved oxygen, temperature/pH/salinity bands, and standing biomass density) behind the existing `aquaculture` organization module switch, superseding Aquaculture Phase 2 Task 2 (`WaterLimitAlerts`).

#### Unification with Aquaculture Phase 2 Task 2 (`2026-12-27-aquaculture-next-phases.md`)
- `071_aquaculture_foundation.sql` already added `org_module_configs.module_key = 'aquaculture'` (`false` by default), farm scope `aquaculture`, `water_units`, `aqua_cohorts`, `aqua_profile_versions` (`nh3_max_mg_l`, `do_min_mg_l`, `temp_min_c/max_c`, `ph_min/max`, `salinity_min/max_psu`, `max_stocking_density`, `stocking_unit`), and `water_quality_readings`.
- **Single calculation & alert path:** `aqua.water_quality@1` replaces `WaterLimitAlerts` from Aquaculture Phase 2 Task 2 so alerts are never raised twice. Triggered whenever a reading (`AquacultureService.addReading` or future Task 7 probe hour), cohort status change (`changeStatus`, `record` stocking/mortality/harvest/sampling), or cohort profile move (`AquaProfileService.moveCohort`) occurs, plus daily scheduled evaluation.

#### Schema (`087_aqua_water_quality_calc.sql`)
1. Add `tan_mg_l numeric check (tan_mg_l between 0 and 1000)` (Total Ammonia Nitrogen, `mg/L TAN`) to `water_quality_readings`, and update `ck_wqr_missing` to include `tan_mg_l` in `num_nonnulls(...)`. Both `tan_mg_l` and `nh3_mg_l` / `aqua_profile_versions.nh3_max_mg_l` are strictly on the **nitrogen basis (`mg/L TAN` and `mg/L NH3-N`)**.
2. Widen `subject_type` check constraints on `calculation_runs`, `calculation_results`, and `calc_jobs` to add `'water_unit'`, and widen `run_input_refs_ref_type_check` to add `'water_quality_reading'`, `'aqua_cohort'`, `'aqua_profile_version'`.
3. Add `notes text` and `is_placeholder` generated column on `aqua_profile_versions` if absent; seed `calc_config_versions` row for `aqua.water_quality` (`version = 1, module_version = 1`, `freshness_window_hours = 24`, `overcrowding_warn_ratio = 0.90`, `notes = 'PLACEHOLDER pending aquaculture veterinary review'`).
4. End with `call public.apply_api_policies();`.

#### Formula, Freshness & Pure Module (`AquaWaterQualityModule`, `aqua.water_quality@1`, subject `water_unit`)
1. **Simulated-source exclusion & 24-hour freshness rule:**
   - Readings with `source = 'simulated'` are **excluded** from live alert evaluation (matching Phase 2 Task 2 `simulatedReading_doesNotAlert`).
   - For each metric (`temp_c`, `do_mg_l`, `ph`, `salinity_psu`, and ammonia `tan_mg_l`/`nh3_mg_l`), resolve the newest `is_current = true` non-simulated reading within `[evalAt - 24h, evalAt]` that **has** that metric.
   - If a metric has no non-simulated reading within 24 hours (or a newer partial reading omitted that metric while an older >24h reading aged out), that metric's live evaluation is `stale/unmeasured`: **any currently open alert for that metric stays open** (stale silence never proves the water recovered), and no new breach alert is opened from >24h-old data (`lateOldBadReading_doesNotAlert`).
   - When the last live (`active` | `quarantined`) cohort in the `water_unit` closes/harvests, all open water-quality and density alerts for that unit resolve cleanly (`closingLastCohort_resolves`).
2. **Emerson unionized ammonia (`emerson_nh3`, all nitrogen-basis `mg/L TAN` → `mg/L NH3-N`):**
   $$\text{p}K_a = 0.09018 + \frac{2729.92}{T_c + 273.15}, \qquad f = \frac{1}{10^{\text{p}K_a - \text{pH}} + 1}, \qquad \text{NH}_3\text{-N} = \text{TAN} \times f$$
   - Trace v2 explicitly records units `"mg/L TAN"` on `TAN` input and `"mg/L NH3-N"` on `nh3_n` output and `nh3_max_n` threshold.
   - If `tan_mg_l` is present alongside `temp_c` and `ph` from the same reading timestamp, compute `nh3_mg_l` (`mg/L NH3-N`).
   - If `tan_mg_l` is present without simultaneous `temp_c` or `ph`, mark the ammonia step `incomplete` (missing `temp_c` / `ph`) — never pair `TAN` with another day's pH/temperature or a default.
   - If direct lab `nh3_mg_l` (`mg/L NH3-N`) was entered without `tan_mg_l`, evaluate direct `nh3_mg_l` (traced `direct_nh3_n`).
3. **Polyculture strictest-band envelope (Decision A3):** Across all live cohorts (`status in ('active', 'quarantined')`) in the `water_unit`, effective limits are `min(nh3_max_mg_l)`, `max(do_min_mg_l)`, `[max(temp_min_c), min(temp_max_c)]`, `[max(ph_min), min(ph_max)]`, `[max(salinity_min_psu), min(salinity_max_psu)]`. Values **equal** to a limit are within band (`valueEqualToLimit_isFine`). Unset (`null`) limits skip that metric check (`skipped: limit not set on profile`).
4. **Standing biomass density (`stocking_density`):** Sum live cohort standing biomass (`stocked + net growth from latest sample <= 30 days old − mortalities − partial harvests`) divided by `water_units.volume_m3` (or `area_m2` / `line_length_m` matching `stocking_unit`). Missing geometry or sample >30 days old skips density cleanly without blocking water-chemistry alerts.
5. **Flags & Alert Codes (`AlertLifecycle`, deduped per `{waterUnitId}:{code}` or `{waterUnitId}:AQUA_WATER_LIMIT:{metric}`):**
   - `TOXIC_AMMONIA_ALERT` (`CRITICAL`): `nh3_mg_l > effective_nh3_max_mg_l` (`mg/L NH3-N`).
   - `AERATOR_REQUIRED` (`CRITICAL` / `WARNING`, strictly advisory wording — never drives equipment): `do_mg_l < effective_do_min_mg_l`.
   - `AQUA_WATER_LIMIT` (`WARNING`, per metric `temp_c`, `ph`, `salinity_psu`, details `{waterUnitId, unitCode, metric, value, min, max, readingAt, cohortCodes}`): value strictly outside `[min, max]`.
   - `OVERCROWDING_WARN` (`WARNING`): standing density exceeds `max_stocking_density` (or `warn_ratio * max_stocking_density`).
6. **Switch enforcement:** Runs and routes execute only when `org_module_configs` has `aquaculture = true` and user holds `aquaculture` (or `all`) farm scope.

#### Web & Mobile UI
- Extend `AquaculturePanel.tsx` water-reading form, table, and trace drawer with explicit **`TAN (mg/L TAN)`** and **`Unionized Ammonia (mg/L NH3-N)`** labels, text + color out-of-band indicators across `temp_c`, `do_mg_l`, `ph`, `salinity_psu`, `nh3_mg_l`, and EN/ID alert labels in `en.ts`/`id.ts` and `app_en.arb`/`app_id.arb` (plus `tri_state_number_field.dart` support for optional `tanMgL`).

#### Verification
- Hand-calculated Emerson golden tests (`AquaWaterQualityGoldenTest` asserting exact `"mg/L TAN"` and `"mg/L NH3-N"` trace units) + all 11 Phase 2 Task 2 alert scenarios (`lowOxygen_opensOneAlert`, `secondLowReading_keepsOneAlert`, `goodReading_resolves`, `readingWithoutOxygen_keepsAlertOpen`, `valueEqualToLimit_isFine`, `noLimit_noAlert`, `lateOldBadReading_doesNotAlert`, `correctedReading_isJudgedByNewRevision`, `polyculture_usesStrictestBand`, `closingLastCohort_resolves`, `simulatedReading_doesNotAlert`, plus `temp`/`ph`/`salinity` breach & resolve and module-off `403`/skip).

---

### Slice 3 — F4 Crops (`feat/calc-f4-flora-agronomy` & `feat/calc-f4-hydro-solution`)

#### Slice 3A: Agronomy Modules (`flora.gdd@1`, `flora.vpd@1`, `flora.disease@1`, `flora.yield@1`)

##### Schema (`088_flora_agronomy_modules.sql`)
1. Create `crop_agronomy_param_versions` (effective-dated, append-only, `forbid_mutation()`, `is_placeholder` generated column, mirroring `crop_water_param_versions` in `021` so existing `batches` pinned to `crop_profile_version_id` need no rewrite):
   - `id uuid primary key`, `crop_profile_id uuid not null references crop_profiles(id)`, `effective_from date not null`, `params jsonb not null`, `notes text`, `created_at timestamptz`.
   - `params` structure:
     - `gdd`: `{"t_base_c": 10.0, "t_upper_c": 30.0, "stages": {"seedling": 150, "growing": 750, "harvest_ready": 1200}, "harvest_window_gdd": 1150}` (omitted on `OIL_PALM`, causing `flora.gdd@1` to skip cleanly as specified in §5.2).
     - `vpd`: `{"opt_min_kpa": 0.4, "opt_max_kpa": 1.6, "high_stress_kpa": 2.0, "fungal_low_kpa": 0.35, "fungal_rh_min_pct": 88}`.
     - `diseases`: `[{"code": "BLIGHT", "t_min_c": 12, "t_opt_c": 22, "t_max_c": 30, "wet_threshold_pct": 50, "wet_min_per_hour": 30, "window_hours": 48, "spray_advisory_index": 12.0, "high_risk_index": 20.0}]`.
     - `yield`: `{"ym_kg_ha": 9000, "ky_stages": {"seedling": 0.4, "growing": 1.25, "harvest_ready": 0.5}, "ky_season": 1.25, "heat_day_penalty_pct": 0.5, "heat_window_days": 14, "max_heat_penalty_pct": 25.0, "drop_warn_ratio": 0.85}`.
   - Seed placeholder rows for `CORN`, `NAPIER_GRASS`, and `OIL_PALM` (VPD/yield only, no GDD) with `notes = 'PLACEHOLDER pending agronomic review'`.
2. Widen `run_input_refs_ref_type_check` to include `'crop_agronomy_param_version'`, `'telemetry_feature'`, `'water_balance_snapshot'`, `'prior_result'`.
3. Register descriptors in `ModuleRegistry`, schedule nightly runs in `FieldModuleScheduler`, and wire cascades:
   - **Forward day-by-day GDD cascade (`GddCascade`, mirroring `NutrientCascade` on `flora.npk@1`):** Because cumulative GDD (`gddCum`) carries forward day by day from `batches.start_date`, any late or edited temperature input (`InputService.saveReading` changing `temp_max_c`/`temp_min_c`, or late `telemetry_features` `temp_c` daily aggregation on the batch's zone) enqueues `flora.gdd@1` for the affected active batch(es) on `originDate`, and `FloraGddService.beforeJob` / `afterJob` enqueues `periodDate.plusDays(1)` forward whenever `gddCum` or completeness changed, up to the latest calculated date (capped at `max_cascade_days`, raising `RECALC_WINDOW_EXCEEDED` beyond the cap).
   - Dependency cascades: `water_balance` → `flora.yield@1` (for active batches in that zone); `temp_c`/`rh_pct` → `flora.vpd@1`; hourly `leaf_wetness_pct`/`temp_c` → `flora.disease@1`.

##### Pure Modules & Exact Formulas
1. **`flora.gdd@1` (subject: `batch`, daily, stateful day-by-day carry):**
   - Resolves daily `T_max`, `T_min` from the batch zone's `field_readings` (or daily `telemetry_features` `temp_c` `max_value`/`min_value` when `field_readings` lacks `temp_min_c`).
   - Formula:
     $$\text{GDD}_{\text{day}} = \max\!\left(0,\; \frac{\min(T_{\max},\, T_{\text{upper}}) + T_{\min}}{2} - T_{\text{base}}\right)$$
   - Cumulates $\text{GDD}_{\text{cum}} = \text{GDD}_{\text{prior}} + \text{GDD}_{\text{day}}$ from `batches.start_date` (day 1 opens at `0.0`; any later day requires the previous day's accepted `flora.gdd@1` result, else marks `incomplete` so missing weather days are never silently treated as `0` GDD).
   - Flags: `STAGE_TRANSITION_DUE` (when $\text{GDD}_{\text{cum}}$ crosses next stage threshold above current `batches.stage`), `HARVEST_WINDOW_OPEN` ($\text{GDD}_{\text{cum}} \ge \text{harvest\_window\_gdd}$). Advisory only — never mutates `batches.stage` automatically.
2. **`flora.vpd@1` (subject: `zone`, daily):**
   - Saturation vapor pressure (FAO-56 eq. 11–12):
     $$e^\circ(T) = 0.6108 \exp\!\left(\frac{17.27\,T}{T + 237.3}\right)\text{ kPa}, \qquad e_s = \frac{e^\circ(T_{\max}) + e^\circ(T_{\min})}{2}$$
   - Actual vapor pressure (FAO-56 eq. 17 when daily telemetry `RH_max` and `RH_min` exist, else eq. 19 fallback with flag `VPD_RH_MEAN_FALLBACK` and `resultQuality = "estimated"`):
     $$e_a = \frac{e^\circ(T_{\min})\,\frac{\text{RH}_{\max}}{100} + e^\circ(T_{\max})\,\frac{\text{RH}_{\min}}{100}}{2} \quad\text{or}\quad e_a = e_s \cdot \frac{\text{RH}_{\text{mean}}}{100}, \qquad \text{VPD} = \max(0,\; e_s - e_a)$$
   - Flags: `HIGH_TRANSPIRATION_STRESS` ($\text{VPD} > \text{high\_stress\_kpa}$), `FUNGAL_HUMIDITY_RISK` ($\text{VPD} < \text{fungal\_low\_kpa}$ or $\text{RH}_{\text{mean}} \ge \text{fungal\_rh\_min\_pct}$).
3. **`flora.disease@1` (subject: `zone`, daily rolling window over hourly telemetry):**
   - Reads hourly `telemetry_features` (`leaf_wetness_pct` `time_above_min` / `mean_value` and `temp_c` `mean_value`) across `[period_end - window_hours, period_end)`. Requires minimum hourly completeness (`calc_config_versions`, default `0.80`), else `incomplete`.
   - Triangular temperature response $w(T) \in [0, 1]$ on wet hours:
     $$w(T) = \begin{cases} 0 & T \le T_{\min} \text{ or } T \ge T_{\max} \\ (T - T_{\min}) / (T_{\text{opt}} - T_{\min}) & T_{\min} < T \le T_{\text{opt}} \\ (T_{\max} - T) / (T_{\max} - T_{\text{opt}}) & T_{\text{opt}} < T < T_{\max} \end{cases}, \qquad I_{\text{risk}} = \sum_{h \in \text{wet}} w(T_h)$$
   - Flags: `SPRAY_ADVISORY` ($I_{\text{risk}} \ge \text{spray\_advisory\_index}$), `HIGH_BLIGHT_RISK` ($I_{\text{risk}} \ge \text{high\_risk\_index}$). Strictly non-diagnostic weather-suitability wording in EN/ID.
4. **`flora.yield@1` (subject: `batch`, daily, strict `water_balance@2` FAO-33 transpiration form — Decision D1):**
   - Reads accepted `water_balance@2` results (`tActMm`, `tPotMm`, `HEAT_STRESS`) across each stage window of the batch up to `calc_date`.
   - **Strict v2 requirement (Decision D1):** Any day governed by `water_balance@1` (such as under the `053_january_safety.sql` v1 pin) or missing an accepted v2 snapshot lacks separated transpiration (`tActMm`/`tPotMm`). `flora.yield@1` returns `incomplete` with `missing: ["water_balance_v2_transpiration"]` and **no single-ET fallback**.
   - Per stage $s$ with $\sum T_{\text{pot},s} > 0$:
     $$\frac{Y_{a,s}}{Y_m} = \max\!\left(0,\; 1 - K_{y,s}\left(1 - \frac{\sum T_{\text{act},s}}{\sum T_{\text{pot},s}}\right)\right), \qquad \frac{Y_a}{Y_m} = \left(\prod_s \frac{Y_{a,s}}{Y_m}\right) \cdot \left(1 - p_{\text{heat}}\right)$$
     where $p_{\text{heat}} = \min(\text{max\_heat\_penalty},\; n_{\text{heat,rolling}} \times \text{heat\_day\_penalty})$. Outputs `relativeYieldRatio`, `forecastYieldKgHa`, `forecastTotalYieldKg` (`area_ha * forecastYieldKgHa`).
   - Flag: `YIELD_FORECAST_DROP` when $Y_a / Y_m < \text{drop\_warn\_ratio}$.

---

#### Slice 3B: Hydroponic Nutrient Solution (`flora.hydro_solution@1`)

##### Integration with H2 Slice 7 (`063_garden_hydroponics.sql`)
- Reuses `growing_medium_profiles` / `growing_medium_profile_versions`, `hort_cycles`, and append-only `hort_nutrient_readings` (`ec_ms_cm`, `ph`, `water_temp_c`, `do_mg_l`, `solution_volume_l`, `reservoir_action`). Zero duplicate cycle or reading tables.

##### Schema (`089_hydro_nutrient_solution.sql`)
1. Add optional reservoir & source-water fields on `hort_cycles`:
   - `reservoir_capacity_l numeric(10,2) check (reservoir_capacity_l > 0)`
   - `source_water_ec_ms_cm numeric(6,3) check (source_water_ec_ms_cm >= 0)` (nullable; unknown stays `null`, never assumed `0`)
   - `flush_interval_days int check (flush_interval_days between 1 and 90)`
2. Seed `growing_medium_profile_versions` v2 (or `calc_config_versions` `flora.hydro_solution@1`) with concentrate dosing coefficients: `ab_ml_per_l_per_ms_cm` (mL each of Stock A and Stock B per litre per $1.0\text{ mS/cm}$ EC rise), `temp_comp_alpha_per_c` (`0.02`), `do_min_mg_l` (`5.0`), `max_ec_drift_before_flush_pct`, marked `PLACEHOLDER pending hydroponic agronomic review`.
3. Widen `subject_type` on `calculation_runs`, `calculation_results`, `calc_jobs` to include `'hort_cycle'`, and `run_input_refs` to include `'hort_cycle'`, `'hort_nutrient_reading'`, `'growing_medium_profile_version'`.

##### Pure Module (`FloraHydroSolutionModule`, `flora.hydro_solution@1`, subject `hort_cycle`)
1. **Temperature-compensated EC (`ec_25c`):** If reading is uncompensated raw EC and `water_temp_c` is provided (configurable flag `ec_already_compensated`, default `true` on modern meters, `false` when raw probe):
   $$\text{EC}_{25} = \frac{\text{EC}_{\text{raw}}}{1 + \alpha (T_w - 25)}$$
2. **Advisory Dosing & Constant-Volume Drain-and-Replace Dilution Math (`dosing_advice`):** Given target midpoint $\text{EC}_{\text{target}} = (\text{EC}_{\min} + \text{EC}_{\max})/2$ and active reservoir volume $V_L$ (`solution_volume_l` or `reservoir_capacity_l`):
   - **Below `target_ec_min` (concentrate Stock A/B top-up):** $\Delta \text{EC} = \text{EC}_{\text{target}} - \text{EC}$, advisory Stock A mL = Stock B mL $= \Delta \text{EC} \times V_L \times k_{AB}$ (if $V_L$ or $k_{AB}$ missing → dosing step skipped with `skipped: missing reservoir volume or stock A/B factor`, band check still runs). UI & trace explicitly state: add Stock A and Stock B separately into circulating water; never mix concentrates neat.
   - **Above `target_ec_max` (drain-and-replace at constant reservoir volume $V_L$):** Explicitly labeled in Trace v2, DTOs, and EN/ID UI as **drain $V_{\text{replace}}$ L of reservoir solution and refill with $V_{\text{replace}}$ L of source water (constant volume $V_L$)**:
     $$V_{\text{replace}} = V_L \cdot \frac{\text{EC} - \text{EC}_{\text{target}}}{\text{EC} - \text{EC}_{\text{source}}}$$
     - **Missing / invalid source-water guards:**
       - If $V_L$ or $\text{EC}_{\text{source}}$ (`source_water_ec_ms_cm`) is `null`, skip step with `note: "skipped: missing reservoir volume or source_water_ec_ms_cm"`.
       - **High source-EC guard:** If $\text{EC}_{\text{source}} \ge \text{EC}_{\text{target}}$ (which also prevents $\text{EC} \le \text{EC}_{\text{source}}$ zero/negative denominator), skip dilution calculation (`outputValue: null`, `note: "skipped: source water EC >= target EC; dilution with this water source cannot reach target EC"`) and emit flag `HYDRO_SOURCE_WATER_EC_TOO_HIGH`.
   - **pH band check & DO saturation check:** Compares `ph` against `[target_ph_min, target_ph_max]` (advisory pH-up / pH-down direction only; no acid volume guessed without alkalinity titration) and `do_mg_l` against temperature-dependent oxygen solubility & minimum DO limit.
   - **Reservoir flush schedule:** Days since last `reservoir_action in ('replace', 'flush')` against `flush_interval_days`.
3. **Flags:** `HYDRO_EC_LOW`, `HYDRO_EC_HIGH`, `HYDRO_SOURCE_WATER_EC_TOO_HIGH`, `HYDRO_PH_OUT_OF_BAND`, `HYDRO_SOLUTION_WARM`, `HYDRO_DO_LOW`, `HYDRO_RESERVOIR_FLUSH_DUE`.

##### Web & Mobile UI (Slices 3A & 3B)
- **Web:** `ZoneAgronomyCard.tsx` (VPD, disease risk window, GDD progress bar & FAO-33 yield forecast on `ZoneWorkspace.tsx` / `CropsPage`), plus constant-volume drain-and-replace / Stock A+B advisory card & trace drawer inside `HorticultureSection.tsx`.
- **Mobile:** Alert & enum translations in `app_en.arb`/`app_id.arb`, plus hydroponic nutrient reading & advisory card on mobile Crops/Garden view.

---

### Slice 4 — F6 Cold Chain (`feat/calc-f6-carcass-lots` & `feat/calc-f6-cold-storage`)

**Goal:** Activate `product_profiles`, add versioned cold-room physics specs and a simple lot/movement entry form **without** requiring `post_production` or `water_iot` (Decision D3), and implement `meat.carcass@1`, `cold.heat_load@1`, `cold.storage@1`, and `cold.unit_cost@1`.

#### Module & Scope Gating (Decision D3)
- **No `post_production` or `water_iot` gate:**
  - Carcass lot entry and `meat.carcass@1` routes require `org_module_configs` **`livestock = true`** and farm scope **`livestock`** (or `all`).
  - Cold-room physics specs, energy logs, cold-room storage lot entry (`CHILL_IN` / `DISPATCH_OUT` / `RETURN_IN`), and `cold.heat_load@1` / `cold.storage@1` routes require farm scope **`inventory`** or **`sensors`** (or `all`), with `inventory` module enabled for lot ledger writes.
  - `cold.unit_cost@1` and carcass cost/kg fields are masked to `null` for callers below `MANAGER` (matching `064` & `065` cost visibility).
  - When `post_production` is enabled, `pp_storage_units.cold_room_id` (`065`) links cleanly to the same `cold_rooms` asset without duplicating rooms or sensors.

#### Slice 4A: Product Profiles, Simple Lot Entry & `meat.carcass@1`

##### Schema (`090_carcass_and_cold_lots.sql`)
1. Extend `product_profiles` (`organization_id uuid references organizations(id)` nullable for global starter templates vs org copies) and `product_profile_versions` (`effective_from date not null default '1970-01-01'`, `is_placeholder` generated column). Seed global placeholder templates (`BEEF_CARCASS`, `GOAT_SHEEP_CARCASS`, `POULTRY_CARCASS`, `CHILLED_MILK`, `FRESH_PRODUCE`) with `PLACEHOLDER pending veterinary and refrigeration review`.
2. Create `cold_chain_lots` (1:1 backed by `trace_lots.id`, simple entry for carcass/chilled lots):
   - `id uuid primary key` (client idempotent UUID), `farm_id`, `trace_lot_id uuid not null unique references trace_lots(id)`, `product_profile_version_id uuid not null references product_profile_versions(id)`, `source_group_id uuid`, `source_animal_id uuid`, `slaughtered_or_packed_on date not null`, `head_count int`, `live_weight_kg numeric(14,3)`, `entry_temp_c numeric(5,2)`, `notes text`, `created_by uuid`, `created_at timestamptz`.
3. Create append-only `cold_lot_movements` (`forbid_mutation()`):
   - `id uuid primary key`, `farm_id`, `lot_id uuid not null`, `cold_room_id uuid`, `movement_type text not null check (movement_type in ('PROCESS_OUT', 'CHILL_IN', 'SHRINK_ADJ', 'DISPATCH_OUT', 'RETURN_IN', 'REVERSAL'))`, `moved_at timestamptz not null`, `calc_date date`, `quantity_kg numeric(14,3) not null`, `cut_breakdown jsonb` (optional actual `hcw_kg`, `ccw_kg`, `saleable_kg`, `bone_kg`, `trim_kg`, `offal_kg` on `PROCESS_OUT`; optional `buyer_accepted_kg` on `DISPATCH_OUT`), `entry_temp_c numeric(5,2)`, `reverses_movement_id uuid`, `source_run_id uuid references calculation_runs(id)`, `recorded_by uuid` (nullable only when `movement_type = 'SHRINK_ADJ'` and `source_run_id is not null`), `reason text`.
   - Unique index `ux_cold_shrink_per_day on cold_lot_movements (lot_id, calc_date) where movement_type = 'SHRINK_ADJ' and reverses_movement_id is null` — guarantees idempotent 1 daily shrink posting per lot.

##### Pure Module (`MeatCarcassModule`, `meat.carcass@1`, subject `lot`)
- $\text{LW}_{\text{shrunk}} = \text{LW} \cdot (1 - s_{\text{live}})$
- $\text{HCW}_{\text{pred}} = \text{LW}_{\text{shrunk}} \cdot d_{\text{shrunk}}$ (`dressing_pct_of_shrunk_lw`)
- $\text{CCW}_{\text{pred}} = \text{HCW}_{\text{pred}} \cdot (1 - s_{\text{cooler}})$
- Predicted lines: $\text{Saleable} = \text{CCW} \cdot y_{\text{saleable}}$, $\text{Bone} = \text{CCW} \cdot y_{\text{bone}}$, $\text{Trim} = \text{CCW} \cdot y_{\text{trim}}$, $\text{Offal} = \text{LW}_{\text{shrunk}} \cdot y_{\text{offal}}$.
- Mass balance check (on profile parameters and on actual weighed `PROCESS_OUT` `cut_breakdown` lines when entered): $|\text{CCW} - (\text{Saleable} + \text{Bone} + \text{Trim})| \le \text{mass\_tolerance\_kg}$, else flag `MASS_BALANCE_MISMATCH`.
- Three-way comparison: `predicted` vs `actual` (`PROCESS_OUT`) vs `accepted` (`DISPATCH_OUT.buyer_accepted_kg`).
- Cost per kg HCW and CCW from linked direct expenses / stock / herd transfer postings (null/`incomplete` when cost postings are incomplete; masked to `null` for non-managers).

---

#### Slice 4B: Cold Room Specs & `cold.heat_load@1`, `cold.storage@1`, `cold.unit_cost@1`

##### Schema (`091_cold_storage_physics.sql`)
1. Create effective-dated, append-only `cold_room_spec_versions` (`forbid_mutation()`, `is_placeholder` generated column):
   - `cold_room_id`, `farm_id`, `effective_from`, `volume_m3`, `surfaces jsonb` (`[{surface, u_w_m2_k, area_m2}]`), `design_temp_c`, `design_rh_pct`, `installed_capacity_w`, `compressor_run_time_h` (`check between 1 and 24`), `ach_per_day`, `equip_load_w`, `pulldown_hours`, `defrost_windows jsonb` (`[{start_time, duration_min}]`), `defrost_heat_kwh_day`, `notes`.
2. Create effective-dated, append-only `cold_room_rate_versions` (`forbid_mutation()`):
   - `cold_room_id`, `farm_id`, `effective_from`, `tariff_per_kwh`, `maintenance_per_day`, `labor_per_day`, `currency` (`'IDR'`).
3. Create append-only `cold_room_energy_logs` (manual daily `kwh` meter reading fallback when no IoT `kWh` channel is attached to the cold room).

##### Pure Modules
1. **`cold.heat_load@1` (subject: `cold_room`, daily + on spec/lot-entry change):**
   - All instantaneous heat loads in **W**:
     - Transmission: $Q_{\text{trans}} = \sum_i U_i A_i (T_{\text{out}} - T_{\text{room}})$
     - Infiltration (psychrometric moist-air enthalpy $h(T, \text{RH})$ in $\text{kJ/kg}$, multiplied by $1000$ to $\text{J/kg}$):
       $$Q_{\text{inf}} = \frac{\text{ACH}_{\text{day}} \cdot V \cdot \rho_{\text{air}} \cdot \max(0,\; h_{\text{out}} - h_{\text{room}}) \cdot 1000}{86400}\text{ W}$$
     - Product pull-down over entered lots (`CHILL_IN` / `PROCESS_OUT` on that day): sensible above/below freezing + latent freezing load $m L_f$ when $T_{\text{room}} < T_{\text{freeze}} < T_{\text{entry}}$, converted to peak W over `pulldown_hours` and daily kWh.
     - Internal equipment/occupancy: $Q_{\text{equip}}\text{ (W)}$.
   - **Two capacity checks:**
     - Daily: $Q_{\text{daily,kWh}} = \frac{(Q_{\text{trans}} + Q_{\text{inf}} + Q_{\text{equip}})\cdot 24}{1000} + Q_{\text{product,day,kWh}} + Q_{\text{defrost,kWh}}$, $\text{Required\_W} = \frac{Q_{\text{daily,kWh}} \cdot 1000}{t_{\text{run,h}}} > \text{Installed\_W} \Rightarrow$ `REFRIGERATION_CAPACITY_SHORT`.
     - Peak pull-down: $Q_{\text{product,peak}} + Q_{\text{trans}} + Q_{\text{inf}} + Q_{\text{equip}} > \text{Installed\_W} \Rightarrow$ `PULLDOWN_CAPACITY_SHORT`.
2. **`cold.storage@1` (subject: `cold_room`, daily across hourly `COLD_ROOM_SENSOR` telemetry + active lots):**
   - **Mean Kinetic Temperature (MKT):** Over hourly temperatures $T_1,\dots,T_n$ in Kelvin ($T_K = T_C + 273.15$, $\Delta H = 83.144\text{ kJ/mol}$, $R = 0.0083144626\text{ kJ/(mol}\cdot\text{K)}$):
     $$T_{\text{MKT,K}} = \frac{\Delta H / R}{-\ln\!\left(\frac{1}{n}\sum_{i=1}^n \exp\!\left(-\frac{\Delta H}{R\,T_{K,i}}\right)\right)}, \qquad T_{\text{MKT,C}} = T_{\text{MKT,K}} - 273.15$$
   - **Defrost window suppression:** Excursion hours falling inside `cold_room_spec_versions.defrost_windows` set flag `DEFROST_CYCLE_NORMAL` and suppress `TEMP_OUT_OF_BAND`; excursions outside defrost windows raise `TEMP_OUT_OF_BAND`.
   - Additional flags: `HUMIDITY_LOW_SHRINK_RISK` ($\text{RH} < \text{rh\_min\_pct}$), `DOOR_OPEN_SPIKE` (`door_open` `time_above_min` > limit), `HOLD_AGING_WARN` (days in cold room approaching `max_hold_days`), `TELEMETRY_STALE`.
   - **No-double-shrink compounding ledger rule:** For each lot held in the room **strictly after** its `PROCESS_OUT` / `CHILL_IN` entry date, compute $\text{shrink\_kg} = \text{balance\_open\_day} \times s_{\text{daily}}$; `ModuleRunRecorder.after` posts one idempotent `SHRINK_ADJ` (`-shrink_kg`) on `(lot_id, calc_date)`. Re-runs with unchanged balance hit the idempotent guard cleanly.
3. **`cold.unit_cost@1` (subject: `cold_room`, daily, mass-day allocation):**
   - $C_{\text{day}} = \text{kWh}_{\text{room}} \cdot \text{tariff} + C_{\text{maint,day}} + C_{\text{labor,day}}$.
   - Allocated across active lots by opening mass share: $C_{\text{lot,day}} = C_{\text{day}} \cdot \frac{m_{\text{lot,open}}}{\sum_j m_{j,\text{open}}}$, plus `costPerKgDay` and cumulative cold cost per lot. If room is empty ($\sum m = 0$), outputs room fixed cost with `lotAllocations: []` (no divide-by-zero). If `kWh` or `tariff` is missing, `incomplete`.

##### Web & Mobile UI
- **Web:** `ColdChainPanel.tsx` (accessible without `post_production` via Livestock / Storage & Sensors navigation) with tabs: *Carcass & Cold Lots* (simple entry + 3-way yield table), *Cold Room Physics & MKT* (heat load breakdown, MKT, defrost badge, shrink ledger, manager-gated mass-day unit cost), and *Specs & Product Profiles* (with placeholder badges).
- **Mobile:** Cold-room energy log / simple lot movement entry + EN/ID alert labels.

---

### Slice 5 — F7 Circular & Cost (`feat/calc-f7-circular-compost` & `feat/calc-f7-batch-costing`)

#### Slice 5A: `circular.compost@1`

##### Alignment with Biogas/Manure (`040`) & `flora.npk@1` (`032`, `047`)
- `040_manure_and_biogas.sql` tracks `manure_lots` (`n_pct`, `p_pct`, `k_pct` nullable) drawn into `fertilizer_batches` via `fertilizer_bom_lines.source_trace_lot_id`.
- Today, `FertilizerBatchService` coerces blank `nPct`/`pPct`/`kPct` on a BOM line to `0` (`nz(l.nPct())`).
- Meanwhile, `FloraNpkService` (`047`) already reads `fertilizer_nutrient_credits` posted when an approved batch transfers to a block, and splits elemental N/P/K by zone area into `FloraNpkModule`'s organic and mineral pools.
- **Boundary rule (no double-counting in `flora.npk@1`):** `circular.compost@1` runs on `subject_type = 'fertilizer_batch'` to calculate the **scientific compost nutrient & curing balance** of a batch from its `manure_lots`/feedstocks and `fertilizer_qa_logs` without posting a second nutrient credit to zones. Instead, its accepted elemental N/P/K output advises (and can be confirmed onto) the batch before disposition/transfer to blocks.

##### Schema & Pure Module (`CircularCompostModule`, `circular.compost@1`, subject `fertilizer_batch`)
1. Migration `092_circular_compost_calc.sql`: widen `subject_type` to include `'fertilizer_batch'`, widen `run_input_refs` to include `'fertilizer_batch'`, `'manure_lot'`, `'fertilizer_qa_log'`, and seed `calc_config_versions` for `circular.compost@1` (species manure feedstock placeholder NPK & C:N profiles, curing volatilization N-loss fraction, thermophilic target $\ge 55\,^\circ\text{C}$ for $\ge 3$ logged QA days, target C:N `[15, 35]`).
2. **Steps:**
   - Resolve each BOM line's dry/wet mass and N, P, K (`element` vs `oxide` converted via `NutrientUnitConverter`):
     - Measured lot/line NPK → `measured`.
     - Unmeasured `manure_lot` linked to a pen/species with configured feedstock placeholder → `estimated` + flag `MANURE_NUTRIENT_ESTIMATED`.
     - Unmeasured line with no feedstock profile → `incomplete` (never silently `0`).
   - Compute composting curing N loss vs conserved P and K, cured concentration (`est_n_pct`, `est_p_pct`, `est_k_pct` elemental), blended C:N ratio (when carbon/bulking lines have C:N), and thermophilic QA readiness check across `fertilizer_qa_logs`.
   - When transferred to a block/zone, trace `n_organic_applied_kg` and `n_org_after_field_loss_kg` matching `fertilizer_policy_versions` so `circular.compost@1` and `flora.npk@1` agree to 4 decimal places.
   - Flags: `COMPOST_CN_IMBALANCE`, `COMPOST_THERMOPHILIC_SHORT`, `MANURE_NUTRIENT_ESTIMATED`.

---

#### Slice 5B: `costing.batch@1`

##### Alignment with Budgets & Margin (`064_budgets_margin.sql`)
- `FinanceService` (`064`) already aggregates direct stock issues (`inv_ledger`), crew earnings (`CrewService`), equipment logs (`equipment_logs`, excluding `inv_ledger_id`-linked rows to prevent double-counting), internal transfers (`current_internal_transfers`), direct expenses (`current_farm_expenses`), overhead allocation (`finance_allocation_policies`), and income (`current_farm_income`) over an arbitrary date window.
- `costing.batch@1` wraps this into a **deterministic, traceable Calculation Engine module** per production unit lifecycle (`subject_type in ('batch', 'herd', 'lot', 'aqua_cohort')`), adds cold-chain holding cost from `cold.unit_cost@1` (Slice 4B), persists immutable `calculation_results` with full v2 trace, and drives the `NEGATIVE_MARGIN` alert through `AlertLifecycle`.

##### Schema & Pure Module (`CostingBatchModule`, `costing.batch@1`)
1. Migration `093_costing_batch_calc.sql`: ensure `subject_type` includes `'aqua_cohort'` (if `080` not yet merged), widen `run_input_refs` to include `'farm_expense'`, `'farm_income'`, `'internal_transfer'`, `'inv_ledger'`, `'finance_allocation_policy'`, and seed `calc_config_versions` for `costing.batch@1`.
2. **Formula & Invariants:**
   - Extract shared pure-data cost resolver (`BatchCostInputResolver`) used by both `FinanceService` and `CostingBatchService` so numbers never diverge.
   - Total cost:
     $$C_{\text{total}} = C_{\text{stock}} + C_{\text{labor}} + C_{\text{equip}} + C_{\text{transfers}} + C_{\text{cold}} + C_{\text{direct\_exp}} + C_{\text{overhead}}$$
   - If **any** contributing record has `null` cost (e.g., unpriced stock issue, crew attendance without pay rate, unpriced cold-room kWh), `CostingBatchModule` marks the run `incomplete` with `completeness.missing` listing exact `missingReasons` — never treating missing cost as `0`.
   - Unit cost:
     $$c_{\text{unit}} = \frac{C_{\text{total}}}{Q_{\text{output,kg}}}$$
     If $Q_{\text{output,kg}} = 0$ or `null` (pre-harvest batch/herd), `unit_cost` step is traced as `skipped: no harvested output_kg yet` (no division by zero), while accumulated cost-to-date is still reported.
   - Margin (when revenue postings exist on `current_farm_income` or settled commerce invoices linked to the batch/herd/lot):
     $$M = R - C_{\text{total}}, \qquad M_{\%} = \frac{M}{R} \times 100$$
   - Flag & Alert (`MANAGER` visibility only, matching `064` cost masking): `NEGATIVE_MARGIN` (`WARNING`) when $R > 0$ (or batch/lot is closed/dispatched) and $M < 0$. Auto-resolves only on an accepted run with $M \ge 0$.

##### Web & Mobile UI (Slices 5A & 5B)
- **Web:** Compost nutrient & QA calculation trace card on `FertilizerPanel.tsx`; traceable *Unit Cost & Margin* drawer on `FinancePanel.tsx`, `CropsPage`, `Livestock`, and `ColdChainPanel` (cost numbers masked to `null` / hidden for non-managers).
- **Mobile:** Manager-scoped `NEGATIVE_MARGIN` and supervisor-scoped `COMPOST_*` EN/ID alert labels in `app_en.arb`/`app_id.arb`.

---

## 4. Verification Matrix (Required Before Merging Each Slice)

Every slice must run and report real outputs against an isolated scratch PostGIS container:

1. **Pure Engine Golden & Property Tests (`mvn test -Dtest='*GoldenTest,*ModuleTest'`):**
   - Hand-calculated reference fixtures with stated tolerances:
     - FAO-56 eq. 11–19 (`flora.vpd@1`), GDD Method 2 + forward cascade (`flora.gdd@1`), triangular wet-hour integral (`flora.disease@1`), strict-v2 FAO-33 multiplicative stages (`flora.yield@1`), EC@25°C & constant-volume drain-and-replace dilution with `EC_source >= EC_target` guard (`flora.hydro_solution@1`).
     - Emerson (1975) ammonia ionization in `mg/L NH3-N` + 24h freshness + skip-`simulated` (`aqua.water_quality@1`).
     - Shrunk-LW carcass balance (`meat.carcass@1`), psychrometric enthalpy infiltration & daily/peak W (`cold.heat_load@1`), Haynes Mean Kinetic Temperature & compounding shrink (`cold.storage@1`), mass-day cost share (`cold.unit_cost@1`).
     - Compost elemental mass conservation (`circular.compost@1`) and unit-cost/margin completeness (`costing.batch@1`).
   - Property/edge assertions on **every** module: missing required input → `incomplete` (`is_latest_accepted = false`); missing optional input → step `skipped:`; zero denominator → no `NaN`/`Infinity` anywhere in `outputs` or `calculation_trace_json`; identical inputs → byte-identical trace; unchanged cascade re-run → idempotent.
2. **Database, RLS & API Integration Tests:**
   - Scratch PostGIS migration run from `001` through the new migration + `ApiRoleSchemaTest` (`bumi_api` / `apply_api_policies()`).
   - Cross-farm / cross-org `403`, module-switch-off `403` (`aquaculture`, `horticulture_hydroponics`, `livestock`), role & scope enforcement (`water`, `crop`, `livestock`, `aquaculture`, `inventory`, `sensors`, manager-only cost masking), `Idempotency-Key` replay & `409` conflict.
   - `ContractTest` + `OpenApiTest` (`BUMI_WRITE_API_DOCS=1` regeneration of `docs/api/openapi.json`).
3. **Frontend & Mobile Verification:**
   - Web: `cd frontend && npx tsc --noEmit && npm test && npm run build` (including new component tests and 100% `en.ts`/`id.ts` key parity).
   - Mobile: `cd mobile && flutter gen-l10n && flutter analyze && flutter test` (including `l10n_parity_test.dart` and `alerts_look_test.dart`).
4. **Documentation (`about_project.md`):**
   - Upon completing each slice, add a detailed technical explanation in `about_project.md §2` and remove the completed bullet from `§4.7` (keeping edits surgical).
