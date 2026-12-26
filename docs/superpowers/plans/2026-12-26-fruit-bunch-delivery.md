# Fresh Fruit Bunch Delivery Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Record each mill ticket with its photo and grading cuts, add the price, and show what each trip should pay.

**Architecture:** Builds on branch `feat/harvest-reconciliation`, which already has trucks, loads, mills and tickets. Tasks 1 and 2 repair that branch, then its own plan is finished, then Tasks 4 to 7 add grading rows and prices. Payment is always worked out from current records and never stored.

**Tech Stack:** Java Spring Boot, JdbcTemplate, PostgreSQL 16, React + TypeScript + vitest, Flutter + Riverpod.

**Spec:** The "Decisions" section below, plus `docs/superpowers/specs/2026-12-25-harvest-reconciliation-design.md` on the harvest branch. The harvest plan is `docs/superpowers/plans/2026-12-25-harvest-reconciliation.md` on the same branch ("HP" below).

## Handover (2026-12-26, 09:40)

**Where this stands:** the feature was reviewed and this plan written. No product code for this plan has been written and no test has been run. No execution method (subagent-driven or native) has been chosen.

**What the review found** (read from code, not run), and which task covers it:

| Finding | Covered by | State on the harvest branch |
|---|---|---|
| No plan existed; trucks, mills and tickets were already designed on `feat/harvest-reconciliation`, so build on them | whole plan | |
| The `052` migration rebuilds the `attachments` check without `fire_stop`, which breaks fire patrol photos | Task 1 | still open |
| Its subject type lists predate the fauna `042` migration | Task 1 | still open |
| Nothing stops a cut larger than the net weight | Tasks 1 and 3 | still open |
| Reconciliation does not read `palm_harvest_entries`, and the panen forms never send a zone | Task 2 | still open |
| Ticket photos need a supervisor-only read and a phone upload hold | Task 3 (HP Tasks 8 and 11) | not built yet |

**Harvest branch progress.** Another session ("Harvest reconciliation plan") is building it in `C:/D/Project/bumi-harvest`:

- HP Tasks 1 to 6 are committed, up to `52bbc3d`. The migration is already `052`.
- Four files had uncommitted edits at 09:40: `HarvestJobs.java`, `HarvestRunner.java`, `FieldModuleScheduler.java`, `HarvestRunTest.java`. Whether they pass is unknown.
- The branch was 122 commits behind `main` and was not on `origin`.

**Do this first when resuming:**

1. Check `git log` on `feat/harvest-reconciliation`. It has probably moved on; skip what is done.
2. Do not edit that branch while the other session is still working on it.
3. HP Tasks 5 and 6 are already committed, so Task 2 now changes existing code, and the Task 3 table rows for HP 5 and 6 are follow-up changes.
4. **On another computer:** push `main` and `feat/harvest-reconciliation` from this one first, after its uncommitted work is committed. The harvest spec and plan ("HP") exist only on that branch.

## Decisions

Items marked *(my call)* were not discussed with the product owner.

- **Grading:** one row per reason: `unripe`, `rotten`, `long_stalk`, `dirt`, `water`, `other`. Each has kg and an optional percent copied from the ticket. Rows are optional. When present, their kg must add up exactly to the ticket's `deduction_kg`; a rounding difference goes in `other` *(my call)*.
- **Price:** its own append-only record on the ticket, because it can arrive later. IDR per kg only *(my call)*.
- **Pay:** `payable_kg = net_kg - deduction_kg`; `amount = payable_kg × price_per_kg`, rounded half up to 2 decimals.
- **Missing is not zero:** a blank cut gives no payable weight and no amount. A supervisor enters `0` when the mill took nothing. No price means "not priced".
- **Weight gap is unchanged:** it still uses net weight before cuts, so poor fruit does not look like lost fruit.
- **Who sees prices:** supervisor and above with scopes `crop` and `commerce`, module `crop_plantation`. The `commerce_b2b` switch is not required *(my call)*. The phone never shows or asks for a price.
- **Two harvest books:** reconciliation reads oil palm entries and harvest reports together. If both exist for the same zone and day, the palm entry counts and the report is ignored *(my call)*.
- **Not included:** freight, tax, invoices, contracts, price lists, two tickets for one trip, reading the ticket photo by machine.

