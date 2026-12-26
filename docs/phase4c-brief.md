# Phase 4C brief

> Migration number: `043_flora_npk_balance.sql` (user, 2026-12-26: fill the numbering gap). This overrides the number written below.

Implement **Phase 4C (v2) — Circular Soil Nutrient Balance (`flora.npk@1` + Soil Test N/P/K & Mineral Application Inputs)** for **Bumi Agropastura** (Java 21 + Spring Boot + MyBatis-Plus, PostgreSQL 16 / Supabase with RLS, React + TypeScript Web, and Flutter Mobile i18n).

**Prerequisite:** Start from **`main` after Phase 4B is merged** (containing `FERTILIZER_CREDIT_POSTED` outbox support and `038`+ migrations). Check the highest migration number on `main` on the day you start and use the next free number (`046_flora_npk_balance.sql` or later).

### Non-Negotiable Guardrails
- **Advisory Only & Non-Diagnostic:** Zero fertigation/valve/actuator control endpoints. Nutrient deficit and leaching alerts are strictly operational advisories.
- **Canonical Elemental Basis (kg/ha):** All internal `flora.npk@1` math operates on **elemental N, P, and K in `kg/ha`**. Convert oxide inputs explicitly in pure Java ($\text{P} = \text{P}_2\text{O}_5 \times 0.4364$, $\text{K} = \text{K}_2\text{O} \times 0.8301$) and log both raw and converted values in **Trace v2**.
- **Forward-DAG Clarification:** `FERTILIZER_CREDIT_POSTED` is an **operational soil-input event** (delivering cured organic amendment to a block). Commercial sales/dispatches must never trigger `flora.npk@1`.
- **Append-Only & Zero-vs-Missing Integrity:** Never delete `soil_tests`, `zone_nutrient_applications`, `fertilizer_nutrient_credits`, `calculation_runs`, or `calculation_results`. Reuse existing `IdempotencyService.executeAtomic` instead of adding bespoke `idempotency_key` columns.
- **Pure Engine & Existing Plumbing:** Put all math in pure Java under `backend/.../engine/modules/flora/` (zero DB, clock, or network dependencies) emitting **Trace v2**. Reuse `ModuleRunRecorder` and `ModuleRunner`, AND wire `flora.npk` into day-to-day forward cascading (just like `water_balance`).
- **Placeholder Transparency:** All default N-loss, mineralization, $k_{\text{leach}}$, uptake, and deficit thresholds live in `calc_config_versions`, commented as **placeholder defaults pending agronomist review**. Document that P and K use direct availability (no separate organic P/K pool) in v1.
- **Defense-in-Depth Tenancy & Design System:** All APIs sit under `/api/v1/farms/{farmId}/...` gated by `FarmAccessGuard` + module `crop_plantation` + scope `crop` + role, with read-only RLS. Use `frontend/src/theme/colors.ts` tokens only, reuse `TraceDrawer` / `components/ui/`, and keep 100% EN/ID parity and `ContractTest` passing.

---

### Step 0: Mandatory Audit Confirmation (Before Editing)
1. Confirm you are branched from `main` with Phase 4B merged, and confirm the next free migration number in `supabase/migrations/`.
2. Verify exact schema/code symbols:
   - `soil_tests` (`sample_date`, `ec_e_ds_m`, `GET /api/v1/farms/{farmId}/zones/{zoneId}/soil-tests`) and `flora.salinity@1` query path.
   - `fertilizer_nutrient_credits` (`credit_date`, `block_id`, `n_kg`, `p_kg`, `k_kg`) and fertilizer BOM ingredient table.
   - `water_balance_snapshots` / `calculation_results` (`outputs` JSON keys `drainageMm` and closing water).
   - `crop_profiles` codes (`OIL_PALM`, `CORN`, `NAPIER_GRASS`) and exact stage names (`OIL_PALM` uses `mature`).
   - `CascadePlanner` / `CascadeService` (how `water_balance` queues `calcDate + 1`) and `IdempotencyService.executeAtomic`.
3. Summarize exact migration number and file-change plan before editing.

---

