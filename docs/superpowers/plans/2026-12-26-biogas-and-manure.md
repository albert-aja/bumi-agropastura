# Biogas and Manure Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Record manure per pen, run it through a digester or straight into a fertilizer batch, log gas and electricity, and always know how much manure is left and where each batch came from.

**Architecture:** A new `manure` backend package owns manure lots, an append-only movement ledger, digesters and gas logs. Every lot is also a `trace_lots` row, so the existing `sourceTraceLotId` on a fertilizer recipe line becomes a real stock draw. Digestate (what comes out of the digester) is just another manure lot, so batches use it the same way.

**Tech Stack:** Java / Spring Boot, `JdbcTemplate`, Postgres 16 (Supabase migrations), React + TypeScript + Vitest, Flutter.

**Spec:** No separate spec. The source is `about_project.md` §4, "Biogas and manure: pen manure and energy log feeding fertilizer batches", with §2.21 (fertilizer) and §2.34 (its web screen). The decisions below fill the gaps.

## Resume here

Stopped on 2026-12-26 to save usage limit; **completed on 2026-12-28**. Tasks 1–5 are done on `main`. Live browser, real-phone, and Docker DB re-run remain unverified in this environment.

| Task | State | Commits |
|---|---|---|
| 1 Manure lots and stock | done, reviewed | `fc1214f`, `d6b49bd`, `20dbd4a` |
| 2 Batches draw from lots | done, reviewed | `7f3d485`, `437aa00` |
| 3 Digesters, digestate, gas log | done, reviewed | `6d59767` |
| 4 Web screen | done, reviewed, tested (`ManurePanel.test.tsx`, `ContractTest`, `vitest`, `vite build`) | `6d1baf1` + review fixes (`badRange` notice) |
| 5 Phone entry (offline) | done, tested (`manure_test.dart`, `l10n_parity_test.dart`, `flutter analyze`) | working tree (2026-12-28) |

**What was checked**

- Tasks 1-3: 85 biogas, manure and fertilizer tests passed, none skipped, on the branch **before** `main` was merged in.
- Task 4: only the web build passed. No web test was written or run. The four new `ContractTest` pairs were never compiled or run.
- After the two merges of `main`: no test run at all. The second merge brought in the fertilizer follow-ups, with hand-resolved conflicts in `FertilizerBatchService.java`, `client.ts` and `FertilizerPanel.tsx`.
- The full backend suite has never completed for this work. An early run of four classes had 2 `ContractTest` failures about `FireController` `/patrols`, in files this work did not touch.
- Nothing was tried in a browser or on a phone.

**Do these first, in order**

1. Run the backend suite against a fresh database (commands below), then `npm --prefix frontend test` and `npm --prefix frontend run build`.
2. Review Task 4 (`git diff 10657ff 6d1baf1`). A review was started and stopped before it reported.
3. Write `frontend/src/components/ManurePanel.test.tsx` (Task 4 steps below).
4. Try the Manure tab (Livestock page) and a fertilizer batch with a lot in a browser.
5. Task 5.

**Known gaps, none blocking**

- Web: leaving the Manure tab clears a half-filled form and its retry key; check this cannot record the same manure twice. A "from" date after "to" empties the totals with no message.
- A batch cannot be cancelled, so a wrong draw cannot go back into the lot. The typed `unitCost` applies to `quantity`, not `drawQuantity`.
- `startedOn` is checked against the server's day, so before 07:00 WIB a batch dated today is refused on a UTC server.
- Two digesters feeding each other's digestate on one day can record a trace loop. Digestate fed back into its own digester gets no origin link.
- A digester can be retired with a date older than its records.
- Missing tests: lock order for a batch on two lots, other-farm cases for log void, digester list and feed, the first and last day of a summary, two requests on one digester.

**Commands** (Git Bash, from the repository root; on Windows `mvn` may only be the one inside IntelliJ)

```bash
BUMI_PG_NAME=bumi-pg-manure BUMI_PG_PORT=55434 bash scripts/scratch-db.sh
source scripts/scratch-db.env
export BUMI_IT_DB_URL='jdbc:postgresql://localhost:55434/postgres?stringtype=unspecified'
mvn -f backend/pom.xml test
```