## Check with real tickets before Task 4

Collect 3 to 5 real tickets, from every mill used. Stop and update the Decisions if any answer is "yes":

1. Can one trip have two tickets?
2. Does the mill give a cut only as a percent, with no kg?
3. Is freight or tax taken off on the same ticket?
4. Is there a cut reason that does not fit the six above?

## Global Constraints

- Everything in HP "Global Constraints" still applies, except the migration number.
- `merge/open-branches` is on `main` (checked 2026-12-26). Harvest reconciliation is still unfinished: Tasks 1 to 3 finish it.
- Migration numbers: `052_harvest_reconciliation.sql` and `061_fruit_delivery.sql`, as listed in the number register in `about_project.md` §3.4. `053` belongs to the ration module. A database that already has a higher number needs Flyway out-of-order migrations.
- Records are never updated or deleted. A correction is a new full record with `correctsId`.
- UI text only in `en.ts`, `id.ts`, `app_en.arb`, `app_id.arb`, same keys in both.
- API base `/api/v1/farms/{farmId}`. Dates are farm-local.
- `backend/...` is `backend/src/main/java/com/bumi/agropastura`; `test/...` is `backend/src/test/java/com/bumi/agropastura`.
- DB tests: `bash scripts/scratch-db.sh && source scripts/scratch-db.env`, then `cd backend && mvn test -Dtest=<Class>`.

## Review Focus

1. A ticket is corrected after it was priced: the amount changes, and the row says so. (Task 5)
2. An old phone sends a palm entry with no zone for a block with several zones: it is kept, and raises no false "overloaded" alert. (Task 2)
3. The cut is blank: the trip shows "cut not entered", never full pay. (Task 5)
4. The ticket photo reaches the server before its ticket: the phone holds the photo, it is not refused. (Task 3)
5. A ticket is cancelled and typed again: the old price does not move to the new ticket. (Task 5)

---

### Task 1: Bring the harvest branch up to date

**Files:**
- Already done in commit `60476b1`: the migration is `supabase/migrations/052_harvest_reconciliation.sql`
- Modify: that file
- Test: `test/harvest/HarvestSchemaTest.java`

- [x] **Step 1** (done, commit `4bc0c2e`)**:** In `C:/D/Project/bumi-harvest`, first run `mvn test -Dtest=HarvestSetupApiTest` (HP Task 4 is written there but not committed). If it passes, commit it as HP Task 4 says; if not, finish HP Task 4 first.
- [ ] **Step 2:** Merge `main` into `feat/harvest-reconciliation` (it was 122 commits behind at 09:40 on 2026-12-26).
- [ ] **Step 3: Write failing tests** in `HarvestSchemaTest`:
  - `keepsOlderSubjectTypes`: after all migrations, the `attachments` check accepts `work_order`, `field_report`, `fire_stop` and `mill_ticket`; the checks on `calculation_runs`, `calculation_results` and `calc_jobs` accept every value from `042_fauna_thi_stocking.sql` plus `truck_load`. Read the definitions with `pg_get_constraintdef`.
  - `cutCannotExceedNet`: net 5000, deduction 5001 is refused; deduction 5000 is accepted.
- [ ] **Step 4:** Run `-Dtest=HarvestSchemaTest`. Expected: both new tests FAIL.
- [ ] **Step 5: Fix the migration.** Each widened check is the list in force on `main` plus the new value. Do the same for `run_input_refs_ref_type_check`. Add `check (deduction_kg <= gross_kg - tare_kg)` to `mill_tickets`. Before recreating the seven `_sel` policies, compare each with its newest definition on `main`, and change only the role.
- [ ] **Step 6:** Run `-Dtest=HarvestSchemaTest,FireSchemaTest,H1FoundationSchemaTest,SeedSmokeTest,GisSchemaTest,HarvestTripGoldenTest,HarvestBlockGoldenTest`. Expected: PASS.
- [ ] **Step 7:** `git commit -m "fix(harvest): keep fire and fauna subject types"`

---

### Task 2: Count oil palm entries in reconciliation

This was meant to come before HP Task 5. HP Tasks 5 and 6 are now committed, so change their code.

