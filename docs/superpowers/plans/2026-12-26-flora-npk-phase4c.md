# Phase 4C: `flora.npk@1` circular soil nutrient balance

**Status 2026-12-26:** backend drafted, **never tested, not reviewed**. No web or phone screens. Only this plan and the brief are on `main`.

**Spec:** [docs/phase4c-brief.md](../../phase4c-brief.md). Where it disagrees with the decisions below, the decisions win.

## Resume here

- Code: branch `feat/flora-npk`, commit `9257fbd` (local, not pushed). It started from `8a46c5a`, before the fertilizer ledger.
- On this computer the branch is checked out in `C:\D\Project\bumi-phase4c`.
- From another computer, push the branch first: `git push origin feat/flora-npk main`.
- Start at Task 1.

## Decisions made by the user (2026-12-26)

1. `flora.npk@1` reads its nutrient inputs from the fertilizer ledger (`about_project.md` §2.74). It keeps no input tables of its own.
2. The ledger's nitrogen loss rates apply (30 % solid, 15 % liquid by default). The 25 % in the brief and the code goes.
3. P and K use `pk_unit` (`element` | `oxide` | NULL). Convert oxide on read: P = P2O5 x 0.4364, K = K2O x 0.8301. NULL rows stay **out** of the balance.
4. Block totals are split across zones by zone area. Warn when a block has no zones.
5. Migration number stays `043_flora_npk_balance.sql`. It is lower than what is applied already, so a lasting database needs an out-of-order migration. It must not reference ledger tables (058-060); anything that does needs a number after 060.

Earlier brief rulings, still in force: missing `drainageMm` never auto-resolves `NUTRIENT_DEFICIT` and skips `FERTILIZER_LEACH_LOSS`. No valve, pump or fertigation control endpoints.

## What the branch holds

| Part | Files (under `backend/src/main/java/com/bumi/agropastura/`) | Keep? |
|---|---|---|
| Calculation | `engine/modules/flora/FloraNpkModule`, `NutrientUnitConverter` | keep; feed it from the ledger |
| Running it | `platform/NutrientRecalcService`, `platform/jobs/NutrientCascade`, edits to `JobWorker`, `FieldModuleScheduler`, `ModuleRunner`, `ModuleRegistry` | keep |
| Reading it | `service/FloraNpkService`, `service/NutrientService`, `dto/NutrientDtos`, `controller/NutrientController` | keep balance; drop applications |
| Soil tests | `service/SoilTestService`, `ApiDtos`, `ApiController` edits | keep |
| Own input tables | `fertilizer/CreditAllocationService`, `events/FertilizerCreditNutrientHandler`, BOM `pk_basis` edits in `Fertilizer*` and `BomLine` | drop |
| Database | `supabase/migrations/043_flora_npk_balance.sql`, `supabase/seed/013_soil_npk_seed.sql` | keep soil test changes and `run_input_refs` check; drop the two new tables and `pk_basis` |
| Tests | `FloraNpkApiTest`, `engine/FloraNpkGoldenTest`, `service/FloraNpkServiceTest`, `FertilizerApiTest` edit | rework |

Routes drafted: `POST /api/v1/farms/{farmId}/soil-tests`, `GET .../zones/{zoneId}/soil-tests`, `GET .../zones/{zoneId}/nutrient-balance` (keep), and `.../zones/{zoneId}/nutrient-applications` with void (drop).

## What the ledger offers

- Per **block**, not zone. `zones.block_id` (nullable) is the link.
- `fertilizer_nutrient_credits`: homemade fertilizer, N stored before loss. Loss comes from `fertilizer_policy_versions` in force on `credit_date`, form from `fertilizer_batches.form`.
- `block_nutrient_entries`: `purchased_input`, `soil_baseline`, `crop_removal`, `void`. Skip voids and voided rows. Use `purchased_input` only; soil and crop removal already come from soil tests and crop uptake.
- `NutrientBalanceService.netCredits` / `.entries` add values across units, so read rows and convert per row.

Verify these against the code; they were reported by the session that built it.

## Tasks

- [x] **1. Merge `main` into the branch.** Resolved `about_project.md`, `FertilizerDtos.java`, `ModuleRegistry.java`, `FieldModuleScheduler.java`.
- [x] **2. Rename our `NutrientController`** → `controller/SoilNutrientController.java`.
- [x] **3. Switch inputs to the ledger:** dropped `CreditAllocationService`, BOM `pk_basis`, `zone_nutrient_applications`, `fertilizer_credit_zone_allocations`, `organic_n_loss_factor`; added `061_flora_npk_ledger.sql`; area split, `pk_unit` oxide conversion (NULL P/K excluded), ledger N-loss policy rates. Only 1 `FERTILIZER_CREDIT_POSTED` handler.
- [x] **4. Trigger recalculation from the ledger:** `FertilizerCreditNutrientHandler` + `NutrientBalanceService` add/void/confirm hooks via `NutrientRecalcService.lateBlockInput`; warns `UNALLOCATED_FERTILIZER_CREDIT` if block has no active zones.
- [x] **5. Add a way to confirm the unit of old rows** (`pk_unit` NULL): `guard_pk_unit_confirm()` trigger in `061`, `POST .../nutrient-entries/{id}/confirm-pk-unit` and `POST .../nutrient-credits/{id}/confirm-pk-unit`, Confirm Element/Oxide buttons on web.
- [x] **6. Run the backend tests** (scratch PostGIS, `mvn test -DexcludedGroups=e2e`) and fix. `bumi-pg-p4c` (`55433`) clean through `061`; `FloraNpkGoldenTest` 11/11, `FloraNpkServiceTest` 10/10, `FloraNpkApiTest` 6/6, `FertilizerApiTest` 17/17, `ContractTest#dtoFieldNames_matchTypescriptInterfaces` 1/1.
- [x] **7. Web:** soil test form, NPK card with trace, EN/ID in `en.ts`/`id.ts`. No purchased-fertilizer form. Vitest 34/34 files (179/179 tests), `tsc -b && vite build` passed.
- [x] **8. Phone:** labels in `app_en.arb`/`app_id.arb`, `enum_formatter.dart`, `alert_text.dart`; `flutter gen-l10n`, `flutter analyze`, `l10n_parity_test.dart`, `alerts_look_test.dart` passed.
- [ ] **9. Review, update `about_project.md`, ask before merging.** (Docs updated & committed on `feat/flora-npk`; awaiting user approval to merge into `main`.)

## Open

- Pre-existing `main` test failures observed (untouched by Phase 4C):
  - `NutrientApiTest`: `activeBlockHoldsAreListed_soTheyCanStillBeUsedAfterAReload`, `policyStartsOnTheFarmsCalendar` (tries `delete from fertilizer_policy_versions`).
  - `ApiFlowTest`: `http_roleBoundaries_operatorCannotRunPlanOrAck` (line 366: 403 expected, 201 returned).
  - `ContractTest`: `frontendRoutes_existInTheController` (`GET /api/v1/farms/{}/crop-stage-durations`), `everyControllerRoute_isFarmScoped_andThereAreNoActuatorRoutes` (`FireController /patrols`).
- Area split spreads fertilizer put on one zone across its whole block. If that is common, the ledger needs an optional zone field.
- Season plan targets carry no P/K unit.
