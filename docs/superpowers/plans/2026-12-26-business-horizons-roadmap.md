# Business horizons roadmap (H2 to H6)

Status: approved on 26 December 2026, with the proposed answers at the end. Gate 0 is active; H2 slices have not started.

## Resume checkpoint

- Current checkout is `main`, synced with `origin/main` (ahead 8 locally with fire watch follow-ups); migrations `028`, `029`, `031`, and `048`–`052` are present.
- Scope enforcement is **done**. Policy: `water`, `sensors`, `map` and `field_ops` added (migration `048`); `all` is unrestricted; existing explicit scope lists gain no new permissions.
- Verified against a scratch Postgres with every migration: the full server suite passed (1219 run, 0 failed, 49 skipped) after the older red tests were repaired on 26 December 2026.
- **Start Without SQL Slice A (setup wizard + getting-started checklist):** implemented, verified, and merged into local `main` (migration `054_setup_codes.sql`). Verified on no-seed DB (36/36 passed + CLI), seeded DB + regenerated `openapi.json` (63/63 passed), and web (`tsc`, `build`, `vitest`). Not tried in a browser (no local Supabase Auth stack). **Gate 0 is complete**.
- **H2 Slice 1 (Production Lots, D4):** implemented and verified on `feat/h2-production-lots` (`057_production_lots.sql`), integrated on `merge/h2-slices-1-2`.
- **H2 Slice 2 (Crews and Attendance, D5):** implemented and verified on `feat/h2-crews-attendance` (`058_crews_attendance.sql`), integrated on `merge/h2-slices-1-2`. Not tried in a browser or on a real phone.
- **H2 Slice 3 (Stock and Machine Cost, D5/D9):** implemented and verified on `feat/h2-stock-machine-cost` (`059_stock_machine_cost.sql`, stacked on `merge/h2-slices-1-2`, not merged/pushed). PostGIS 57 migrations + seeds OK; `StockMachineCostApiTest` 3/3, `ContractTest` 4/4, `OpenApiTest` 3/3, `InventoryApiTest` + `EquipmentApiTest` 27/27; web `tsc` 0 errors, `vitest` 258/258, `npm run build` passed. Not tried in a browser.
- **H2 Slice 4 (Circular Internal Transfers):** merged into local `main` (`e6e64d7`, `060_internal_transfers.sql`, `openapi.json` regenerated in `f88b12c`; tests skipped per user request).
- **H2 Slice 5 (Scouting and Health Records, D8):** built on `feat/h2-scouting-health` (`061_scouting_health.sql`, from `main` `f3830d5`, not merged/pushed). Java compiled + `ContractTest` 4/4, frontend `tsc` 0 errors / `vitest` 261/261 / `npm run build` pass. **Pending Docker Desktop:** migration `061` run, `HealthAuditApiTest`, `TransfersApiTest`, and `openapi.json` regen.
- **H2 Slice 6 (Plantation and Nursery, D2a):** built on `feat/h2-plantation-nursery` (`062_plantation_nursery.sql`, from `main` `f3830d5`, not merged/pushed). Java compiled + `ContractTest` 4/4, frontend `tsc` 0 errors / `vitest` 260/260 / `npm run build` pass. **Pending Docker Desktop:** migration `062` run, `PlantationApiTest`, and `openapi.json` regen.

This is a build order, not a task-by-task plan. Each slice below is one branch and gets its own short design and plan when its turn comes.

## Goal

Answer three questions for any farm, from real records:

1. What did we produce, and where did it come from?
2. What did it cost?
3. What did we earn?

H2 builds the records. H3 to H6 use them, so they cannot start first.

## What exists today

The initial review was made on `feat/new-web-menus`; the current resume checkout is `main` and includes the main-only compliance and event migrations.

| Area | Built | Missing |
|---|---|---|
| Crops (D2) | crop batches, growth stages, observations, palm harvest | plant age groups, nursery, hydroponic cycles, replanting |
| Work (D5) | work orders, checklists, reports, equipment logs, service reminders | crews, attendance, piece rate, contractors, fuel cost |
| Health (D8) | quarantine holds; pre-harvest and withdrawal locks (`029`, main only) | pest scouting, vet visits, audit evidence pack. Vaccination is planned separately |
| Harvest (D4) | harvest reports, palm entries | link from harvest to a lot, grading, rejects, plan against actual |
| Transfers | fertilizer to block, with cost, writes `internal_transfers` | residue to feed, by-product to feed, raw manure, shared resources, a general screen |
| Lots | tables `trace_lots`, `trace_lot_edges`; fertilizer code writes both | harvest and livestock lots |
| Money (D9) | cost on fertilizer batches and their transfers only | stock cost, labour cost, expenses, budgets, sales income |
| Events | outbox table; publisher and consumer log (`028`, main only) | events from harvest, stock and work |
| Switches | `post_production` and `commerce_b2b` exist | most switches turn nothing off, and there is no screen to change them |

## Decisions already made

