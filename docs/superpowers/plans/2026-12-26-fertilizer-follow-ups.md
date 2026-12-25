# Fertilizer Follow-ups Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Give each block an honest N/P/K balance, let each organization set its own QA limits and nitrogen loss, and warn when fertilizer held for a block falls short of its season plan.

**Architecture:** Everything stays in the existing `fertilizer` package. A versioned, append-only policy per organization replaces the constants in `QaPolicy` and supplies the nitrogen loss. The balance and the plan coverage are computed on read from ledgers; only inputs are stored. The shortfall warning copies the pattern of `FertilizerExpiryAlerts`.

**Tech Stack:** Java / Spring Boot, MyBatis-Plus + `JdbcTemplate`, Postgres 16 (Supabase migrations), React + TypeScript + Vitest, Flutter (alert wording only).

**Spec:** No separate spec. The source is `about_project.md`, "Fertilizer follow-ups" (three items), with §2.21 and §2.38. The decisions below fill the gaps.

## Todo item to task

| Todo item | Tasks |
|---|---|
| Agronomist review: confirm QA thresholds, configurable per organization | 1, 5 (the confirmation itself is a person's job) |
| Soil NPK balance module with a nitrogen loss factor | 2, 5 |
| Block nutrient plan, warning when holds fall short | 3, 4, 5 |

## Decisions (please check these)

1. **Not `flora.npk@1`.** That F4 module is a daily, zone-level, two-pool model that needs water results and per-stage uptake. This plan builds a simple block ledger. F4 can later read the same tables.
2. **Nitrogen loss is applied on read.** `fertilizer_nutrient_credits` is append-only and keeps its raw values. Net N = raw N × (1 − loss %). One percentage covers curing and field loss together. P and K get no loss.
3. **Default loss: 30 % solid, 15 % liquid. These are placeholders, not sourced figures.** An agronomist must confirm them. The UI says so until a reviewed policy exists.
4. **A policy may be backdated.** Loss uses the policy in force on the credit date, so a confirmed figure can correct old estimates. QA release uses the policy in force today, and the transition row stores which one.
5. **No baseline, no closing balance.** Without a soil baseline the closing figures are `null` with status `NO_BASELINE`, never zero-based. This matches the F4 spec's rule.
6. **Purchased fertilizer and crop removal are typed in as kg.** Inventory issues do not say which block they went to, and no crop removal coefficients exist. Automatic links are later work.
7. **Plans are created or cancelled, not edited.** Active plans of one block may not overlap.

## Global Constraints

- All writes go through the Java API; RLS on new tables grants `select` only.
- New ledger tables use the `forbid_mutation()` trigger (append-only).
- Every endpoint needs module `inventory` through the controller's existing `reader` / `writer` helpers.
- Reads: `FIELD_OPERATOR`. Ledger entries: `SUPERVISOR`. Policies and plans: `MANAGER`. Write scope: `inventory`.
- Masses are kg, `numeric(14,4)`, `RoundingMode.HALF_UP` at 4 decimals. Round once per credit, then sum.
- P and K keep the same basis as the batch recipe. The code does not say whether that is P/K or P2O5/K2O; see the review sheet in Task 1. Never convert silently.
- UI text lives only in `frontend/src/i18n/{en,id}.ts` and `mobile/lib/l10n/app_{en,id}.arb`, in both languages.
- `about_project.md` is updated at the end of every task: detail section on top, finished item removed from the todo list.

## Before starting

- The checkout on `feat/new-web-menus` had about 75 uncommitted paths on 2026-12-26, including `en.ts`, `id.ts`, `api.ts`, `client.ts` and `about_project.md`, which this plan edits too. Commit or land that work first, then branch `feat/fertilizer-follow-ups` in a new worktree.
- Migrations use the free numbers `013`, `014`, `015` (decided 2026-12-26). They only depend on `011` and older. A database already past `047` must still run them; nothing tracks applied files, so run them by hand.
- DB tests skip silently without a database. `scripts/scratch-db.sh` **deletes and recreates** container `bumi-pg`; to leave another session's database alone, use a separate one (Git Bash):

```bash
export BUMI_PG_NAME=bumi-pg-fert BUMI_PG_PORT=55490
bash scripts/scratch-db.sh && source scripts/scratch-db.env
# scratch-db.env hardcodes port 55432, so point the tests at the new container
export BUMI_IT_DB_URL='jdbc:postgresql://localhost:55490/postgres?stringtype=unspecified'
```

- Rerun the script after adding a migration.

## Review Focus

1. **Block without a soil baseline**: closing shows "no baseline", not 0 or a negative. (Task 2)
2. **Hold on a batch past its shelf life**: must not count as cover, or the warning stays silent. (Task 3)
3. **Hold partly transferred**: the shipped part is a credit, the rest is a hold; never both. (Task 3)
4. **Plan created mid-season**: transfers made before the plan was typed in, but inside its dates, still count. (Task 3)
5. **Wrong entry typed in**: it can be voided once, and a voided baseline falls back to the one before it. (Task 2)

## File map

| File | Role |
|---|---|
| `supabase/migrations/050_fertilizer_policies.sql` | policy versions, policy link on transitions |
| `supabase/migrations/051_block_nutrient_entries.sql` | baseline, purchased, removal, void rows |
| `supabase/migrations/052_block_nutrient_plans.sql` | season plans |
| `fertilizer/FertilizerPolicy.java` | value record with `DEFAULT` |
| `fertilizer/FertilizerPolicyService.java` | read by date, list, create |
| `fertilizer/NutrientBalanceService.java` | entries and balance |
| `fertilizer/NutrientPlanService.java` | plans and coverage |
| `fertilizer/NutrientPlanAlerts.java` | daily shortfall alert |
| `fertilizer/NutrientController.java` | all new endpoints; `FertilizerController` is already long |
| `frontend/src/components/NutrientPanel.tsx`, `frontend/src/lib/nutrients.ts` | web section, form specs |

Java paths are under `backend/src/main/java/com/bumi/agropastura/`, tests under `backend/src/test/java/com/bumi/agropastura/`.

`NutrientController` needs `reader`, `writer` and `Caller` from `FertilizerController`. Move them to a package-private `FertilizerAccess` component in Task 1 and use it in both; do not copy them.

---

### Task 1: Policy per organization

**Files:**
- Create: migration `013`, `FertilizerPolicy.java`, `FertilizerPolicyService.java`, `FertilizerAccess.java`, `NutrientController.java`, `docs/agronomist-review-fertilizer.md`
- Modify: `QaPolicy.java`, `FertilizerBatchService.java` (`changeDisposition`, `setDisposition`, `record`), `FertilizerController.java`, `FertilizerDtos.java`, `entity/LotTransition.java`
- Test: `fertilizer/QaPolicyTest.java` (new), `fertilizer/NutrientApiTest.java` (new; same annotations, DB properties and constants as `FertilizerApiTest`)

**Interfaces produced:**

```java
record FertilizerPolicy(UUID id, int minDaysSolid, int minDaysLiquid, BigDecimal maxTemperatureC,
        BigDecimal maxMoisturePct, BigDecimal maxCnRatio, BigDecimal nLossPctSolid, BigDecimal nLossPctLiquid) {
    static final FertilizerPolicy DEFAULT;       // id null; 21, 14, 40, 50, 25, 30, 15
    BigDecimal nLossPct(String form);            // "solid" or "liquid"
}
// FertilizerPolicyService
FertilizerPolicy inForce(UUID organizationId, LocalDate on);
// QaPolicy: new first parameter
static Optional<String> blocker(FertilizerPolicy p, String form, QaLog log, boolean commercial, LocalDate today);
```

**Schema `013`:** `fertilizer_policy_versions`

| Column | Rule |
|---|---|
| `id`, `organization_id`, `version` | unique (`organization_id`, `version`) |
| `effective_from` | date, not null; past dates allowed |
| `min_days_solid`, `min_days_liquid` | int, 1 to 365 |
| `max_temperature_c` | 20 to 80 |
| `max_moisture_pct` | 10 to 95 |
| `max_cn_ratio` | 5 to 60 |
| `n_loss_pct_solid`, `n_loss_pct_liquid` | 0 to 90 |
| `reviewer_name`, `reviewed_on` | both null or both set |
| `note`, `created_by`, `created_at` | |

Append-only, RLS select through `auth_has_org_role(organization_id, 'field_operator')`. Also add nullable `policy_version_id` (references this table) to `fertilizer_lot_transitions`. Insert no rows: no row means `DEFAULT`.

**API:** `GET /farms/{farmId}/fertilizer/policy` returns `{current, history}`; `current` has `isDefault` and `reviewed`. `POST` on the same path creates the next version. All DTO ranges match the table, so a bad value gives 400, not a database error.

- [ ] **Step 1: Write `QaPolicyTest`** (pure unit)

```java
@Test void defaultsKeepTodaysRules() {
    assertThat(QaPolicy.blocker(DEFAULT, "solid", log(20, 32, 35, 18), false, TODAY)).contains("curing time too short");
    assertThat(QaPolicy.blocker(DEFAULT, "solid", log(21, 40, 50, 25), false, TODAY)).isEmpty();
    assertThat(QaPolicy.blocker(DEFAULT, "liquid", log(14, null, null, null), false, TODAY)).isEmpty();
}
@Test void stricterPolicyBlocks() {
    assertThat(QaPolicy.blocker(withMinDaysSolid(60), "solid", log(40, 32, 35, 18), false, TODAY))
            .contains("curing time too short");
}
```

- [ ] **Step 2: Write DB tests in `NutrientApiTest`**
  - `policyDefaultsWhenNoneSet`: `current.isDefault` true, `minDaysSolid` 21, `nLossPctSolid` 30.
  - `stricterPolicyStopsRelease_andIsRecorded`: the 40-day-old batch from `newBatch()` with policy `minDaysSolid` 60 gives 409; with a newer version of 30 it gives 200 and the transition row has that version's id.
  - `futurePolicyDoesNotApplyYet`: effective tomorrow, the release still follows today's rules.
  - `sameDatePolicies_highestVersionWins`.
  - `onlyManagersSetPolicy`: supervisor gets 403. `reviewerNeedsADate`: 400.
- [ ] **Step 3: Run, expect failure:** `cd backend && mvn -q test -Dtest='QaPolicyTest,NutrientApiTest'`
- [ ] **Step 4: Implement.** `inForce`: latest `effective_from <= on`, then highest `version`, else `DEFAULT`. Take the next version number under an advisory transaction lock on the organization id.
- [ ] **Step 5: Run again with `FertilizerApiTest` added, expect all pass and 0 skipped.** The existing fertilizer tests must pass unchanged.
- [ ] **Step 6: Write `docs/agronomist-review-fertilizer.md`**, one row per value: current default, where it is used, blank for the confirmed value and source. Add these open questions:
  - Do N-P-K percentages mean P and K, or P2O5 and K2O? Labels often use the oxides, so mixing them would misstate P and K.
  - Is one combined nitrogen loss enough, or should curing and field loss be split?
  - Liquid batches multiply litres by a percentage, which assumes 1 kg per litre. Acceptable?
  - Weighing at release lowers the quantity but keeps the percentages, so P and K drop too. If the loss is mostly water, should percentages rise instead?
- [ ] **Step 7: Update `about_project.md`.** Reduce the todo item to: "**Agronomist review:** get the values in `docs/agronomist-review-fertilizer.md` confirmed and enter them as a reviewed policy." Do not mark it done.
- [ ] **Step 8: Commit** `feat(fertilizer): QA limits and nitrogen loss per organization`

---

### Task 2: Block nutrient balance

**Files:**
- Create: migration `014`, `NutrientBalanceService.java`
- Modify: `NutrientController.java`, `FertilizerDtos.java`, `FertilizerMath.java`
- Test: `FertilizerMathTest.java`, `NutrientApiTest.java`

**Interfaces**
- Consumes: `FertilizerPolicyService.inForce`, `FertilizerPolicy.nLossPct`
- Produces:

```java
// FertilizerMath
static BigDecimal afterLoss(BigDecimal kg, BigDecimal lossPct);
record Npk(BigDecimal n, BigDecimal p, BigDecimal k) { static final Npk ZERO; Npk plus(Npk o); Npk minus(Npk o); }
// NutrientBalanceService
Npk netCredits(UUID farmId, UUID organizationId, UUID blockId, LocalDate from, LocalDate to); // inclusive, N after loss
Npk entries(UUID farmId, UUID blockId, String kind, LocalDate from, LocalDate to);            // inclusive, not voided
List<BlockBalanceDto> balances(UUID farmId, UUID organizationId, LocalDate asOf);             // every block of the farm
```

`BlockBalanceDto`: `blockId`, `asOf`, `status` (`OK` or `NO_BASELINE`), `baselineDate`, `baseline`, `homemade`, `nitrogenLostKg`, `purchased`, `removed`, `closing`. The mass fields are `Npk`; `baseline` and `closing` are null without a baseline.

**Schema `014`:** `block_nutrient_entries` with `id`, `seq` identity, `farm_id`, `block_id` (composite key to `blocks(id, farm_id)`), `kind` (`soil_baseline`, `purchased_input`, `crop_removal`, `void`), `entry_date`, `n_kg`, `p_kg`, `k_kg` (all >= 0), `voids_entry_id` (unique, set only for `void`), `note`, `recorded_by`, `created_at`. Append-only, RLS select for `field_operator`.

**Rule:** the baseline is the newest non-voided `soil_baseline` on or before `asOf` (then highest `seq`). It counts as measured at the start of its day, so same-day movements are included.

$$\text{closing} = \text{baseline} + \text{homemade (net)} + \text{purchased} - \text{removed}$$

Without a baseline the movement totals cover all dates up to `asOf`. Closing may go below zero: that shows a missing entry, so do not clamp it.

**API:** `GET .../fertilizer/nutrient-balances?asOf=` (default today); `GET .../nutrient-entries?blockId=`; `POST .../nutrient-entries` and `POST .../nutrient-entries/{id}/void`, both accepting `Idempotency-Key` the same way `transfer` does.

- [ ] **Step 1: Write tests.** Moving 100 kg from the `newBatch()` recipe credits raw 1.6875 / 3.625 / 1.125 kg.
  - `afterLoss_roundsHalfUp`: `afterLoss(1.6875, 30)` is `1.1813`; loss 0 returns the same mass.
  - `balanceAddsUp`: baseline 10/10/10 today, move 100 kg, purchased 5/0/0, removal 2/1/1 gives closing 14.1813 / 12.625 / 10.125, `nitrogenLostKg` 0.5062, status `OK`.
  - `noBaseline_noClosing`: status `NO_BASELINE`, `closing` null, `homemade.n` 1.1813.
  - `backdatedPolicyCorrectsOldCredits`: loss 50 effective before the credit date gives `homemade.n` 0.8438; the stored credit row is still 1.6875.
  - `voidedBaselineFallsBack`: two baselines, void the newer, the older is used. Voiding twice gives 409; voiding a `void` row gives 400.
  - `otherFarmsBlockIsRefused` with `OTHER_FARM_BLOCK`: 403. `futureEntryDate`: 400.
  - `retryPostsOnce`: same key twice leaves one row.
- [ ] **Step 2: Run, expect failure:** `mvn -q test -Dtest='FertilizerMathTest,NutrientApiTest'`
- [ ] **Step 3: Implement.** `nitrogenLostKg` = raw N − net N. Resolve the policy once per distinct credit date, not once per credit. Load blocks, credits and entries with one query each for the farm.
- [ ] **Step 4: Run again, expect pass and 0 skipped.**
- [ ] **Step 5: Update `about_project.md`:** new section, table row for `014`, remove the "Soil NPK balance module" todo, and add these todos: link inventory issues to blocks; crop removal from harvest weight.
- [ ] **Step 6: Commit** `feat(fertilizer): nutrient balance per block`

---

### Task 3: Season plan and coverage

**Files:**
- Create: migration `015`, `NutrientPlanService.java`
- Modify: `NutrientController.java`, `FertilizerDtos.java`
- Test: `NutrientApiTest.java`

**Interfaces**
- Consumes: `NutrientBalanceService.netCredits`, `.entries`, `FertilizerPolicyService.inForce`, `FertilizerMath.share`, `.afterLoss`, `QaPolicy.expired`
- Produces:

```java
record PlanCoverageDto(UUID id, UUID blockId, String season, LocalDate startsOn, LocalDate endsOn, String status,
        Npk planned, Npk supplied, Npk held, Npk shortfall, boolean covered) {}
List<PlanCoverageDto> plans(UUID farmId, UUID organizationId, LocalDate asOf);
PlanCoverageDto coverage(UUID planId, LocalDate asOf);
```

**Schema `015`:** `block_nutrient_plans` with `id`, `farm_id`, `block_id` (composite key), `season` (1 to 80 characters), `starts_on`, `ends_on` (not before `starts_on`), `n_kg`, `p_kg`, `k_kg` (>= 0, at least one > 0), `status` (`active`, `cancelled`), `created_by`, `created_at`, `updated_at`. Add `exclude using gist (block_id with =, daterange(starts_on, ends_on, '[]') with &&) where (status = 'active')`; `btree_gist` is already installed. RLS select for `field_operator`.

**Rules**
- `supplied` = net credits + `purchased_input` entries dated inside the season.
- `held` = for each active `internal_block` hold of the block, (`quantity` − `fulfilled_quantity`) × the batch's estimated %, N after the loss in force on `asOf`.
- A hold counts when its batch is not `DEPLETED` and its latest QA log is not expired. `CURING` and `QA_HOLD` batches count: holding them early is normal planning.
- A hold with `needed_by` counts for the plan whose season contains that date. Without `needed_by` it counts for the block's earliest active plan with `ends_on >= asOf`, and for no other plan.
- `shortfall` = max(0, planned − supplied − held) per nutrient. `covered` = all three are 0.

**API:** `GET .../fertilizer/nutrient-plans`, `POST .../nutrient-plans`, `POST .../nutrient-plans/{id}/cancel`.

- [ ] **Step 1: Write tests** (100 kg gives net N 1.1813, P 3.625, K 1.125)
  - `holdCoversThePlan`: plan 1/3/1 with a 100 kg hold: covered. Plan 2/3/1: `shortfall.n` 0.8187, not covered.
  - `partlyTransferredHoldIsNotCountedTwice`: hold 100, transfer 40 against it: `supplied.p` 1.45, `held.p` 2.175.
  - `transferBeforeThePlanWasMadeCounts`: move first, then create a plan whose dates include today.
  - `expiredBatchHoldDoesNotCount`: newest QA log expired yesterday, `held` is 0.
  - `releasedHoldDoesNotCount`.
  - `undatedHoldCountsForOnePlanOnly`: current and next season plans; only the current one gets it.
  - `overlappingPlanIsRefused`: 409; after cancelling the first, the same request gives 201.
  - `onlyManagersPlan`: supervisor 403. Another farm's block: 403.
- [ ] **Step 2: Run, expect failure:** `mvn -q test -Dtest=NutrientApiTest`
- [ ] **Step 3: Implement.** Check overlap in the service for a clear 409 message; when two requests race, catch the constraint's `DataIntegrityViolationException` in the service and throw `ConflictException` (`ApiExceptionHandler` would otherwise answer 422).
- [ ] **Step 4: Run again, expect pass and 0 skipped.**
- [ ] **Step 5: Update `about_project.md`** (section and table row; keep the todo until Task 4).
- [ ] **Step 6: Commit** `feat(fertilizer): season nutrient plan per block`

---

### Task 4: Shortfall alert

**Files:**
- Create: `NutrientPlanAlerts.java`
- Modify: `frontend/src/i18n/{en,id}.ts`, `frontend/src/lib/alertText.ts`, `frontend/src/lib/format.ts`, `mobile/lib/features/alerts/alert_text.dart`, `mobile/lib/core/theme/enum_formatter.dart`, `mobile/lib/l10n/app_{en,id}.arb` and the generated localization files
- Test: `NutrientApiTest.java`, `frontend/src/lib/alertText.test.ts` (new), `mobile/test/alerts_role_widget_test.dart`

**Interfaces**
- Consumes: `NutrientPlanService.coverage`
- Produces: alert code `NUTRIENT_PLAN_SHORT`; `void sweep(LocalDate today)`; `details` keys `planId`, `blockId`, `blockCode`, `season`, `startsOn`, `shortN`, `shortP`, `shortK`

**Rules:** copy the structure of `FertilizerExpiryAlerts`: target query, one transaction per target, dedup key `farmId:code:planId`, no repeat count on the same day. Lock the plan row. Run daily at 05:40, only with `bumi.jobs.enabled`. Fire from 30 days before `starts_on` (`bumi.fertilizer.plan-warning-days`) through `ends_on` while not covered. Severity is always `WARNING`. Resolve when the plan is covered, cancelled or over.

**Wording** (show only nutrients that are short)

| | English | Bahasa Indonesia |
|---|---|---|
| Title | Fertilizer Plan Short | Rencana Pupuk Kurang |
| Body | Block {blockCode}, {season}: still short {amounts}. Hold more fertilizer for this block. | Blok {blockCode}, {season}: masih kurang {amounts}. Sisihkan lebih banyak pupuk untuk blok ini. |

- [ ] **Step 1: Write backend tests:** 31 days before the start gives no alert; 30 days gives one `WARNING` with null `zone_id`; two sweeps in a day keep `occurrence_count` 1; adding a big enough hold resolves it; cancelling resolves it; the day after `ends_on` resolves it.
- [ ] **Step 2: Write web and mobile text tests** in both languages, with only N short: the text contains `N` and the localized number, and no `P` or `K` amount.
- [ ] **Step 3: Run all three, expect failure:** `mvn -q test -Dtest=NutrientApiTest`; `npx vitest run alertText`; `flutter test test/alerts_role_widget_test.dart`
- [ ] **Step 4: Implement**, then `flutter gen-l10n`.
- [ ] **Step 5: Run all three again, expect pass.**
- [ ] **Step 6: Update `about_project.md`:** remove the "Block nutrient plan" todo, add the job to the schedule table.
- [ ] **Step 7: Commit** `feat(fertilizer): warn when a block's nutrient plan is short`

---

### Task 5: Web screens

**Files:**
- Create: `frontend/src/components/NutrientPanel.tsx`, `frontend/src/lib/nutrients.ts`, `frontend/src/components/NutrientPanel.test.tsx`
- Modify: `FertilizerPanel.tsx` (render `NutrientPanel` below the credits table), `api/client.ts`, `types/api.ts`, `i18n/{en,id}.ts`, `lib/fertilizer.ts`
- Test: also `backend/.../ContractTest.java` if it lists DTO and type pairs

**Interfaces**
- Consumes: the Task 1 to 3 endpoints; `ApiForm`, `TableCard`, `Notice`, `SegmentedTabs`, `Button`, `EmptyState`
- Produces: `<NutrientPanel farm={Farm} blocks={[string, string][]} locale={Locale} reload={number} />`; `NUTRIENT: Record<'entry' | 'plan' | 'policy', { role: Role; fields: FieldSpec[] }>`, shaped like `FERT`

**Behavior**
- **Balance table:** block, baseline date, homemade net N/P/K, nitrogen lost, purchased, removed, closing. `NO_BASELINE` shows "No soil baseline" / "Belum ada data awal tanah", never 0.
- **Plan table:** block, season, planned, supplied, held, short, and a covered/short label in words, not color only. Managers get a cancel button with a confirm.
- **Forms by role:** entry (supervisor), plan and policy (manager). Field labels say "kg for the whole block". The policy form starts from the current values.
- **Entries list** for the chosen block, with a void button and a confirm.
- **Notice while the policy is unreviewed:** "QA limits and nitrogen loss are starting values. An agronomist has not confirmed them." / "Batas QA dan kehilangan nitrogen masih nilai awal. Belum dikonfirmasi agronom."
- **Label:** homemade figures always carry the existing estimated wording.

- [ ] **Step 1: Write `NutrientPanel.test.tsx`:** every form renders in both languages with no raw `nutrient.` key; a `NO_BASELINE` row shows the words and no `0`; a short plan shows its shortfall; the notice shows for an unreviewed policy and is absent for a reviewed one. Export the two tables as components that take rows, since tests here use `renderToString`, which runs no effects.
- [ ] **Step 2: Run, expect failure:** `npx vitest run NutrientPanel`
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run in parallel, expect pass:** `npx vitest run`, `npm run build`, `mvn -q test -Dtest=ContractTest`
- [ ] **Step 5: Check in a browser** against the scratch database, in both languages: set a baseline, move fertilizer, see closing change; make a plan too big, see it short; hold more, see it covered.
- [ ] **Step 6: Update `about_project.md`** with the screens and what was not checked.
- [ ] **Step 7: Commit** `feat(web): nutrient balance, plan and policy screens`

---

### Final check

- [ ] Run together: `cd backend && mvn test` with the scratch database, `cd frontend && npx vitest run && npm run build`, `cd mobile && flutter analyze && flutter test`. Report skipped DB tests as skipped, not passed.
- [ ] "Fertilizer follow-ups" in `about_project.md` holds only the agronomist confirmation and the new later items.

## Left out

- Mobile entry screens; mobile only shows the alert.
- Leaching, mineralization over time and stage uptake (F4 `flora.npk@1`).
- Purchased fertilizer from inventory issues, and removal computed from harvest weight.
- Web sale dispatch (already listed as a gap elsewhere in `about_project.md`).