### 1. Database Migration (`supabase/migrations/0XX_flora_npk_balance.sql`) & Dev Seed
1. **Fertilizer BOM Ingredient Basis:**
   - Add `pk_basis text NOT NULL DEFAULT 'oxide' CHECK (pk_basis IN ('elemental', 'oxide'))` to the homemade fertilizer BOM ingredient table (backfilling existing rows to `'oxide'`).
   - Update homemade fertilizer credit calculation so oxide P/K ingredient percentages convert to elemental P ($\times 0.4364$) and K ($\times 0.8301$) when writing `fertilizer_nutrient_credits`.
2. **Deterministic Block-to-Zone Credit Split Table (`fertilizer_credit_zone_allocations`):**
   - Append-only table (`forbid_mutation()`, read-only RLS): `id` (uuid PK), `farm_id` (uuid FK), `credit_id` (uuid FK -> `fertilizer_nutrient_credits(id)`), `zone_id` (uuid FK -> `zones(id)`), `credit_date` (date NOT NULL), `allocation_fraction` (numeric NOT NULL), `allocated_n_kg` (numeric NOT NULL), `allocated_p_kg` (numeric NOT NULL), `allocated_k_kg` (numeric NOT NULL), `created_at` (timestamptz NOT NULL DEFAULT now()).
   - Unique `(credit_id, zone_id)`; index on `(zone_id, credit_date)`.
   - When an internal fertilizer transfer posts a credit on `credit_date`, compute and persist the zone split once using zones active on `credit_date` (proportional to `zone.area_m2`) so historical recalculations never drift if zones are later deactivated or added.
   - **Zero active zones rule:** If the block has no active zones on `credit_date`, insert no allocation rows and raise a `WARNING` farm alert `UNALLOCATED_FERTILIZER_CREDIT` (keyed by `creditId`, non-auto-closing) so the credit is never silently lost.
3. **Extend `soil_tests` for Optional N/P/K & Nullable EC:**
   - Drop `NOT NULL` on `soil_tests.ec_e_ds_m`.
   - Add nullable columns: `available_n_kg_ha`, `available_p_kg_ha`, `available_k_kg_ha`, `organic_n_kg_ha` (all `numeric CHECK (>= 0)`), `sample_depth_cm numeric CHECK (> 0)`, `bulk_density_g_cm3 numeric CHECK (> 0)`, `input_unit text CHECK (input_unit IN ('kg_ha', 'mg_kg'))`, `pk_basis text CHECK (pk_basis IN ('elemental', 'oxide'))`.
   - Add `CHECK` requiring at least one measurement (`ec_e_ds_m IS NOT NULL OR available_n_kg_ha IS NOT NULL OR available_p_kg_ha IS NOT NULL OR available_k_kg_ha IS NOT NULL`).
   - **Critical Salinity Fix:** Update `flora.salinity@1`'s soil-test lookup to filter `WHERE ec_e_ds_m IS NOT NULL` so an NPK-only soil test never hides the latest real EC reading.
4. **Append-Only `zone_nutrient_applications` Table (With Voiding):**
   - Columns: `id` (uuid PK), `farm_id` (uuid FK), `zone_id` (uuid FK), `applied_date` (date NOT NULL), `product_name` (text NOT NULL), `inventory_item_id` (uuid nullable FK -> `inv_items(id)`), `n_kg` (`>= 0`), `p_kg` (`>= 0`), `k_kg` (`>= 0`), `pk_basis` (`'elemental' | 'oxide'`), `elemental_n_kg_ha`, `elemental_p_kg_ha`, `elemental_k_kg_ha`, `source`, `quality`, `notes`, `is_voided boolean NOT NULL DEFAULT false`, `voided_at timestamptz`, `voided_by uuid`, `void_reason text`, `created_by uuid`, `created_at timestamptz NOT NULL DEFAULT now()`.
   - Guard trigger forbids `DELETE` and allows `UPDATE` **only** for `is_voided: false -> true` (setting `voided_at`, `voided_by`, `void_reason`), matching `irrigation_events`. Read-only RLS.
   - Index on `(zone_id, applied_date DESC) WHERE NOT is_voided`.