- **No general ledger.** `about_project.md` says cost and margin only, with export to an external system. The older concept design (18 December, section 8) asks for double-entry books. This plan follows `about_project.md`.
- **Scope policy for Gate 0.** Add `water`, `sensors`, `map` and `field_ops`. Empty lists and `all` continue to mean unrestricted; existing explicit lists remain unchanged.
- H4 and H5 are off by default.
- Health features advise. They never diagnose.
- Corrections are new rows. Old rows are never edited.
- Missing cost stays missing. A margin with missing cost is shown as incomplete, never as zero cost.

## Build order

### Gate 0: before any slice

Status on 26 December 2026: all three items complete and merged into local `main`.

- [x] Merge `origin/main` into the working branch, so `028`, `029` and `031` are present. Done: work continues on `main`.
- [x] Finish the P0 item "Check permission scopes on every API". Done in `43ff4f3` and `2438abf`: four new scopes, route checks on every domain, refusal-then-grant tests, migration `048`. The full server suite then passed, after the red tests were repaired in `d3602cd`. Money screens can now rely on the scope checks.
- [x] Give the customer a way to create farms, blocks and batches without SQL (setup wizard, slice A). **Merged into local `main` from `feat/setup-wizard` (migration `054_setup_codes.sql`).** Not tried in a browser (no local Supabase Auth stack).

**Resume here:** review and merge `feat/h2-production-lots` (see [H2 Slice 1 plan](2026-12-26-h2-production-lots.md)). Once merged, continue to H2 slices 2, 3, or 6 (independent, merge one at a time).

**Test how-to for the next session:** the database tests need `BUMI_IT_DB_URL`, `BUMI_IT_DB_USER` and `BUMI_IT_DB_PASSWORD`. Start a scratch PostGIS container, apply `supabase/migrations/*.sql` in order after creating the `auth` and `extensions` schemas (see `scripts/scratch-db.sh`, which needs bash; on Windows the same steps work from PowerShell), and use `?stringtype=unspecified` in the URL. Run `mvn -f backend/pom.xml test` (about 35 minutes) and `npx tsc` plus `npx vitest run` in `frontend/`.

**Known follow-up from Gate 0:** no screen edits `farm_memberships.scopes`, so the ten scope tokens are set by SQL only. Listed in `about_project.md` §4.2 as "Team page to set scopes". It can wait, but a real customer will need it before they can limit a worker to one kind of work.

### H2: records and cost

| # | Slice | Delivers | Needs |
|---|---|---|---|
| 1 | **Production lots** (D4) | every harvest, milk, egg, wool or liveweight record makes one lot, with grade, rejects and source; lot list and trace view — **done on `merge/h2-slices-1-2` (`057`)** | Gate 0 |
| 2 | **Crews and attendance** (D5) | crews, contractors, daily attendance, piece-rate output, earnings export as CSV — **done on `merge/h2-slices-1-2` (`058`)** | Gate 0 |
| 3 | **Stock and machine cost** (D5, D9) | unit cost on stock receipts, cost carried to issues, fuel and repair cost per machine — **done on `feat/h2-stock-machine-cost` (`059`, awaiting merge; not tried in browser)** | Gate 0 |
| 4 | **Transfers** | residue to feed, manure to soil, by-product to feed; stock moves and lot link are written together — **built on `feat/h2-transfers` (`060`, tests & OpenAPI regen skipped per user request)** | 1, 3 |
| 7 | **Garden and hydroponics** (D2b) | short crop cycles, growing medium, nutrient readings — **integrated on `merge/h2-h3-slices-5-10` (`063`, DB tests & OpenAPI pending Docker)** | 6 |
| 8 | **Budgets and margin** (D9) | expenses, simple income entry, cost shared per hectare, head or kg, budget against actual, margin per batch, herd and farm | 1, 2, 3, 4 |
| 5 | **Scouting and health records** (D8) | pest scouting, vet visits, treatment links to stock lots, audit evidence export | 1 |
| 6 | **Plantation and nursery** (D2a) | plant age groups per block, palm count, nursery batches, replanting plan | Gate 0 |
| 7 | **Garden and hydroponics** (D2b) | short crop cycles, growing medium, nutrient readings | 6 |
| 8 | **Budgets and margin** (D9) | expenses, simple income entry, cost shared per hectare, head or kg, budget against actual, margin per batch, herd and farm — **built on `feat/h2-budgets-margin` (`064`, `ContractTest` 4/4, web 262/262 + build pass; DB tests & OpenAPI pending Docker)** | 1, 2, 3, 4 |

Slices 1, 2, 3 and 6 do not depend on each other. They still share migrations, translations and `about_project.md`, so merge one at a time.

### H3: insight

| # | Slice | Delivers | Needs |
|---|---|---|---|
| 9 | **Role dashboards** | owner, manager and supervisor views built from H2 records (plus pen heat stress advisory) — **built on `feat/h3-role-dashboards` (no migration; `ContractTest` 4/4, web 265/265 + build pass; DB test & OpenAPI pending Docker)** | 8 |
| 10 | **Forecasts and risk** | yield, milk, egg and forage forecast with a range; unusual-value flags — **merged into local `main` (no migration; `ContractTest` 4/4, `ForecastMathTest` 4/4, web 61/61 files / 273/273 tests + build pass; DB test & OpenAPI pending Docker)** | 1, and at least one full season of records |

