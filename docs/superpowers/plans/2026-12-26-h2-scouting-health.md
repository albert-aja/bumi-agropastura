# H2 Slice 5: Scouting and Health Records Implementation Plan

**Branch:** `feat/h2-scouting-health` | **Migration:** `061_scouting_health.sql` | **Spec:** `docs/superpowers/specs/2026-12-26-h2-scouting-health-design.md`

- [x] Step 1: Migration `061_scouting_health.sql` (`pest_scouting_records`, `vet_visits`, views, RLS, stock-lot links on `crop_treatments` & `livestock_events`).
- [x] Step 2: Backend stock-lot links (`CoreOpsDtos`, `CropTreatmentService`, `HerdEventService`) + `health/` (`HealthDtos`, `HealthService`, `HealthController`).
- [x] Step 3: `ContractTest` **4/4** passed (465 main + 161 test Java files compiled); `HealthAuditApiTest` written. **Pending Docker Desktop:** migration `061` execution, `HealthAuditApiTest`, `TransfersApiTest`, `docs/api/openapi.json` regen (`OpenApiTest`).
- [x] Step 4: Web **Scouting & Audit** tab (`HealthScoutingSection.tsx` in `CropsPage`), **Vet visits** tab (`VetVisitsSection.tsx` in `LivestockPanel`), `HealthRecords.test.tsx`, EN/ID i18n. Verified: `tsc --noEmit` 0 errors, `vitest` **261/261**, `npm run build` passed (16.75s). Not tried in a browser.
- [x] Step 5: Update `about_project.md` (§2.83, Web table **Crops** & **Livestock**, §3.4 `061`, remove H2.5 from §4.10) & roadmap; commit in 3 logical layers on `feat/h2-scouting-health`.
