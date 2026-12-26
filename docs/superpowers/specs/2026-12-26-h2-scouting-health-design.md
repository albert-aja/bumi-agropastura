# H2 Slice 5: Scouting and Health Records (D8)

Date: 2026-12-26. Branch: `feat/h2-scouting-health` (from `main` `f3830d5`). Migration: `061_scouting_health.sql`.

## Why

H2 Slice 5 adds structured pest scouting, veterinarian visit logs, stock-lot links on crop/livestock treatments, and a manager-only audit evidence pack. **Advisory only — this app never diagnoses pests or diseases.** Optional vet visit costs track farm cost only (no banking or payment disbursement); missing cost stays `null` / `incomplete: true`, never coerced to `0`.

## Scope

1. **Migration (`061_scouting_health.sql`):**
   - `pest_scouting_records` (append-only, `forbid_mutation()`, `corrects_id`, `voided`, `current_pest_scouting_records` view with `security_invoker = true`).
   - `vet_visits` (append-only, `forbid_mutation()`, `corrects_id`, `voided`, optional `visit_cost_idr`, `inv_lot_id`, `inv_ledger_id`, `withdrawal_days`, `current_vet_visits` view with `security_invoker = true`).
   - Add nullable `inv_lot_id`, `inv_ledger_id`, `quantity_used`, `uom_code` on `crop_treatments`, and nullable `inv_lot_id`, `inv_ledger_id` on `livestock_events`.
   - Read-only RLS policies for `authenticated` (`field_operator`); all writes via Java API.
2. **Backend:**
   - Validate and store stock-lot links in `CropTreatmentService` and `HerdEventService` (keeping existing constructors/overloads compatible).
   - New `health/` package (`HealthDtos`, `HealthService`, `HealthController`) under `/api/v1/farms/{farmId}/health`: `scouting`, `vet-visits`, `audit-pack`.
   - `audit-pack` (manager+) returns scouting, stock-linked crop & livestock treatments, PHI conflicts, vet visits (with `knownVetCostIdr`, `unpricedVetVisitCount`, `vetCostIncomplete`), quarantine holds + quarantined production lots, and explicit `advisoryDisclaimer`.
3. **Web UI:**
   - New **Scouting & Audit** tab in `CropsPage` (`HealthScoutingSection.tsx`).
   - New **Vet visits** tab in `LivestockPanel` (`VetVisitsSection.tsx`).
   - Advisory disclaimer banners, incomplete cost badges, formula-safe CSV exports, full EN/ID i18n (`en.ts`, `id.ts`).