Pen heat stress is already on main, so only its dashboard part remains.

### H4: after harvest (switch `post_production`)

| # | Slice | Delivers | Needs |
|---|---|---|---|
| 11 | **Bulk storage and grading** | silo, tank and cold room stock with sensor history; grading and packing — **built on `feat/h4-post-production` (`065`, off by default; `ContractTest` 4/4, `PostProductionMathTest` 3/3, web 275/275 + build pass; DB tests & OpenAPI pending Docker)** | 1 |
| 12 | **Processing** | milling, drying, extraction; input must equal output plus loss — **built on `feat/h4-post-production` (`066`, off by default; offline checks pass; DB tests & OpenAPI pending Docker)** | 11 |
| 13 | **Quality papers and recall** | certificate of analysis, forward and backward recall, bulk handoff to PT Surya Boga Nusantara — **built on `feat/h4-post-production` (`067`, off by default; offline checks pass; DB tests & OpenAPI pending Docker)** | 12 |

### H5: selling (switch `commerce_b2b`)

| # | Slice | Delivers | Needs |
|---|---|---|---|
| 14 | **Customers, suppliers, contracts** | contact records, price terms, quotes — **built on `feat/h5-commerce` (`068`; `ContractTest` 4/4, `CommerceMathTest` 6/6, web 62/62 / 276/276 + build pass; DB test & OpenAPI pending Docker)** | 8 |
| 15 | **Orders and dispatch** | purchase and sales orders, weighbridge tickets, lot dispatch — **built on `feat/h5-commerce` (`069`, builds on `041` `truck_loads`/`mill_tickets`; offline pass; DB test pending Docker)** | 1, 14 |
| 16 | **Invoices and export** | optional invoices, repeat-safe export batches to outside accounting — **built on `feat/h5-commerce` (`070`, plain CSV; offline pass; DB test pending Docker)** | 15 |

The branch `feat/harvest-reconciliation` already holds trip and weight-gap work. Slice 15 should build on it.

### H6: whole company

| # | Slice | Delivers | Needs |
|---|---|---|---|
| 17 | **Season comparison** | cost, yield and margin across farms and seasons — **built on `feat/h6-company-analytics` (no migration; `ContractTest` 4/4, `CompanyAnalyticsMathTest` 5/5, web 65/65 / 283/283 + build pass; DB test pending Docker)** | 8, two seasons |
| 18 | **What-if planning** | change water, feed or price and see the margin — **built on `feat/h6-company-analytics` (no migration; offline pass; DB test pending Docker)** | 10, 17 |
| 19 | **Machine failure warning** | risk from hours, repairs and downtime — **built on `feat/h6-company-analytics` (no migration; zero money fields; offline pass; DB test pending Docker)** | 3, one year of logs |
| 20 | **Sustainability report** | water, nutrients and reuse per tonne — **built on `feat/h6-company-analytics` (no migration; offline pass; DB test pending Docker)** | 4, 8 |

## First slice in more detail: production lots

**Why first:** transfers, treatment locks, margin, recall and dispatch all point at a lot.

- One harvest record makes one lot in `trace_lots`. The record and lot are saved in one transaction.
- Reuse `trace_lots` and `trace_lot_edges`. Do not add the separate `production_lots` table named in the old todo.
- A lot keeps its source zone and batch, or its herd. It also keeps quantity, unit, grade and rejected quantity.
- Quantity and source never change. A correction voids the lot and makes a new one, linked to the old one.
- A lot already used elsewhere cannot be voided until that use is reversed.
- The pre-harvest and withdrawal checks from `029` run before a lot becomes active. A lot that fails starts as `quarantined`.
- Old harvest records get lots only when a manager asks for it, per farm and date range.
- Offline phone records keep their own id, so a resend makes no second lot.

**Screens:** web lot list with filters, lot detail with a trace view; phone shows the lot code after harvest.

**Done when:**

- the same record sent twice makes one lot
- a user from another farm gets a refusal
- a harvest inside the waiting period gives a quarantined lot
- a correction leaves both lots visible
- all text exists in English and Bahasa Indonesia

**Risk:** units such as `bunch` and `crate` have no fixed weight. The lot keeps the unit it was recorded in. Weight stays empty until someone weighs it.

## Rules for every slice

- Pick the migration number when merging. See the register in `about_project.md` §3.4.
- Every new API checks farm, role and scope, with one test for each refusal.
- Every new write is safe to repeat, using the same key handling as inventory (section 2.43).
- Web and phone text goes in the translation files.
- Update `about_project.md` and remove the finished todo.

## Questions to settle, with proposed answers

| Question | Proposed answer | Needed by |
|---|---|---|
| Which farm type goes first? | Oil palm, because panen tracking is built | slice 1 |
| How is stock cost worked out? | Actual cost of each lot, because stock is already kept by lot | slice 3 |
| How is shared cost divided? | By area for crops and by head-days for livestock, set per company | slice 8 |
| Who can see cost and margin? | Owner and manager only | slice 3 |
| Which accounting system gets the export? | Plain CSV until one is named | slice 16 |