Tests that need the database skip silently without these variables. Skipped is not a pass.

For a browser try without a Supabase project: start the API with `SUPABASE_JWT_SECRET` set to any 32+ character test value, and point `VITE_SUPABASE_URL` at a small local server that answers `/auth/v1/token` with an HS256 token (`aud` = `authenticated`, `sub` = a seed user id such as `b0000000-0000-0000-0000-000000000003` for `supervisor@bumi.test`).

**Choices made where this plan was silent**

- Retire takes `{retiredOn}`, not after the farm's today; a second retire is 409.
- A feed that arrives after its digestate was recorded still adds the origin link.
- Origin links from a digester carry no quantity. Lock order is digester first, then lot.
- Gas m³ and kWh round half up to 3 decimals, gas per fed kg to 4.
- Manure is §2.73 in `about_project.md`. The migration is `040`.

## How it flows

```
Pen ──collect──> Manure lot ──────────────recipe line──> Fertilizer batch ──> Block
                     │                                        ▲
                     └──feed──> Digester ──> Digestate lot ───┘
                                   │
                                   └──> Gas and electricity log
```

## What exists today

- Recipe lines already have source kind `internal_manure` and an optional `sourceTraceLotId`. The server only checks that the lot is on the farm. It takes no stock, and the web form never sends the field.
- Pens, herds and quarantine holds exist (`014`, `017`). Nothing records manure.
- There is no digester, gas or kWh record anywhere.
- `trace_lots.lot_kind` already allows `livestock_output`; `trace_lot_edges` already links lots to batches.

## Decisions (please check these)

1. **Energy does not change batch cost. (Confirmed by the user, 2026-12-26: log only.)** Gas and kWh are logged and reported per digester. The log reaches a batch only through the digestate lot. Lowering batch cost by energy value needs a price per m³ and per kWh, and a rule for sharing it. That can be added later without changing these tables.
2. **One collection is one lot.** One pen, one date, one form (solid in kg, liquid in L).
3. **Lots are used up.** A recipe line that names a lot takes from it. A lot cannot go below zero. Lines without a lot still work as today.
4. **Quarantined manure is held.** Manure from a quarantine pen, or from a pen holding a quarantined herd, cannot go to a batch or digester until a manager releases it with a reason.
5. **N/P/K on a lot is optional.** Known values fill the recipe line when the user leaves it blank. Unknown stays unknown on the lot; the batch still counts it as 0, as today, and the web form says so.
6. **No guessed manure amounts.** The app does not estimate kg per head. Each amount is marked `measured` or `estimated` by the person.
7. **Digestate traces back** to every lot fed in the digester's retention days before it was taken out. A digester mixes its content, so this is "may contain", not an exact share.
8. **Mistakes are voided, not edited.** An untouched lot or a gas entry can be voided with a reason.
9. **No row in `internal_transfers`** for manure going to a batch. The batch to block transfer already writes one; two would double count. H2 can add it later.

## Not in this plan

Gas meters over IoT, energy price and savings, methane or carbon credits, low-gas alerts, manure sales, `circular.compost@1` (F7), and spreading raw manure straight onto a block.

## Global Constraints

- All writes go through the Java API; RLS on new tables grants `select` only, to `field_operator` of the farm.
- Ledger rows use the `forbid_mutation()` trigger. Lots, digesters and gas logs may change only in the columns named in Task 1 and Task 3.
- `/manure/**` and `/biogas/**` need module `livestock`. Writes need scope `livestock`. Fertilizer endpoints keep module and scope `inventory`.
- Roles: record collection, feeding, digestate, gas: `FIELD_OPERATOR`. Create digester, discard, void: `SUPERVISOR`. Release a held lot: `MANAGER`.
- Quantities are `numeric(14,4)`, `RoundingMode.HALF_UP` at 4 decimals. A missing value is `null`, never 0.
- "Today" is the farm's day (`farms.timezone`), not the server's. Do not use `@PastOrPresent` on new dates.
- Field records carry a client UUID `id`. Same id with same content returns the first result; same id with other content is `409`.
- UI text lives only in `frontend/src/i18n/{en,id}.ts` and `mobile/lib/l10n/app_{en,id}.arb`, in both languages.
- After every task, update `about_project.md` with a detailed section. After the last task, remove the todo item.

