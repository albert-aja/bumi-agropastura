# H2 Slice 3: Stock and Machine Cost (D5, D9)

Date: 2026-12-26. Branch: `feat/h2-stock-machine-cost` (branched from `merge/h2-slices-1-2`). Migration: `059_stock_machine_cost.sql`.

## Why

H2 Slice 8 (budgets and margin) needs real unit cost on inventory and fuel/repair cost per machine. This app tracks costs and valuations with CSV export only — no general ledger, no banking, and no payment disbursement. Missing costs stay `null` / `incomplete: true`, never coerced to `0`.

## Scope

1. **Database (`059_stock_machine_cost.sql`):**
   - `inv_ledger`: nullable `unit_cost_idr`, `total_cost_idr`, `currency` (`'IDR'`); extend `reference_type` check on `inv_ledger` and `inv_reservations` to include `'equipment'`.
   - `equipment_logs`: nullable `cost_idr`, `unit_fuel_price_idr`, `currency` (`'IDR'`), `vendor_name`, `inv_ledger_id` (FK to `inv_ledger(id)`); check `unit_fuel_price_idr is null or log_type = 'fuel'`.
   - Append-only triggers remain unchanged; new columns are nullable.
2. **Backend inventory costing:**
   - Optional `unitCostIdr` on receipts; weighted-average receipt cost per lot (any unpriced receipt marks the lot unpriced).
   - Automatic cost carry-over to FEFO issues, transfers, and adjustments; `costIncomplete` / `totalCostIdr: null` when any allocated lot lacks a cost.
   - `GET /farms/{farmId}/inventory/cost-summary?from=...&to=...` (manager + `inventory` scope).
   - Field operators receive `null` for cost fields on lots, movements, and issue responses.
3. **Backend equipment costing:**
   - Optional `costIdr`, `unitFuelPriceIdr` (fuel logs only, auto-calculates `fuelLitres * unitFuelPriceIdr` when `costIdr` omitted), `vendorName`, `invLedgerId` on equipment logs (supervisor+ only; operators get `403` if sending cost fields and see `null` on reads).
   - `GET /farms/{farmId}/equipment/cost-summary?from=...&to=...` (manager + `equipment` scope + `field_ops` module) aggregating fuel, maintenance/repair, and unlinked `inv_ledger` issues to `equipment` (never double-counting linked `inv_ledger_id`).
4. **Web UI:**
   - Optional `unitCostIdr` on inventory receipt form, `equipment` consumer option, cost columns on lots drawer and movement table, manager-only **Costs** tab in Inventory with valuation + issued-by-consumer tables and CSV export.
   - Supervisor+ cost/fuel-price/vendor inputs and cost/vendor columns on Work → Equipment tab; manager-only machine cost summary table with CSV export.
   - All strings localized in `en.ts` and `id.ts`. No raw hex colors outside `theme/colors.ts`.
