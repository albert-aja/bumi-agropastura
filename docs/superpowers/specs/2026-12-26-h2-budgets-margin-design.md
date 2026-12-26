# H2 Slice 8 Design — Budgets & Margin (D9)

Date: 2026-12-26
Branch: `feat/h2-budgets-margin` (from `main` `f3830d5`)
Migration: `064_budgets_margin.sql`

## Goal
Provide farm cost/margin management, simple income tracking, budgets vs actual variance, and organization-wide overhead allocation across crop batches and livestock herds.

## Constraints
- **Money/cost management & CSV export only** — no banking, no payment disbursement, no double-entry general ledger.
- **Missing costs stay missing:** whenever stock issues (`inv_ledger.total_cost_idr`), crew pay rates (`CrewService.earnings`), equipment logs (`equipment_logs.cost_idr`), or internal transfers (`current_internal_transfers.total_cost`) have missing cost, affected totals and margins return `null` with `incomplete: true` and explicit `missingReasons`. Never coerced to `0`.
- **No double-counting:** equipment logs linked via `inv_ledger_id` are excluded from direct equipment costs because they are already counted in `inv_ledger` issues.
- **Manager/owner only:** all endpoints and RLS policies require `manager` or higher, plus `ag_business` module enabled.
- All UI text lives in both `en.ts` and `id.ts`.

## Schema (`064_budgets_margin.sql`)
- `finance_allocation_policies`: org-level `crop_basis` (`area_ha|output_kg`), `livestock_basis` (`head_days|output_kg`), `overhead_split` (`direct_cost|equal`).
- `farm_expenses` + `current_farm_expenses` view: append-only expenses with `forbid_mutation()` trigger and `corrects_id` voiding.
- `farm_income` + `current_farm_income` view: append-only income records optionally linked to `trace_lots` and target batch/zone/herd.
- `farm_budgets`: period/category/target budgets for variance tracking.

## API (`/api/v1/farms/{farmId}/finance`)
- `GET /allocation-policy`, `PUT /allocation-policy`
- `GET /expenses`, `POST /expenses` (idempotent)
- `GET /income`, `POST /income` (idempotent)
- `GET /budgets`, `POST /budgets` (idempotent), `PATCH /budgets/{budgetId}`
- `GET /budgets/variance?from=&to=`
- `GET /margin?from=&to=`