## Before starting

- `feat/new-web-menus` had many uncommitted files on 2026-12-26, including `en.ts`, `id.ts`, `api.ts`, `client.ts`, `about_project.md` and the phone language files. Land that first, then branch `feat/biogas-manure` in a new worktree.
- **Order with other plans:** the fertilizer follow-ups plan also edits `FertilizerBatchService` and `FertilizerController`; the vaccination plan also edits the Livestock page. Start Task 2 after the first and Task 4 after the second, or expect merge conflicts.
- **Migration number:** `040`. In `main`.
- DB tests skip silently without a database. `scripts/scratch-db.sh` **deletes and recreates** its container, so use your own (Git Bash), and rerun it after changing the migration:

```bash
export BUMI_PG_NAME=bumi-pg-manure BUMI_PG_PORT=55434
bash scripts/scratch-db.sh && source scripts/scratch-db.env
# scratch-db.env hardcodes port 55432, so point the tests at the new container
export BUMI_IT_DB_URL='jdbc:postgresql://localhost:55434/postgres?stringtype=unspecified'
```

## Review Focus

1. **Two people use the same lot at once:** one succeeds, the other gets `409`; stock never goes below zero. (Task 2)
2. **Early morning in Indonesia while the server is still on yesterday (UTC):** a record dated today is accepted. (Task 1)
3. **Quarantine entered late, after the manure was collected:** the lot is held from then on. (Task 1)
4. **Solid manure into a liquid batch:** the lot drops in kg while the recipe stays in L. (Task 2)
5. **Phone sends the same record twice after losing signal:** one lot, one movement. (Task 1, Task 5)

## File map

| File | Role |
|---|---|
| `supabase/migrations/040_manure_and_biogas.sql` | all four tables, guards, RLS |
| `manure/ManureDtos.java` | requests and responses |
| `manure/ManureLotService.java` | lots, stock, holds, void |
| `manure/BiogasService.java` | digesters, digestate, gas log, summary |
| `manure/ManureController.java` | all new endpoints |
| `fertilizer/FertilizerBatchService.java`, `FertilizerDtos.java` | recipe line draws from a lot |
| `frontend/src/components/ManurePanel.tsx`, `frontend/src/lib/manure.ts` | web tab and form specs |
| `mobile/lib/features/ops/ops_forms.dart` | three new field actions |

Java paths are under `backend/src/main/java/com/bumi/agropastura/`, tests under `backend/src/test/java/com/bumi/agropastura/`.

---

### Task 1: Manure lots and stock

**Files:**
- Create: `supabase/migrations/040_manure_and_biogas.sql`, `manure/ManureDtos.java`, `manure/ManureLotService.java`, `manure/ManureController.java`
- Test: `manure/ManureApiTest.java` (same setup as `FertilizerApiTest`: `@Transactional`, `BUMI_IT_DB_URL`, farm ALPHA users)

**Interfaces:**
- Produces, in `ManureLotService`:
  - `UUID collect(UUID farmId, UUID orgId, UUID user, CollectRequest r)`
  - `List<LotDto> lots(UUID farmId, boolean onlyAvailable)`
  - `BigDecimal draw(UUID farmId, UUID lotId, UUID movementId, String kind, BigDecimal quantity, UUID referenceId, LocalDate on, String reason, UUID user)`: locks the lot, checks it, posts the negative movement, returns what is left
  - `void release(UUID farmId, UUID lotId, String reason, UUID user)`, `void voidLot(UUID farmId, UUID lotId, String reason, UUID user)`
  - `LocalDate farmToday(UUID farmId)`
- DTOs:
  - `CollectRequest(UUID id, UUID penId, LocalDate collectedOn, String form, BigDecimal quantity, String basis, BigDecimal nPct, BigDecimal pPct, BigDecimal kPct, String note)`
  - `LotDto(UUID id, UUID traceLotId, String lotCode, String kind, UUID penId, UUID digesterId, LocalDate collectedOn, String form, String uomCode, BigDecimal quantity, BigDecimal onHand, String basis, BigDecimal nPct, BigDecimal pPct, BigDecimal kPct, boolean held, boolean voided, String note)`

