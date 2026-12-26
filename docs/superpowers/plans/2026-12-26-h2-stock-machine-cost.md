# H2 Slice 3: Stock and Machine Cost Implementation Plan

**Branch:** `feat/h2-stock-machine-cost` (from `merge/h2-slices-1-2`) | **Migration:** `059_stock_machine_cost.sql` | **Spec:** `docs/superpowers/specs/2026-12-26-h2-stock-machine-cost-design.md`

- [x] Step 1: Migration `059_stock_machine_cost.sql` (cost columns on `inv_ledger` and `equipment_logs`, `equipment` consumer check updates, indexes).
- [x] Step 2: Backend inventory costing (`InventoryDtos`, `InventoryService`, `InventoryController`).
- [x] Step 3: Backend equipment costing (`EquipmentDtos`, `EquipmentService`, `EquipmentController`).
- [x] Step 4: `ContractTest` registrations + `StockMachineCostApiTest` + OpenAPI regen + DB/Maven verification.
  - PostGIS DB: 57 migrations (`001`–`054`, `057`, `058`, `059`) + seeds OK (`bumi-pg-cost` removed).
  - Backend: `StockMachineCostApiTest` 3/3, `ContractTest` 4/4, `OpenApiTest` 3/3, `InventoryApiTest` + `EquipmentApiTest` 27/27 (0 failures/errors/skipped).
- [x] Step 5: Frontend types/client/lib/UI (`InventoryPanel`, `InventoryMovements`, `InventoryCostSection`, `EquipmentCostSection`, `FieldDataPages`, EN/ID i18n, tests) + `tsc`, `vitest`, `build`.
  - Frontend: `tsc --noEmit` 0 errors, `vitest` 258/258 passed, `npm run build` passed (36.45s).
  - Not tried in a browser (no local Supabase Auth stack).
- [x] Step 6: Update `about_project.md`, roadmap, and commit in logical layers on `feat/h2-stock-machine-cost`.