**Files:**
- Modify: `052_harvest_reconciliation.sql`; `backend/.../palm/{PalmHarvestDtos,PalmHarvestService,PalmHarvestController}.java`; `backend/.../harvest/HarvestJobs.java`; `frontend/src/components/PalmHarvestPanel.tsx`; `mobile/lib/features/ops/{ops_forms,ops_screen}.dart`; the four language files
- Test: `test/harvest/HarvestCountsTest.java`, `test/palm/PalmHarvestApiTest.java`, `PalmHarvestPanel.test.tsx`, `mobile/test/palm_harvest_test.dart`

**Interfaces — Produces:**
- `palm_harvest_entries` gains `corrects_id uuid unique` (same-farm foreign key) and `voided boolean not null default false`; view `current_palm_harvest_entries`.
- `PalmHarvestRequest` gains `UUID correctsId, Boolean voided` at the end.
- View `current_harvest_counts(farm_id, zone_id, harvest_date, bunches, source, record_id, recorded_by)`, `security_invoker = true`. `source` is `palm` or `report`.
- View `unplaced_palm_harvests(farm_id, block_id, harvest_date, record_id)`: palm entries whose zone is unknown.
- **HP Task 6 reads these two views instead of `current_harvest_reports`** for harvested bunches, and for the "same recorder" check.

A palm entry's zone is its own `zone_id`. If that is null and the block has exactly one zone, it is that zone. Otherwise the entry is unplaced:

```sql
create view placed_palm_harvests with (security_invoker = true) as
select e.*, coalesce(e.zone_id, (select min(z.id::text)::uuid from zones z
                                  where z.block_id = e.block_id having count(*) = 1)) as placed_zone_id
  from current_palm_harvest_entries e;
```

- [ ] **Step 1: Write failing tests**
  - `palmEntryCounts`: entry of 100 with a zone gives one row of 100, `source` `palm`.
  - `singleZoneBlock_isFilledIn`; `manyZones_isUnplaced`: no row in counts, one row in unplaced.
  - `palmWinsOverReport`: palm 100 and a `bunch` report of 90, same zone and day, gives 100 only. A report on another day still counts.
  - `lossesAreNotHarvested`: `bunchCount` 100 with 5 uncollected gives 100.
  - `onlySupervisorCorrectsPalm`: OPERATOR with `correctsId` 403; SUPERVISOR 201; a second correction of the same row 409; `voided` without `correctsId` 400. The panen summary and list then use the corrected count only.
  - `palmEntryQueuesJobs`: saving one queues `harvest.block` for its zone; an unplaced one queues every zone of the block.
  - In HP Task 6's `HarvestRunTest`, add `unplacedPalm_raisesNoOverload`: entry on day 5 for a two-zone block, load on day 6 from one zone, no `HARVEST_OVERLOADED`.
  - Web and phone: a block with two zones needs a zone before Save; a block with one zone sends that zone without asking.
- [ ] **Step 2:** Run `-Dtest=HarvestCountsTest,PalmHarvestApiTest`. Expected: FAIL.
- [ ] **Step 3: Implement.** The server accepts a missing zone, because older phones still have such entries queued. For an unplaced entry, HP Task 6 puts `harvest_date` through `harvest_date + uncollected_days` in `notComparedDays` for every zone of the block. Every reader in `PalmHarvestService` moves to `current_palm_harvest_entries`. `HarvestJobs.everything` uses `current_harvest_counts` in place of its harvest report branch.
- [ ] **Step 4:** Rerun Step 2, then `npm test -- PalmHarvestPanel i18n` and `flutter test test/palm_harvest_test.dart test/l10n_parity_test.dart`. Expected: PASS.
- [ ] **Step 5:** `git commit -m "feat(harvest): count oil palm entries in reconciliation"`

---

### Task 3: Finish the harvest plan

- [ ] **Step 1:** Do HP Tasks 5 to 12 as written, with these changes:

