# H5: Selling (`commerce_b2b`) — Design

**Date:** 2026-12-26
**Branch:** `feat/h5-commerce` (from `main` `ad95efc`)
**Migrations:** `068_commerce_contacts_contracts.sql`, `069_commerce_orders_dispatch.sql`, `070_commerce_invoices_export.sql` (provisional; final numbers confirmed on merge alongside aquaculture `065` and H4 `065`–`067`).

## Scope & Constraints

- Strictly gated by org module switch `org_module_configs.module_key = 'commerce_b2b'` (**OFF by default**, seeded in `009_h1_foundation_hooks.sql`) AND farm membership scope token `'commerce'` (`048_scope_tokens.sql`).
- Commercial records and repeat-safe plain CSV export **only** — NO banking, NO payment processing or disbursement, NO double-entry general ledger.
- Missing prices remain `NULL` (`Unpriced` in UI), never coerced to `0`.
- Append-only facts (`forbid_mutation()` trigger) for weighbridge tickets, lot dispatches, export batches, and export batch items. Core fields of `com_invoices` are guarded by `guard_com_invoice_core()`.

## Slices

### Slice 14 — Customers, Suppliers, Contracts, Quotes (`068`)
- `com_counterparties`: customer / supplier / both contact directory with tax ID, payment terms days, active toggle. `field_operator+` select, `manager` write.
- `com_contracts`: sale/purchase price terms (`unit_price_idr` nullable), min/max quantities, validity dates, status (`draft | active | expired | cancelled`). `manager` only.
- `com_quotes`: sale/purchase quotes optionally referencing a contract; auto-calculates `total_amount_idr` when priced, leaves `NULL` when unpriced. `manager` only.

### Slice 15 — Orders, Weighbridge Tickets, Lot Dispatch (`069`)
- `com_orders` + `com_order_lines`: purchase/sales orders with line-level unit pricing. Supervisors can read orders with **prices masked to `null`**. Confirming an order emits `COMMERCE_ORDER_CONFIRMED`.
- `com_weighbridge_tickets` + `current_com_weighbridge_tickets` view: append-only tickets with generated `net_kg = gross_kg - tare_kg`, `deduction_kg <= net_kg`, `corrects_id` correction chain, and optional foreign keys to `truck_loads(id, farm_id)` and `mill_tickets(id, farm_id)` from `041_harvest_reconciliation.sql`.
- `com_lot_dispatches`: append-only dispatches linking orders, active `trace_lots`, and optional weighbridge tickets. Blocks quarantined/voided/already-dispatched lots (`409 Conflict`), transitions dispatched lot to `status = 'dispatched'` (permitted by `guard_trace_lot_core()`), emits `COMMERCE_LOT_DISPATCHED`.

### Slice 16 — Commercial Invoices & Repeat-Safe CSV Export (`070`)
- `com_invoices`: commercial invoice records (`draft | issued | exported | voided`), `total_idr = subtotal_idr + tax_idr`, `currency = 'IDR'`, guarded against edits/deletes. Deriving subtotal from an order fails cleanly if any line has `NULL` price. `manager` only.
- `com_export_batches` + `com_export_batch_items`: append-only export batches targeting `'plain_csv'` (until an external accounting system is named). `ux_com_export_batches_idem` provides idempotent replay by `(farm_id, idempotency_key)`, and `unique (farm_id, invoice_id)` on `com_export_batch_items` guarantees **no invoice can ever be exported twice**. Emits `COMMERCE_EXPORT_BATCH_CREATED`.

## API & Security

Base path: `/api/v1/farms/{farmId}/commerce` (no actuator-word segments).
- `GET /summary` (`FIELD_OPERATOR`, price totals masked for non-managers)
- `GET /counterparties` (`FIELD_OPERATOR`), `POST` / `PATCH /{counterpartyId}` (`MANAGER`)
- `GET /contracts`, `POST`, `PATCH /{contractId}/status` (`MANAGER`)
- `GET /quotes`, `POST`, `PATCH /{quoteId}/status` (`MANAGER`)
- `GET /orders` (`SUPERVISOR`, prices masked if `< MANAGER`), `POST`, `PATCH /{orderId}/status` (`MANAGER`)
- `GET /weighbridge-tickets`, `POST` (`SUPERVISOR`)
- `GET /dispatches`, `POST` (`SUPERVISOR`)
- `GET /invoices`, `POST`, `PATCH /{invoiceId}/status` (`MANAGER`)
- `GET /export-batches`, `GET /export-batches/{batchId}/rows`, `POST` (`MANAGER`)

## Web UI

- `CommercePanel.tsx` (`CommerceView` exported for SSR tests), hidden in `AppShell`/`App.tsx` unless `modulesByFarm[farmId].commerce_b2b === true`.
- 5 role-aware tabs: **Contacts & Contracts**, **Orders & Dispatch**, **Weighbridge**, **Invoices**, **Accounting Export** (plain CSV download via `downloadCsv`).
- Prominent `Notice tone="warn"` non-banking/no-payment disclaimer; full EN/ID localization (`nav.commerce`, `com.*`).
