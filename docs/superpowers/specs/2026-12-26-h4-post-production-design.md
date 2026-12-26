# H4 Design — After Harvest / Post-Production (Slices 11–13)

Date: 2026-12-26
Branch: `feat/h4-post-production` (from `main` `ad95efc`)
Migrations: `065_post_production_storage.sql`, `066_post_production_processing.sql`, `067_post_production_quality_recall.sql`

## Module Gate
Strictly gated by `org_module_configs.module_key = 'post_production'` (**OFF by default**) AND `farm_memberships.scopes` containing `post_production` (or `all`). Both API and Web UI stay hidden/403 when disabled.

## Slices Included
- **Slice 11 — Bulk Storage & Grading (`065`):** `pp_storage_units` (silo, tank, cold room, warehouse bay; links existing `cold_rooms`/`tanks` for `telemetry_features` sensor history & advisory out-of-range alerts), append-only `pp_storage_movements`, and `pp_grading_runs` + `pp_grading_outputs` (splitting source lot into graded child lots with `split` edges).
- **Slice 12 — Processing (`066`):** append-only `pp_processing_runs`, `pp_processing_inputs`, `pp_processing_outputs` with strict SQL + Java mass-balance invariant (`|input - (output + loss)| <= 0.001 kg`). Consumes input lots, creates `bulk_processed` output lots + `processed_into` edges, optionally deposits into storage, and emits `POST_PRODUCTION_PROCESSED` to `domain_events_outbox`.
- **Slice 13 — Quality Papers, Recall & Bulk Handoff (`067`):** append-only `pp_coa_records` (`current_pp_coa_records` view), recursive CTE forward/backward recall trace across `trace_lot_edges`, atomic downstream recall quarantine (updating affected lots + handoffs, emitting `LOT_RECALL_QUARANTINED`), and `pp_bulk_handoffs` / `pp_bulk_handoff_lots` defaulting to **PT Surya Boga Nusantara** (blocks quarantined/voided lots and failed CoAs, emits `BULK_HANDOFF_DISPATCHED`).

## Safety & Rules
- Sensor alerts are **advisory only** (never control chillers/blowers).
- Records and CSV export only — **no banking or payment disbursement**.
- Costs/values masked to `null` for non-managers.
- All UI strings in both `en.ts` and `id.ts`.