| HP task | Change |
|---|---|
| 5 | Add test `cutAboveNet_isRefused`: 400, detail `deduction must not be more than net weight`. |
| 6 | Read `current_harvest_counts` and `unplaced_palm_harvests` (Task 2). |
| 8 | In `AttachmentService.init`, add the case `mill_ticket` → `mill_tickets` next to `fire_stop`. Keep the fire photo limit. |
| 9 | `BlockDto` harvested figures come from `current_harvest_counts`. |
| 10 | "Field counts" lists palm entries as well as harvest reports, each with correct and cancel. |
| 11 | Also modify `mobile/lib/core/sync/attachment_uploader.dart`: hold a photo while its `mill_ticket` record is unsynced, matched by `localId`, as `fire_stop` is. Test: `ticketPhoto_waitsForItsTicket`. |
| 12 | Migration table names `052`. |

- [ ] **Step 2:** HP Task 12's full test run passes. Merge this branch before starting Task 4. It is useful without prices.

---

### Task 4: Grading rows on the ticket

**Files:**
- Create: `supabase/migrations/061_fruit_delivery.sql`
- Modify: `backend/.../harvest/{HarvestDtos,HarvestRecordService,HarvestQueryService}.java`
- Test: `test/harvest/TicketGradingTest.java`

**Interfaces — Produces:**
- Table `mill_ticket_gradings(ticket_id, farm_id, reason, kg numeric(14,3) > 0, percent numeric(5,2) null, > 0 and <= 100, recorded_by, created_at)`, primary key `(ticket_id, reason)`, foreign key `(ticket_id, farm_id)`, append-only trigger, RLS select for supervisor, no write policy. `ticket_id` is the exact ticket version, not its root.

```java
record GradingLine(@NotBlank @Pattern(regexp = "unripe|rotten|long_stalk|dirt|water|other") String reason,
                   @NotNull @Positive BigDecimal kg, @Positive @DecimalMax("100") BigDecimal percent)
// MillTicketRequest gains, at the end:  List<@Valid GradingLine> grading   (null or empty = no detail)
// TicketDto gains, at the end:          List<GradingLine> grading          (never null)
```

- [ ] **Step 1: Write failing tests**
  - `savesRows`: deduction 150 with unripe 100 (2 %) and dirt 50 is returned by `GET /harvest-reconciliation`; dirt has `percent` null.
  - `rowsMustAddUp`: rows of 149.5 against 150 give 400, detail `grading rows must add up to the deduction`. 150 against `150.000` passes.
  - `rowsNeedADeduction`: rows with `deductionKg` null give 400 with the same detail.
  - `sameReasonTwice_isRefused`: 400.
  - `deductionWithoutRows_isFine`; `noDeduction_isFine`.
  - `correctionReplacesRows`: the corrected ticket has only the rows sent with it; the history still shows the old ones.
  - `resend_isOneRecord`: the same ticket posted twice keeps one set of rows.
  - `operatorCannotRead`: RLS gives OPERATOR 0 rows, SUPERVISOR all.
- [ ] **Step 2:** Run `-Dtest=TicketGradingTest`. Expected: FAIL.
- [ ] **Step 3: Implement.** Compare with `BigDecimal.compareTo`. Save rows in the ticket's transaction, only when the ticket row was newly inserted. Load rows for all listed tickets in one query.
- [ ] **Step 4:** Rerun, plus `-Dtest=HarvestRecordApiTest,HarvestReconciliationApiTest,HarvestSchemaTest`. Expected: PASS.
- [ ] **Step 5:** `git commit -m "feat(delivery): mill grading cuts on tickets"`

---

### Task 5: Prices and pay per trip

**Files:**
- Create: `backend/.../harvest/{DeliveryMath,DeliveryService,DeliveryController}.java`
- Modify: `061_fruit_delivery.sql`, `HarvestDtos.java`
- Test: `test/harvest/DeliveryMathTest.java`, `test/harvest/DeliveryApiTest.java`

**Interfaces — Produces:**
- Table `ticket_prices(id, farm_id, ticket_root_id, price_per_kg numeric(14,4) > 0, currency default 'IDR' check = 'IDR', priced_on date, note ≤ 500 characters, corrects_id unique, voided, recorded_by, created_at)`; same-farm foreign keys; append-only; view `current_ticket_prices`. RLS select: `auth_has_farm_role(farm_id, 'supervisor') and auth_has_farm_scope(farm_id, 'commerce')`.

