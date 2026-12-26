# H2 Slice 4: Circular Internal Transfers

Date: 2026-12-26. Branch: `feat/h2-transfers` (stacked on `feat/h2-stock-machine-cost`). Migration: `060_internal_transfers.sql`.

## Why

H2 Slice 4 closes the farm loop (residue → feed, manure → soil, by-product → feed, shared resources) by writing the `internal_transfers` row, optional manure/inventory stock moves, `trace_lots` (`internal_transfer`), `trace_lot_edges`, and outbox event atomically inside one transaction. Cost tracking and CSV export only — no banking or payment disbursement. Missing costs stay `null` / `incomplete: true`, never coerced to `0`.

## Scope

1. **Migration (`060_internal_transfers.sql`):**
   - Extend `manure_movements.kind` check to include `'to_soil'` (requiring `reference_id`).
   - Extend `internal_transfers` (append-only) with nullable `source_trace_lot_id`, `manure_lot_id`, `inv_item_id`, `inv_bin_id`, `inv_ledger_id`, `stock_action` (`receive|issue`), `corrects_id`, and `voided`.
   - Create `current_internal_transfers` view (`security_invoker = true`) and grant `select` to `authenticated`.
2. **Backend (`transfers/`):**
   - `POST /api/v1/farms/{farmId}/transfers` (supervisor+, idempotent via `Idempotency-Key`): atomically validates farm-scoped origin/dest entities, draws unheld manure lot (if `manureLotId`), runs inventory receipt or FEFO issue (if `stockAction`), creates `XFER-YYYYMMDD-<id8>` lot in `trace_lots`, writes `internal_transfer` edge in `trace_lot_edges` when sourced from a lot, inserts `internal_transfers`, and publishes `INTERNAL_TRANSFER_RECORDED` to `domain_events_outbox`.
   - `GET /api/v1/farms/{farmId}/transfers` (field_operator+, costs masked to `null` for operators).
   - `GET /api/v1/farms/{farmId}/transfers/summary?from=...&to=...` (manager+): cost totals by `transfer_kind`, flagging unpriced rows as `incomplete: true` with `totalCostIdr: null`.
3. **Web UI:**
   - New **Transfers** tab in `InventoryPanel.tsx` (`TransfersSection.tsx`) with date/kind filters, manager+ KPI summary & incomplete warning, CSV export, supervisor+ create form, and EN/ID localization (`en.ts`, `id.ts`).