5. **Seeded Placeholder Config (`calc_config_versions` for `flora.npk@1`):**
   - Seed global (`organization_id IS NULL`, `effective_from = '1970-01-01'`) config using **exact uppercase crop codes and actual stage names** (`OIL_PALM` -> `mature`; `CORN` -> `seedling`, `growing`, `harvest_ready`; `NAPIER_GRASS` -> its actual stages; plus `DEFAULT` fallback):
     - `organic_n_loss_factor`: `0.25`, `organic_n_release_rate`: `0.005`
     - `organic_p_availability`: `0.80`, `organic_k_availability`: `0.90`
     - `k_leach`: `0.30`, `leach_warn_kg_ha`: `5.0`
     - `min_n_kg_ha`: `20.0`, `min_p_kg_ha`: `10.0`, `min_k_kg_ha`: `30.0`
     - `daily_uptake_kg_ha` per crop/stage for N, P, K (all clearly marked placeholder defaults).
6. **Dev Seed:** Add a baseline `soil_tests` row with N/P/K (and EC) on dev zones so `flora.npk@1` runs cleanly on scratch DB.

---

### 2. APIs (Reusing `IdempotencyService.executeAtomic`)
1. **Soil Tests (`POST /api/v1/farms/{farmId}/soil-tests`, `GET /api/v1/farms/{farmId}/zones/{zoneId}/soil-tests`):**
   - Accept optional `ecEDsM`, `availableN`, `availableP`, `availableK`, `organicN`, `sampleDate`, `inputUnit` (`kg_ha` | `mg_kg`), `pkBasis` (`elemental` | `oxide`), `sampleDepthCm`, `bulkDensityGCm3`.
   - Convert `mg_kg` -> `kg_ha` ($\text{mg/kg} \times \text{depth\_cm} \times \text{bulk\_density} \times 0.1$, requiring depth & bulk density) and `oxide` -> `elemental` in pure Java (`NutrientUnitConverter`).
   - If any N/P/K column is populated, enqueue `flora.npk` `late_data` starting at `sample_date` (if `sample_date` is older than `bumi.jobs.max-cascade-days` (60 days), raise `RECALC_WINDOW_EXCEEDED` and do not backfill >60 days).
2. **Zone Nutrient Applications (With Voiding):**
   - `POST /api/v1/farms/{farmId}/zones/{zoneId}/nutrient-applications` (`field_operator+`, `crop` scope, wrapped in `IdempotencyService.executeAtomic` when `Idempotency-Key` is provided): converts to elemental `kg/ha` via `zone.area_m2 / 10000.0`, persists, and enqueues `flora.npk` `late_data` at `applied_date`.
   - `POST /api/v1/farms/{farmId}/zones/{zoneId}/nutrient-applications/{id}/void` (`supervisor+`, `crop` scope, required non-blank `reason`): sets `is_voided = true` and enqueues `flora.npk` `late_data` at `applied_date` so typos can be corrected cleanly without mutating history.
   - `GET /api/v1/farms/{farmId}/zones/{zoneId}/nutrient-applications` (`field_operator+`, optional `?includeVoided=false`).
3. **Nutrient Balance Read API:**
   - `GET /api/v1/farms/{farmId}/zones/{zoneId}/nutrient-balance` (`field_operator+`): returns latest accepted `flora.npk@1` result including `runId` (for `TraceDrawer`), closing N/P/K, organic N pool (nullable if unknown), actual uptake vs. shortfall, leaching, and active flags.

---

### 3. Pure `FloraNpkModule` (`engine/modules/flora/FloraNpkModule.java`, `flora.npk@1`)
- **Subject:** `zone` (daily, Trace v2).
- **Anchor & Partial Soil-Test Rules (Per Nutrient):**
  - Compare the latest accepted `flora.npk@1` result before `calcDate` against the latest `soil_tests` row (`sample_date <= calcDate`) that has a non-null value for each nutrient **independently**: the **newest date** wins for each nutrient (if a `soil_tests` row has `sample_date == calcDate`, it re-anchors every nutrient it measured on that day; nutrients omitted on a partial lab test keep carrying forward from the prior accepted `flora.npk@1` result).
  - If any of the 3 required macronutrients (`N`, `P`, `K`) has neither a prior accepted closing value nor a soil-test baseline on or before `calcDate`, mark the run `incomplete` (`DATA_INCOMPLETE`) and evaluate no alert codes.
  - **Organic N (`n_organic`):** If a soil test on `calcDate` provides `organic_n_kg_ha`, anchor to it; otherwise carry forward the prior accepted `n_organic_close`. If neither exists, keep `n_organic` as **`null` (`unknown`)** in Trace v2 (mineralization = `0` until an organic-N test or circular credit arrives — never silently overwrite a prior organic-N pool with `0`).