```java
enum PayStatus { NO_TICKET, NO_DEDUCTION, NO_PRICE, PRICED }   // JSON in lower case; first match wins, in this order
static PayStatus status(BigDecimal netKg, BigDecimal deductionKg, BigDecimal pricePerKg)
static BigDecimal payableKg(BigDecimal netKg, BigDecimal deductionKg)                   // null if either is null
static BigDecimal amount(BigDecimal payableKg, BigDecimal pricePerKg)                   // null if either is null

record TicketPriceRequest(@NotNull UUID id, @NotNull UUID ticketId, @NotNull @Positive BigDecimal pricePerKg,
                          @NotNull LocalDate pricedOn, @Size(max = 500) String note, UUID correctsId, Boolean voided)
record TicketPriceDto(UUID id, BigDecimal pricePerKg, String currency, LocalDate pricedOn, String note)
record DeliveryDto(UUID loadRootId, OffsetDateTime loadedAt, String plate, String driverName, int bunches,
                   TicketDto ticket, TicketPriceDto price, PayStatus status, BigDecimal payableKg, BigDecimal amount,
                   boolean changedSincePriced)
record GradingTotal(String reason, BigDecimal kg)
record DeliveryTotals(int trips, int pricedTrips, BigDecimal netKg, BigDecimal deductionKg, BigDecimal deductionPct,
                      BigDecimal payableKg, BigDecimal amount, BigDecimal avgPricePerKg, List<GradingTotal> grading)
record DeliveriesDto(List<DeliveryDto> trips, DeliveryTotals totals)
```

| Endpoint | Role |
|---|---|
| `GET /fruit-deliveries?from&to` (by current load date, at most 92 days, else 400) | supervisor+, scopes `crop` and `commerce` |
| `POST /ticket-prices` → `IdDto` | the same |

Totals:
- `netKg` covers all trips with a ticket.
- `deductionKg` and `deductionPct` cover only trips with a known cut, divided by the net weight of those same trips.
- `payableKg`, `amount` and `avgPricePerKg = amount / payableKg` cover only priced trips.
- A total with no trips behind it is null, not 0.

- [ ] **Step 1: Write failing tests**

| Test | Input | Expect |
|---|---|---|
| `pays` | net 5720, cut 150, price 2500 | payable 5570, amount 13925000.00, `PRICED` |
| `roundsHalfUp` | payable 1.001, price 2.5000 | amount 2.50 |
| `roundsHalfUp_atHalf` | payable 1, price 2.5050 | amount 2.51 |
| `zeroCutIsKnown` | net 5000, cut 0, price 2000 | amount 10000000.00 |
| `blankCut_hasNoPay` | net 5000, cut null, price 2000 | `NO_DEDUCTION`, payable and amount null |
| `noPrice` | net 5000, cut 0, price null | `NO_PRICE`, payable 5000, amount null |

  API tests:
  - `priceRules`: second current price for a ticket 409; correcting it 201; correcting the same row twice 409; `voided` without `correctsId` 400; price 0 gives 400; a future `pricedOn` gives 400; same id twice gives one record.
  - `priceFollowsCorrectedTicket`: price, then correct the net weight → the new amount, `changedSincePriced` true. After correcting the price → false.
  - `cancelledTicket_losesItsPrice`: void the ticket, enter a new one → `no_price`.
  - `voidedLoad_isNotListed`.
  - `access`: OPERATOR 403; SUPERVISOR without `commerce` 403; SUPERVISOR with both scopes 200; `commerce_b2b` off still 200. The same people see the same `ticket_prices` rows under RLS.
  - `otherFarm_isForbidden`: a ticket of another farm gives 403.
  - `totalsSkipUnknowns`: one priced trip (net 5720, cut 150, price 2500), one with a blank cut, one without a ticket → `trips` 3, `pricedTrips` 1, `amount` 13925000.00, `avgPricePerKg` 2500.
  - `emptyRange_hasNullTotals`.
- [ ] **Step 2:** Run `-Dtest=DeliveryMathTest,DeliveryApiTest`. Expected: FAIL.
- [ ] **Step 3: Implement.** `ticketId` may be any version; store its `root_id`. Writes take `LockMapper.lock(farmId + ":harvest")` and insert `created_at` with `clock_timestamp()`. `changedSincePriced` is true when the current ticket's `created_at` is later than the current price's. Use a fixed number of queries, not one per trip. Never read or write `calculation_*` tables here.
- [ ] **Step 4:** Rerun, plus `-Dtest=ContractTest,HarvestReconciliationApiTest`. Expected: PASS. Confirm that no price or amount is in `GET /harvest-reconciliation` or `GET /truck-loads`.
- [ ] **Step 5:** `git commit -m "feat(delivery): ticket prices and pay per trip"`

