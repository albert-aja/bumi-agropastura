# H2 Slice 6: Plantation and Nursery Implementation Plan

**Branch:** `feat/h2-plantation-nursery` | **Migration:** `062_plantation_nursery.sql` | **Spec:** `docs/superpowers/specs/2026-12-26-h2-plantation-nursery-design.md`

- [x] Step 1: Migration `062_plantation_nursery.sql` (`plantation_stands`, `plantation_palm_counts`, `nursery_batches`, `nursery_movements`, `replanting_plans`, RLS).
- [x] Step 2: Backend `plantation/` (`PlantationDtos`, `PlantationService`, `PlantationController`).
- [x] Step 3: `ContractTest` **4/4** passed (465 main + 161 test Java files compiled); `PlantationApiTest` written. **Pending Docker Desktop:** migration `062` execution, `PlantationApiTest`, and `docs/api/openapi.json` regen (`OpenApiTest`).
- [x] Step 4: Web **Plantation & Nursery** tab (`PlantationSection.tsx` in `PalmHarvestPanel.tsx`, `PlantationSection.test.tsx`, `api.ts`, `client.ts`, EN/ID i18n). Verified: `tsc --noEmit` 0 errors, `vitest` **260/260**, `npm run build` passed (15.78s). Not tried in a browser.
- [x] Step 5: Update `about_project.md` (§2.84, Web table **Palm harvest**, §3.4 `062`, remove H2.6 from §4.10) & roadmap; commit cleanly on `feat/h2-plantation-nursery`.