**Tables:**

```sql
create table biogas_digesters (
    id uuid primary key default gen_random_uuid(),
    farm_id uuid not null references farms(id),
    code text not null check (length(btrim(code)) between 1 and 40),
    name text not null check (length(btrim(name)) between 1 and 120),
    volume_m3 numeric(10,2) check (volume_m3 > 0),
    retention_days int not null check (retention_days between 1 and 365),
    retired_on date,
    created_by uuid not null,
    created_at timestamptz not null default now(),
    unique (farm_id, code), unique (id, farm_id)
);

create table manure_lots (
    id uuid primary key,                                  -- client id
    farm_id uuid not null references farms(id),
    kind text not null check (kind in ('manure', 'digestate')),
    pen_id uuid, digester_id uuid,
    collected_on date not null,
    form text not null check (form in ('solid', 'liquid')),
    uom_code text not null references uom_definitions(code),
    quantity numeric(14,4) not null check (quantity > 0),
    basis text not null check (basis in ('measured', 'estimated')),
    n_pct numeric(7,4) check (n_pct between 0 and 100),
    p_pct numeric(7,4) check (p_pct between 0 and 100),
    k_pct numeric(7,4) check (k_pct between 0 and 100),
    held_at_collection boolean not null default false,
    released_at timestamptz, released_by uuid, release_reason text,
    voided_at timestamptz, voided_by uuid, void_reason text,
    trace_lot_id uuid not null unique references trace_lots(id),
    note text,
    recorded_by uuid not null,
    created_at timestamptz not null default now(),
    foreign key (pen_id, farm_id) references livestock_pens(id, farm_id),
    foreign key (digester_id, farm_id) references biogas_digesters(id, farm_id),
    unique (id, farm_id),
    check ((kind = 'manure' and pen_id is not null and digester_id is null)
        or (kind = 'digestate' and digester_id is not null and pen_id is null)),
    check ((form = 'solid' and uom_code = 'kg') or (form = 'liquid' and uom_code = 'L'))
);

create table manure_movements (                           -- append-only; on hand = sum(quantity)
    id uuid primary key,
    farm_id uuid not null,
    lot_id uuid not null,
    kind text not null check (kind in ('collected', 'to_fertilizer', 'to_digester', 'discarded', 'voided')),
    quantity numeric(14,4) not null,
    moved_on date not null,
    reference_id uuid,                                    -- batch or digester
    reason text,
    recorded_by uuid not null,
    created_at timestamptz not null default clock_timestamp(),
    foreign key (lot_id, farm_id) references manure_lots(id, farm_id),
    check ((kind = 'collected' and quantity > 0) or (kind <> 'collected' and quantity < 0)),
    check (kind not in ('to_fertilizer', 'to_digester') or reference_id is not null),
    check (kind not in ('discarded', 'voided') or length(btrim(reason)) > 0)
);

create table biogas_logs (
    id uuid primary key,                                  -- client id
    farm_id uuid not null,
    digester_id uuid not null,
    logged_on date not null,
    gas_m3 numeric(12,3) check (gas_m3 >= 0),
    electricity_kwh numeric(12,3) check (electricity_kwh >= 0),
    gas_use text check (gas_use in ('cooking', 'generator', 'heating', 'flared', 'other')),
    note text,
    voided_at timestamptz, voided_by uuid, void_reason text,
    recorded_by uuid not null,
    created_at timestamptz not null default now(),
    foreign key (digester_id, farm_id) references biogas_digesters(id, farm_id),
    check (num_nonnulls(gas_m3, electricity_kwh) > 0)
);
```

Add indexes on `manure_lots (farm_id, collected_on desc)`, `manure_movements (lot_id)`, `manure_movements (reference_id, moved_on)` and `biogas_logs (digester_id, logged_on)`. Guard triggers copy the `guard_lvs_grazing` pattern: no delete anywhere; `manure_lots` may set the `released_*`/`release_reason` and `voided_*`/`void_reason` groups once each; `biogas_logs` may set its void group once; `biogas_digesters` may set `retired_on` once.