---

### Task 6: Screens

**Files:**
- Create: `frontend/src/components/DeliveryPanel.tsx`, `frontend/src/lib/delivery.ts`
- Modify: `frontend/src/components/HarvestPanel.tsx` (new tab "Payment", grading rows in the ticket form), `App.tsx`, `types/api.ts`, `api/client.ts`, `i18n/en.ts`, `i18n/id.ts`; `mobile/lib/features/harvest/{harvest_forms,mill_ticket_screen}.dart`, `l10n/app_en.arb`, `l10n/app_id.arb`
- Test: `frontend/src/components/DeliveryPanel.test.tsx`, `mobile/test/harvest_test.dart`

**Interfaces — Consumes:** Task 4 and 5 endpoints. **Produces:**

```ts
export const GRADING_REASONS = ['unripe', 'rotten', 'long_stalk', 'dirt', 'water', 'other'] as const
export const canSeePayment = (scopes: string[]) => boolean        // 'all' or 'commerce'
export const formatRupiah = (amount: number | null, locale: Locale) => string  // null -> "–"
export const gradingDifference = (deduction: string, rows: { kg: string }[]) => number | null  // null when no rows
```

```dart
// buildMillTicket gains: Map<String, ({String kg, String percent})> grading   (reason -> typed text)
```

- [ ] **Step 1: Write failing tests**
  - Web: `canSeePayment(['crop'])` false, `['crop','commerce']` true, `['all']` true. `formatRupiah(null, 'en')` is `–`.
  - Web: the table shows date, truck, mill, ticket number, net, cut, payable, price, amount and status. A trip with a blank cut shows "Cut not entered" and no amount.
  - Web: `changedSincePriced` shows "Ticket changed after pricing".
  - Web: the ticket form shows the difference and keeps Save off until the rows match the cut.
  - Phone: `buildMillTicket` with rows not matching the cut gives null; no rows leaves the `grading` key out; a blank percent leaves `percent` out. No price field exists on the phone.
- [ ] **Step 2:** `npm test -- DeliveryPanel` and `flutter test test/harvest_test.dart`. Expected: FAIL.
- [ ] **Step 3: Implement**
  - `App.tsx` does not load scopes today. Take them from `api.bootstrap()` (`BootstrapFarm.scopes` of the active farm). Until they are loaded, or if loading fails, hide the Payment tab.
  - Totals on top: trips priced (for example 8 of 12), net, cut %, amount, average price. Then cuts by reason, then trips.
  - A trip row opens the existing drawer with the ticket photo beside the figures, so the supervisor can compare them. "Add price" and "Correct price" are here.
  - Phone: the grading rows are a closed section, "Cut details (optional)".
- [ ] **Step 4:** `npm test && npm run build`, and `flutter gen-l10n && flutter analyze && flutter test`. Expected: PASS, with key parity in both apps.
- [ ] **Step 5:** Run it. On the phone, offline: load, ticket, photo, two cuts; then go online. On the web as a supervisor: open the photo, add a price, check the amount by hand, correct the ticket, see the warning. Check both languages, dark mode, and a supervisor without `commerce` (no tab).
- [ ] **Step 6:** `git commit -m "feat(delivery): payment tab and grading entry"`

---

### Task 7: Full check and project document

**Files:** Modify `about_project.md`

- [ ] **Step 1:** Fresh scratch database, then full `mvn test`, `npm test && npm run build`, `flutter test`. Expected: 0 failures. Record the counts.
- [ ] **Step 2:** Add a section to `about_project.md`: data, formulas, statuses, who sees what, screens, tests and limits. Add `061` to the migration table. Remove "Fresh fruit bunch delivery" from the todo list.
- [ ] **Step 3:** Add to the todo list: two tickets for one trip; freight and tax on a trip; compare mills by cut % and price; match mill payments received against expected amounts; export deliveries to CSV.
- [ ] **Step 4:** `git commit -m "docs: fresh fruit bunch delivery"`
