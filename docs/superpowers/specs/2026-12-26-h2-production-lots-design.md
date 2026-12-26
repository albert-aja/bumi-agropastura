# H2 Slice 1: Production Lots (D4)

Date: 2026-12-26. Branch: `feat/h2-production-lots`. Migration: `057_production_lots.sql`.

## Why

Transfers, withdrawal/PHI holds, cost/margin, recall, and dispatch all need a single traceable lot record. Rather than adding a second `production_lots` table, this slice reuses and extends `trace_lots` and `trace_lot_edges` from `009_h1_foundation_hooks.sql`.

## Scope

1. **Writers wired inside the same transaction:**
   - **Oil palm** (`palm_harvest_entries`) → `lot_kind = 'crop_harvest'`, `origin_domain = 'palm_harvest'`, `uom_code = 'bunch'`, optional `weight_kg` (NULL when unweighed), optional `grade`, `rejected_quantity`, linked to `source_block_id`, optional `source_zone_id`, and active `source_batch_id`.
   - **General crop harvest** (`harvest_reports`) → `lot_kind = 'crop_harvest'`, `origin_domain = 'harvest_report'`, recorded `uom_code`, `grade`, optional `rejected_quantity`, linked to `source_zone_id` and active `source_batch_id`.
   - **Livestock output** (`livestock_events` with `event_type = 'output'`) → `lot_kind = 'livestock_output'`, `origin_domain = 'livestock_output'`, `product_code` in `milk|egg|wool|live_animal`, linked to `source_group_id`. Lowercase `'l'` maps to `'L'`.
2. **PHI and withdrawal handling:**
   - Online `harvest_reports` inside active PHI continue to return `409 PHI_HOLD_ACTIVE`.
   - Offline-synced `harvest_reports` inside PHI start the lot as `quarantined` (`PHI_HOLD`).
   - `palm_harvest_entries` inside active PHI on `zoneId` (or any zone in `blockId`) save the entry and start the lot as `quarantined` (`PHI_HOLD`).
   - Retroactive crop treatments (`CropTreatmentService.insert`) quarantine active crop/palm harvest lots on that zone overlapping `[applied_date, phi_until_date]` (`RETRO_PHI_HOLD`).
   - Managers release quarantined lots with a required reason (`POST /lots/{lotId}/release`).
3. **Immutability, corrections, and in-use protection:**
   - Database trigger blocks DELETE on `trace_lots` and blocks UPDATE of core columns (`quantity`, `uom_code`, `rejected_quantity`, `grade`, source IDs, `harvested_on`, `corrects_lot_id`, `origin_*`, `lot_code`, `lot_kind`).
   - Correcting or voiding a harvest record marks the old lot `voided`; corrections create a new lot and write a `trace_lot_edges` row with `relation_type = 'correction'`, keeping both lots visible.
   - Voiding/correcting a lot referenced by an active downstream edge (`relation_type <> 'correction'`), `internal_transfers`, or `fertilizer_bom_lines` is refused with `409 LOT_IN_USE`.
4. **Historical backfill:**
   - `POST /api/v1/farms/{farmId}/lots/backfill` (manager, `from`..`to` up to 366 days) creates missing lots idempotently and flags PHI/withdrawal hits as `quarantined`.
5. **Screens:**
   - Web **Lots** page: list with status/kind/date filters, detail & upstream/downstream trace view, quarantine release, and manager backfill.
   - Phone: deterministic lot code shown on harvest confirmation snackbar (`PALM-YYYYMMDD-XXXXXXXX` / `HARV-YYYYMMDD-XXXXXXXX`).

## Limits

- Weight stays NULL for non-mass units (`bunch`, `crate`, `piece`) until weighed; never coerced to 0.
- Existing `fertilizer_bom_lines` and `manure_lots` continue using `trace_lots` without changing their behavior.
- General transfer UI and cost/margin allocation belong to H2 Slices 4 and 8.