**Endpoints** (`/api/v1/farms/{farmId}`): `POST /manure/lots` (201), `GET /manure/lots?available=true|false`, `POST /manure/lots/{id}/release`, `/void`, `/discard`. Bodies: `{reason}`; discard takes `{id, quantity, movedOn, reason}`.

**Rules:**
- `lot_code` is `M-<pen code>-<yyyyMMdd>-<first 8 hex of id>`. The trace lot is `livestock_output`, origin domain `livestock`, status `quarantined` when held, else `active`.
- `held` = not released, and either `held_at_collection`, or the pen is a quarantine pen, or a herd now in that pen has a hold covering the farm day `collected_on`. Compute `held_at_collection` with the same check at save time. Known limit: a late hold on a herd that has already left the pen is missed; write this in `about_project.md`.
- `draw` refuses with `409`: held, voided, not enough left. With `400`: `on` before `collected_on` or after the farm's today. A lot of another farm is access denied. Discarding a held lot is allowed.
- Void is `409` once any movement other than `collected` exists. When nothing is left, the trace lot becomes `consumed`; a voided one becomes `voided`.

- [x] **Step 1: Write failing tests in `ManureApiTest`**

| Test | Asserts |
|---|---|
| `collect_createsLotTraceAndStock` | operator posts 120 kg solid: `201`; list shows `onHand` 120, `uomCode` `kg`, `held` false; one `trace_lots` row of kind `livestock_output` |
| `collect_sameIdTwice_oneLot` | second equal post `201`, same id, one lot, one movement; changed quantity `409` |
| `collect_usesFarmDay` | with a fixed `Clock` at `2026-03-01T23:30Z`, farm in `Asia/Jakarta`: `2026-03-02` accepted, `2026-03-03` is `400` |
| `collect_fromQuarantinePen_isHeld` | seed pen `Q1`: `held` true; discard of 5 is `200` |
| `lateQuarantine_holdsLot` | collect from a normal pen, then insert a hold starting the day before: `held` becomes true |
| `release_needsManagerAndReason` | supervisor `403`; blank reason `400`; manager `200`, `held` false |
| `discard_moreThanLeft_409` | 121 of 120 is `409`; `onHand` still 120 |
| `void_onlyWhenUntouched` | untouched `200` and missing from `available=true`; after a discard `409` |
| `otherFarmPen_denied` and `rls_readOnly` | another farm's pen `403`; `authenticated` role cannot insert into any new table |

- [x] **Step 2: Run, expect failure:** `mvn -f backend/pom.xml test -Dtest=ManureApiTest` → fails on missing endpoints (not "skipped"; if skipped, the database variables are missing).
- [x] **Step 3: Write the migration, service, DTOs and controller.** Inject the existing `java.time.Clock` bean (already used by `FireQueryService`).
- [x] **Step 4: Rerun the scratch script and the tests, expect all green.**
- [x] **Step 5: Update `about_project.md`, then commit** `feat(manure): record pen manure as traceable stock`.

---

### Task 2: Fertilizer batches draw from lots

**Files:**
- Modify: `fertilizer/FertilizerDtos.java` (`BomLineRequest`), `fertilizer/FertilizerBatchService.java` (`create`)
- Test: `manure/ManureToBatchTest.java`; existing `FertilizerApiTest` must stay green

**Interfaces:**
- Consumes: `ManureLotService.draw(...)` and `LotDto` from Task 1.
- Produces: `BomLineRequest` gets a last field `BigDecimal drawQuantity` (optional, positive): how much leaves the lot, in the lot's unit. `quantity` keeps meaning "amount in the recipe, in the batch unit".

