# H2 Slice 4: Circular Internal Transfers Implementation Plan

**Branch:** `feat/h2-transfers` (stacked on `feat/h2-stock-machine-cost`) | **Migration:** `060_internal_transfers.sql` | **Spec:** `docs/superpowers/specs/2026-12-26-h2-transfers-design.md`

- [x] Step 1: Migration `060_internal_transfers.sql` (`manure_movements` `'to_soil'`, `internal_transfers` columns/indexes, `current_internal_transfers` view).
- [x] Step 2: Backend (`DomainEventPublisher.INTERNAL_TRANSFER_RECORDED`, `InventoryService` ledger-id helpers, `transfers/{TransferDtos,TransferService,TransferController}`).
- [x] Step 3: `ContractTest` registrations + `TransfersApiTest` written. (**Skipped per user request:** DB/Maven test run & `docs/api/openapi.json` regen; 58 migrations + seeds applied and Java compiled before skip.)
- [x] Step 4: Web **Transfers** tab (`TransfersSection.tsx`, `TransfersSection.test.tsx`, `InventoryPanel.tsx`, `api.ts`, `client.ts`, `en.ts`, `id.ts`). (**Skipped per user request:** `vitest` & `npm run build`; `tsc --noEmit` 0 errors before skip.)
- [x] Step 5: Update `about_project.md` (§2.82, Web table, §3.4, §4.10) and roadmap; commit in 3 logical layers on `feat/h2-transfers` and push H2 branches.
