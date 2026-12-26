# H2 Slice 1: Production Lots Implementation Plan

**Branch:** `feat/h2-production-lots` | **Migration:** `057_production_lots.sql` | **Spec:** `docs/superpowers/specs/2026-12-26-h2-production-lots-design.md` | **Status:** implemented and verified on branch (awaiting merge approval; not pushed; not tried in a browser/device).

- [x] Step 1: Migration `057_production_lots.sql` (UOMs `bunch`/`crate`/`piece`, `wool` product, quality columns, `trace_lots` structured columns + unique origin index + immutability trigger, `trace_lot_edges` `'correction'`).
- [x] Step 2: Backend `lots` package (`LotInUseException`, `LotDtos`, `ProductionLotService`, `LotController`) + `ApiExceptionHandler`.
- [x] Step 3: Wire `PalmHarvestService`, `CropOpsService`, `HerdEventService`, and `CropTreatmentService` (+ backward-compatible `HarvestWriteDto` and compat DTO constructors).
- [x] Step 4: `ProductionLotApiTest` covering duplicate resend, PHI quarantine & release, retroactive treatment quarantine, correction lineage, `LOT_IN_USE`, livestock outputs (`milk`/`wool`), backfill idempotency, cross-farm/role/scope refusals, and immutability trigger.
- [x] Step 5: Web **Lots** page (`LotsPanel.tsx`, `LotsPanel.test.tsx`, `AppShell`, `App.tsx`, `api.ts`, `client.ts`, `en.ts`, `id.ts`).
- [x] Step 6: Mobile lot code confirmation (`ops_forms.dart`, `field_work_controller.dart`, `ops_screen.dart`, `app_en.arb`, `app_id.arb`, `production_lot_test.dart`).
- [x] Step 7: Verified:
  - Backend (seeded PostGIS DB, 54 migrations incl. `057` + regenerated `openapi.json`): `ProductionLotApiTest` 9/9, `ContractTest` 4/4, `ManureApiTest` 28/28, `FertilizerApiTest` 18/18, `HarvestRunTest` 21/21, `HarvestCountsTest`, `LivestockApiTest`, `OpenApiTest` — **0 failures, 0 errors**.
  - Frontend: `tsc --noEmit`, `npm run build`, `vitest` **248/248 effective** (246/248 initial + fixed `LotsPanel.test.tsx` assertion → 4/4 passed; `i18n.test.ts` & `theme.test.ts` green).
  - Mobile (Flutter 3.50.1): `gen-l10n`, `flutter analyze` (0 issues on modified files), `flutter test test/ops_test.dart test/field_ops_test.dart test/production_lot_test.dart` → **19/19 passed**.
- [x] Step 8: Updated roadmap, `about_project.md`, and committed on `feat/h2-production-lots`.