**Rules, for a line whose `sourceTraceLotId` belongs to a `manure_lots` row:**
- `sourceKind` must be `internal_manure`, else `400`.
- Units equal: `drawQuantity` defaults to `quantity`; sending a different value is `400`. Units differ: `drawQuantity` is required, else `400`.
- The lot's `collected_on` may not be after the batch's `startedOn`: `400`.
- Blank N/P/K is filled from the lot: $\text{line \%} = \dfrac{\text{draw} \times \text{lot \%}}{\text{quantity}}$. Above 100 is `400`. A typed value wins.
- The trace edge stores `drawQuantity` and the lot's unit, not the batch unit used today.
- All lots are drawn in the same transaction as the batch, in lot id order, so two batches cannot deadlock.
- A trace lot that is not manure behaves exactly as before.

- [x] **Step 1: Write failing tests in `ManureToBatchTest`**

| Test | Asserts |
|---|---|
| `solidBatch_drawsLot` | lot 1000 kg with N 1.5; line 900 with blank N: batch `201`, lot `onHand` 100, stored line `n_pct` 1.5, edge quantity 900 `kg` |
| `liquidBatch_fromSolidLot` | line `quantity` 200 L, `drawQuantity` 50, lot N 2.0: lot drops by 50, line `n_pct` 0.5, edge 50 `kg` |
| `liquidBatch_withoutDraw_400` | `400`, lot unchanged |
| `overdraw_rollsBackAll` | two lines, the second asks too much: `409`, no batch, first lot unchanged |
| `sameLotOnTwoLines` | 600 + 600 from 1000: `409`; 400 + 400: `201`, 200 left |
| `heldLot_409_thenReleased_201` | as named |
| `lotAfterBatchStart_400` | as named |
| `twoBatchesAtOnce_oneWins` | not `@Transactional`; two threads take 600 of 1000: statuses are exactly `201` and `409`, 400 left. Create a farm of its own; ledger rows cannot be deleted afterwards |

- [x] **Step 2: Run, expect failure:** `mvn -f backend/pom.xml test -Dtest=ManureToBatchTest`
- [x] **Step 3: Change `create`.** Look up manure lots for all lines first, draw after the batch row exists, with `reference_id` = batch id.
- [x] **Step 4: Run** `mvn -f backend/pom.xml test -Dtest='ManureToBatchTest,ManureApiTest,FertilizerApiTest,FertilizerMathTest'`, expect all green.
- [x] **Step 5: Update `about_project.md` (§2.21 too), then commit** `feat(fertilizer): draw manure lots into batches`.

---

### Task 3: Digesters, digestate and gas log

**Files:**
- Create: `manure/BiogasService.java`
- Modify: `manure/ManureDtos.java`, `manure/ManureController.java`
- Test: `manure/BiogasApiTest.java`

**Interfaces:**
- Consumes: `ManureLotService.draw(...)`, `farmToday(...)`.
- Produces:
  - `DigesterRequest(String code, String name, BigDecimal volumeM3, int retentionDays)`, `DigesterDto(UUID id, String code, String name, BigDecimal volumeM3, int retentionDays, LocalDate retiredOn)`
  - `FeedRequest(UUID id, UUID lotId, BigDecimal quantity, LocalDate fedOn)`
  - `DigestateRequest(UUID id, LocalDate collectedOn, String form, BigDecimal quantity, String basis, BigDecimal nPct, BigDecimal pPct, BigDecimal kPct, String note)`
  - `GasLogRequest(UUID id, LocalDate loggedOn, BigDecimal gasM3, BigDecimal electricityKwh, String gasUse, String note)`, `GasLogDto` = the same fields plus `boolean voided`
  - `BiogasSummaryDto(BigDecimal gasM3, BigDecimal electricityKwh, BigDecimal fedKg, BigDecimal fedL, BigDecimal digestateKg, BigDecimal digestateL, BigDecimal gasPerFedKg, int daysLogged)`

**Endpoints:** `GET|POST /biogas/digesters`, `POST /biogas/digesters/{id}/retire`, `/feeds`, `/digestate`, `GET|POST /biogas/digesters/{id}/logs?from&to`, `POST /biogas/logs/{id}/void`, `GET /biogas/digesters/{id}/summary?from&to`.