- **Circular Credits (Direct P/K Availability, Organic Pool for N):**
  - Sum `fertilizer_credit_zone_allocations` for `(zone_id, credit_date = calcDate)` converted to `kg/ha`.
  - $N_{\text{org\_in}} = N_{\text{credit}} \times (1 - \text{organic\_n\_loss\_factor})$.
  - If `n_organic_open != null || N_org_in > 0`: $N_{\text{org\_pool}} = \text{coalesce}(N_{\text{org\_open}}, 0) + N_{\text{org\_in}}$, $N_{\text{released}} = N_{\text{org\_pool}} \times \text{organic\_n\_release\_rate}$, $N_{\text{org\_close}} = N_{\text{org\_pool}} - N_{\text{released}}$. Else `n_org_close = null`, `n_released = 0`.
  - $P_{\text{org\_in}} = P_{\text{credit}} \times \text{organic\_p\_availability}$, $K_{\text{org\_in}} = K_{\text{credit}} \times \text{organic\_k\_availability}$.
- **Mineral Inflows & Demand vs. Actual Uptake + Shortfall:**
  - Sum non-voided `zone_nutrient_applications` elemental `kg/ha` on `calcDate`.
  - Resolve crop/stage daily uptake demand (`demand_n`, `demand_p`, `demand_k`; `0` if fallow).
  - Compute available pools before uptake, then for each nutrient $X \in \{N, P, K\}$:
    - $\text{actual\_uptake}_X = \min(\text{available}_X,\; \text{demand}_X)$
    - $\text{uptake\_shortfall}_X = \max(0,\; \text{demand}_X - \text{available}_X)$
    - Record both `actual_uptake` and `uptake_shortfall` in outputs and Trace v2 so unmet crop demand is never hidden by clamping at `0`.
- **Nitrogen Leaching (Design-Doc Bounded Formula):**
  - Read `drainageMm` and closing water (`closingStorageMm` / `closingMoistureMm`) from the latest accepted `water_balance` `outputs` JSON (or snapshot) for `calcDate`.
  - **If `water_balance` result or `drainageMm` is missing for `calcDate`:**
    - Set `n_leached_kg_ha = null` (`missing` in Trace v2), do NOT subtract leaching, and **exclude both `FERTILIZER_LEACH_LOSS` and `NUTRIENT_DEFICIT` (when N is the only/relevant open deficit) from the auto-resolve evaluated set** so artificially high N cannot close an open deficit alert.
  - **If present:**
    $$N_{\text{mineral\_avail}} = \max(0,\; N_{\text{open}} + N_{\text{mineral\_in}} + N_{\text{released}})$$
    $$\text{leach\_fraction} = \begin{cases} 0 & \text{if } W_{\text{close}} + D \le 0 \\ \min\!\left(1,\; k_{\text{leach}} \cdot \frac{D}{W_{\text{close}} + D}\right) & \text{otherwise} \end{cases}$$
    $$N_{\text{leached}} = N_{\text{mineral\_avail}} \times \text{leach\_fraction}$$
- **Closing Pools & Alerts:**
  - Subtract `n_leached` (when present) and `actual_uptake` to compute `n_close`, `p_close`, `k_close` (all $\ge 0$).
  - Raise `NUTRIENT_DEFICIT` (`WARNING`) if any of `n_close`, `p_close`, `k_close` is below threshold OR any `uptake_shortfall > 0`.
  - Raise `FERTILIZER_LEACH_LOSS` (`WARNING`) if `n_leached_kg_ha != null && n_leached_kg_ha > leach_warn_kg_ha`.

---

