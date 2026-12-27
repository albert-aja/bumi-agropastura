# H6: Whole Company Analytics — Design

**Date:** 2026-12-27
**Branch:** `feat/h6-company-analytics` (from `main` `449680a`)
**Migrations:** None — read-only aggregations & stateless what-if simulation over existing H1–H5 tables.

## Scope & Constraints

- Advisory analytics and scenario planning **only** — NO banking, NO payment processing, NO general ledger, NO automatic equipment control.
- Missing costs and zero-output denominators stay `null` / `incomplete: true` (never coerced to `0`).
- Role enforcement:
  - Supervisors (`Role.SUPERVISOR` + `equipment | field_ops | crop | livestock` scope) can access **Machine Risk** only (**zero money/cost/margin fields**).
  - Managers & Owners (`Role.MANAGER` + operational scope) access all 4 slices; org managers/owners automatically aggregate `accessibleFarmsInSameOrganization`.

## Slices

### Slice 17 — Season Comparison (`GET /season-comparison`)
- Compares Season A vs Season B (`aFrom`/`aTo`, `bFrom`/`bTo`, max 730 days) per farm and org-wide.
- Reuses `FinanceService.marginSummary()` + non-voided `trace_lots.weight_kg`.
- Reports `yieldKg`, `incomeIdr`, `knownCostIdr`, `totalCostIdr`, `marginIdr`, `costPerKgIdr`, `marginPerKgIdr`, `yieldDeltaPct`, `costDeltaPct`, `marginDeltaIdr`. Propagates `incomplete` whenever any farm/season has missing costs. Requires `ag_business` module enabled.

### Slice 18 — What-If Planning (`POST /what-if`)
- Stateless scenario simulation applying bounded deltas to baseline income & costs (`waterCostDeltaPct` `-80..300`, `feedCostDeltaPct` `-80..300`, `priceDeltaPct` `-80..300`, `yieldDeltaPct` `-80..200`).
- Baseline water cost = `current_farm_expenses` category `'utilities'`; feed cost = category `'feed'`; remaining `knownTotalCostIdr - water - feed` (floored at 0) = other known cost.
- `projectedIncome = baseIncome * (1 + pricePct/100) * (1 + yieldPct/100)`.
- Preserves `incomplete` and `missingReasons`: `projectedTotalCostIdr`, `projectedMarginIdr`, and `marginDeltaIdr` stay `null` when baseline is incomplete, while `knownCostDeltaIdr` is still shown. Requires `ag_business` enabled.

### Slice 19 — Machine Failure Warning (`GET /machine-risk`)
- Advisory risk scoring (`0..100`) on non-retired `equipment` + `equipment_logs` over `lookbackDays` (`30..1095`, default `365`).
- Sparse data (`< 3` logs or `< 30` days span) returns `insufficient_data` unless `currentlyDown = true`.
- Factors: `CURRENTLY_DOWN` (+45), `FREQUENT_BREAKDOWNS` (+18 for 2, +30 for >=3), `HIGH_DOWNTIME` (+12 for >=16h, +25 for >=48h), `OVERDUE_MAINTENANCE` (+10 for >60d, +20 for >90d/never), `HIGH_USAGE_HOURS` (+15 for >=600h).
- Thresholds: `>= 60` `high`, `>= 30` `medium`, else `low`. Zero money fields. No `ag_business` gate.

### Slice 20 — Sustainability Report (`GET /sustainability`)
- Aggregates `trace_lots` weight (`t`), `irrigation_events` (`m³`, non-voided), `block_nutrient_entries` (`purchased_input`, non-voided), `fertilizer_nutrient_credits` (reused NPK `kg`), and `current_internal_transfers` (`manure_to_soil`, `residue_to_feed`, `byproduct_to_feed` in `kg`/`t`).
- Computes `waterM3PerTonne`, `purchasedNutrientKgPerTonne`, `reusedNutrientKgPerTonne`, `circularReuseKgPerTonne` (`null` when `outputTonnes <= 0`), and `nutrientReuseSharePct` (`null` when total nutrients = 0).

## Web UI

- `CompanyAnalyticsPanel.tsx` (`CompanyAnalyticsView` exported for SSR tests), nav view **Company** (`Building2` icon, hidden for `field_operator`).
- Role-aware tabs: **Machine Risk** only for supervisors; all 4 tabs (**Season Comparison**, **What-If Planning**, **Machine Risk**, **Sustainability**) for managers/owners.
- Formula-safe CSV downloads (`downloadCsv`), advisory `Notice tone="warn"` banners, full EN/ID localization (`nav.company`, `h6.*`).