**Rules:**
- A feed is a `to_digester` movement; its reference is the digester. There is no second feed table.
- Digestate creates a `manure_lots` row of kind `digestate`, code `D-<digester code>-<yyyyMMdd>-<8 hex>`, and one `processed_into` edge per lot fed between `collectedOn - retentionDays` and `collectedOn`, inclusive. No feed in that window: saved, with no edges.
- A retired digester refuses new feeds, digestate and logs dated after `retiredOn` with `409`; late records from before are accepted.
- Summary: from and to are inclusive, at most 366 days. A sum with no values is `null`. `gasPerFedKg` is `null` when gas is unknown, nothing was fed in kg, or anything was fed in L in the period. Voided logs never count. Name it "gas per kg fed in this period" on screen; gas lags feeding, so short periods mislead.

- [x] **Step 1: Write failing tests in `BiogasApiTest`**

| Test | Asserts |
|---|---|
| `feed_drawsLot` | 80 of 120 kg fed: lot has 40; same id again leaves 40 |
| `heldLot_cannotBeFed` | `409` |
| `digestate_tracesFedLots` | retention 30: lots fed 5 and 30 days before get an edge, 31 days does not |
| `digestate_goesIntoBatch` | digestate lot 500 L used by a liquid batch: `201`; walking `trace_lot_edges` up from the batch reaches the pen lot |
| `gasLog_needsOneValue` | both blank `400`; only kWh `201` |
| `summary_math` | fed 200 kg, gas 6 + 4 m³: `gasM3` 10, `gasPerFedKg` 0.05, `electricityKwh` null, `daysLogged` 2; after voiding the 4: `gasM3` 6 |
| `summary_mixedUnits_noRatio` | add a feed in L: `gasPerFedKg` null |
| `retired_refusesLater_acceptsEarlier` | as named |
| `roles` | operator cannot create a digester or void a log (`403`) |

- [x] **Step 2: Run, expect failure:** `mvn -f backend/pom.xml test -Dtest=BiogasApiTest`
- [x] **Step 3: Write `BiogasService` and the endpoints.**
- [x] **Step 4: Run** the Task 2 command plus `BiogasApiTest`, expect all green.
- [x] **Step 5: Update `about_project.md`, then commit** `feat(biogas): digesters, digestate and gas log`.

---

### Task 4: Web screen

**Status:** code committed in `6d1baf1`. Tests and review still open, so the steps stay unticked. See "Resume here".

**Files:**
- Create: `frontend/src/components/ManurePanel.tsx`, `frontend/src/components/ManurePanel.test.tsx`, `frontend/src/lib/manure.ts`
- Modify: `LivestockPanel.tsx`, `FertilizerPanel.tsx`, `lib/fertilizer.ts`, `api/client.ts`, `types/api.ts`, `i18n/en.ts`, `i18n/id.ts`; backend `ContractTest.java` (pairs for `LotDto`, `DigesterDto`, `GasLogDto`, `BiogasSummaryDto`)

**Interfaces:**
- Consumes: the endpoints above. TypeScript names: `ManureLot`, `Digester`, `GasLog`, `BiogasSummary`.
- Produces: `MANURE: Record<ManureAction, { role: Role; fields: FieldSpec[] }>` with `ManureAction = 'collect' | 'feed' | 'digestate' | 'gas' | 'digester' | 'discard' | 'release' | 'void'`, same shape as `FERT`.

```
Livestock   [Qurban] [Manure & biogas]

Manure in stock                                   [ ] show used up
Lot                     From        Date     Left        N/P/K
M-A1-20261220-3fa2b1c0  Pen A1      20 Dec   100 / 1000  1.5/–/–
M-Q1-20261221-90bb12aa  Pen Q1      21 Dec   60 / 60     –     HELD
D-D1-20261222-77ac01de  Digester 1  22 Dec   500 / 500   –

Digester [D1 v]   From [..] To [..]
Gas 10 m³ | Electricity – | Fed 200 kg | Gas per kg fed 0.05 m³

[Collect] [Feed digester] [Take out digestate] [Gas log] [More v]
```

- If the vaccination work already added tabs to the Livestock page, add one; otherwise add `SegmentedTabs` there.
- Fertilizer batch lines get `sourceTraceLotId` (optional select of available, not held lots; label = code, what is left, unit) and `drawQuantity` (optional). Help text: leave N/P/K blank to use the lot's values; unknown values count as 0.
- If the lot list is refused (no `livestock` module), the fertilizer page still works without the lot picker.
- `client.ts` sends `id: newKey()` once per form content, the same way `ApiForm` keeps its key.

