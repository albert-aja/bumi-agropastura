# H2 Slice 6: Plantation and Nursery (D2a)

Date: 2026-12-26. Branch: `feat/h2-plantation-nursery` (from `main` `f3830d5`). Migration: `062_plantation_nursery.sql`.

## Why

H2 Slice 6 adds plantation stand age groups, append-only palm counts, nursery seedling batches with atomic transplant into stands, and replanting plans linked to nursery stock. Planning and cost-tracking with CSV export only — no banking or payment disbursement. Missing costs stay `null` / `incomplete: true`, never coerced to `0`.

## Scope

1. **Migration (`062_plantation_nursery.sql`):**
   - `plantation_stands` (block-linked stands, planting year, area ha, initial palm count, status).
   - `plantation_palm_counts` (append-only via `forbid_mutation()`: `census`, `infill`, `mortality`, `cull`, `replant_clear`).
   - `nursery_batches` (`pre_nursery`, `main_nursery`, `ready`, `depleted`, `closed`; optional `unit_cost_idr`).
   - `nursery_movements` (append-only via `forbid_mutation()`: `sown`, `transfer_main`, `cull`, `mortality`, `transplant_out`).
   - `replanting_plans` (planned year, area ha, target seedlings, optional `nursery_batch_id`, optional `estimated_cost_idr`).
   - Read-only RLS policies for `authenticated` (`field_operator`); all writes via Java API.
2. **Backend (`plantation/`):**
   - `/api/v1/farms/{farmId}/plantation` (`crop` scope + `crop_plantation` module): stands, palm counts, nursery batches/movements (atomic `transplant_out` infill into target stand), replanting plans with `seedlingShortfall`, and summary with age-group buckets (`immature`, `young_mature`, `prime`, `old`, `replant_due`).
   - Costs masked to `null` for `FIELD_OPERATOR`. Replanting plan writes require `MANAGER+`; stands/counts/nursery writes require `SUPERVISOR+`.
3. **Web UI:**
   - New **Plantation & Nursery** tab inside `PalmHarvestPanel.tsx` (`PlantationSection.tsx`) with sub-tabs (**Stands & Age Groups**, **Nursery**, **Replanting Plan**), incomplete cost warnings, CSV exports, and EN/ID i18n (`en.ts`, `id.ts`).