### 4. Registration, Next-Day Cascade & Outbox Handler
- **Next-Day Forward Cascade (Required):** Wire `flora.npk` into `CascadePlanner` / `CascadeService` (or its runner's post-run hook) so whenever a `flora.npk@1` run changes `n_close`, `p_close`, `k_close`, or `n_org_close` (or propagates through an incomplete day in a `late_data`/`cascade` chain) and `calcDate < yesterday`, it enqueues `flora.npk` for `calcDate + 1` (respecting `bumi.jobs.max-cascade-days` = 60 and raising `RECALC_WINDOW_EXCEEDED` beyond the cap).
- Register `flora.npk@1` in `ModuleRegistry` (subject: `zone`, depending on `water_balance` so drainage changes cascade into `flora.npk@1` and then forward day-by-day).
- Enqueue `flora.npk` nightly (past `01:00` farm-local time) for active zones.
- Register an idempotent `DomainEventHandler` on `FERTILIZER_CREDIT_POSTED` that loads the credit row's `credit_date` and persisted `fertilizer_credit_zone_allocations` and enqueues `flora.npk` `late_data` jobs at `credit_date` for each allocated zone (the next-day cascade carries changes forward to `yesterday`).

---

### 5. Web UI & EN/ID Labels
- **New Web Soil Test Form (Field Setup Tab):** Build a clean Soil Test entry form (`supervisor+`, `crop` scope) supporting EC (`ecEDsM`), optional N/P/K (`availableN`, `availableP`, `availableK`, `organicN`), `sampleDate`, `inputUnit` (`kg_ha` | `mg_kg` with depth & bulk density), and `pkBasis` (`elemental` | `oxide`) using `components/ui/` primitives.
- **Zone Nutrient Application Form + Void Action (Field Setup / Zones):** Record mineral applications (`field_operator+`, `crop` scope, `Idempotency-Key`) and allow `supervisor+` to void mistaken entries with a required reason.
- **Zones Screen NPK Card:** Compact card showing closing N/P/K (`kg/ha`), organic N pool (`—` if unknown), actual uptake & shortfall, circular credits applied, and click-to-open **`TraceDrawer`** (`runId`).
- **i18n & Types:** Add EN/ID labels for `NUTRIENT_DEFICIT`, `FERTILIZER_LEACH_LOSS`, `UNALLOCATED_FERTILIZER_CREDIT`, and all new forms/cards in `frontend/src/i18n/en.ts`, `id.ts`, `mobile/lib/l10n/app_en.arb`, and `app_id.arb`. Mirror all DTOs in `frontend/src/types/api.ts` and `api/client.ts`.

---

### Verification & Exit Criteria
Run and report exact pass/fail counts for:
1. **Scratch DB:** `scripts/scratch-db.sh` applies all migrations through `0XX_flora_npk_balance.sql` and dev seeds cleanly.
2. **Backend Tests (`mvn test -DexcludedGroups=e2e`):**
   - `FloraNpkGoldenTest` (pure): oxide conversion (`0.4364` / `0.8301`), `mg/kg` conversion, bounded leaching `drainage / (closing + drainage)`, uptake vs. shortfall separation, partial soil test preserving prior nutrients & organic N, missing drainage skipping leaching AND not closing `NUTRIENT_DEFICIT`, zero `NaN`/`Infinity`.
   - `FloraNpkServiceTest` (DB-backed): NPK-only soil test does NOT hide EC from `flora.salinity@1`; internal fertilizer transfer persists deterministic zone split and triggers `FERTILIZER_CREDIT_POSTED` -> `flora.npk@1` -> **cascades forward to `calcDate + 1`**; zero-active-zones block raises `UNALLOCATED_FERTILIZER_CREDIT`; voiding an application removes its contribution and cascades forward; `water_balance` drainage change cascades into `flora.npk@1` and subsequent days; `ContractTest` passes.
3. **Frontend Tests:** `npm test` (hex-color guard, EN/ID parity, new Soil Test form, Nutrient Application form, and NPK card tests) and `tsc -b && vite build`.
4. **Mobile Tests:** `flutter analyze` (0 issues) and `flutter test` (`l10n_parity_test.dart`).

Summarize all created/modified files, exact migration number used, placeholder agronomy configs added, and exact test command outputs.