- [x] **Step 1: Write failing tests:** `ManurePanel` renders in `en` and `id` with no raw `manure.` key; a held lot shows the held badge; `null` shows `—` and not `0`; an operator sees no release, void or digester action; the batch form body carries `sourceTraceLotId` and leaves out a blank `drawQuantity`.
- [x] **Step 2: Run, expect failure:** `npm --prefix frontend test -- ManurePanel`
- [x] **Step 3: Build the panel, client calls and both languages.** Bahasa terms: manure "kotoran ternak", digestate "digestat (ampas biogas)", digester "digester biogas", held "ditahan".
- [x] **Step 4: Run** `npm --prefix frontend test`, `npm --prefix frontend run build` and `mvn -f backend/pom.xml test -Dtest=ContractTest`, expect all green. *(Passed 2026-12-28: 68/68 web files 304/304 tests, build green, `ContractTest` 4/4. Browser check pending.)*
- [x] **Step 5: Update `about_project.md`, then commit** `feat(web): manure and biogas screen`.

---

### Task 5: Phone entry, offline

**Files:**
- Modify: `mobile/lib/features/ops/ops_forms.dart`, `ops_labels.dart`, `ops_screen.dart`, `mobile/lib/features/work/field_work_controller.dart`, `mobile/lib/core/network/api_client.dart`, the screen that lists livestock actions, `app_en.arb`, `app_id.arb` (then `flutter gen-l10n`)
- Test: `mobile/test/manure_test.dart`, existing `l10n_parity_test.dart`

**Interfaces:**
- Consumes: `POST /manure/lots`, `POST /biogas/digesters/{id}/feeds`, `POST /biogas/digesters/{id}/logs`.
- Produces: `OpsAction.manure`, `OpsAction.digesterFeed`, `OpsAction.gasLog`; `FieldKind.digester`, `FieldKind.manureLot`; cached docs `digester` and `manure_lot`.

**Rules:**
- Put the three actions **before `feed`** in the enum. `isLivestock` and `isEquipment` compare positions, and these actions are not herd events.
- Record groups: `manure` uses the pen id; `digesterFeed` and `gasLog` use the digester id.
- The queued record's `id` is the body `id`, so a resend is safe.
- Fields: manure = pen, date, form, quantity, basis, note. Feed = digester, lot, quantity, date. Gas = digester, date, gas m³, kWh, gas use, note; Save stays off until gas or kWh is filled.
- Cache digesters and lots inside the existing `livestock` scope and module check. Show the lot's last known stock with "as of last sync".
- A lot collected offline cannot be fed until it has synced. Say so in the empty lot list.
- Lot N/P/K, digestate, release and void stay on the web.

- [x] **Step 1: Write failing tests:** `buildRequest` gives the exact path and body for each action; `OpsAction.manure.isLivestock` and `.isEquipment` are false while `feed` and `engineHours` are unchanged; blank kWh is absent, not 0; held lots are not offered for feeding.
- [x] **Step 2: Run, expect failure:** `flutter test test/manure_test.dart` in `mobile/`
- [x] **Step 3: Build the forms, cache and both languages.**
- [x] **Step 4: Run** `flutter analyze` and `flutter test`, expect all green. *(Passed 2026-12-28: `manure_test.dart` 6/6, `l10n_parity_test.dart` 1/1, `flutter analyze` clean on touched files. Not tried on a real phone.)*
- [x] **Step 5: Finish `about_project.md`:** detailed section, new todo ideas below, remove "Biogas and manure" from the list. Commit `feat(mobile): manure and gas entry offline`.

---

## Ideas to add to the todo list when done

- Energy value: price per m³ and kWh by date, savings per month, optional credit to batch cost.
- Low-gas alert when gas per day falls well below the digester's own recent average.
- Manure per head per day by pen, to spot missed collections.
- Gas meter as an IoT device type.
- Direct spreading of raw manure or digestate on a block, with nutrient credit.
- QR label per manure lot.
