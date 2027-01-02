# B2B Document Pack and Labor Export Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A dispatch clerk can prepare a Loading Sheet, issue a Delivery Note and record a signed Handover Receipt for a sales order, and a manager can export gross labor cost next to invoices.

**Architecture:** Three new document tables sit on top of `com_orders`. Issuing a Delivery Note creates the existing `com_lot_dispatches` rows through one shared hold check, so there is still a single way for a commercial lot to leave. Labor goes into two new child tables of `com_export_batches`: the printed lines, and a lock table with one row per paid crew entry.

**Tech Stack:** Spring Boot + JdbcTemplate, PostgreSQL migrations, React + TypeScript, Flutter.

**Spec:** the owner's brief and approval of 2 January 2027, captured in "Decisions" and "Global Constraints" below.

**Status:** approved, building. Execution: native (superpowers:executing-plans) with one fresh review at the end.

**Branch:** `feat/b2b-document-pack`, worktree from `main` at `bb29e5ce`. Stop for merge approval.

## Step 0: what `main` shows

Scanned at `43042900`. Repeat the migration-number check before Task 1.

| Area | State on `main` | Effect on the brief |
|---|---|---|
| Commercial records | All listed tables exist (`068`–`070`). | Build on them. |
| Loading sheet, delivery note, handover receipt | None exist. `deliveryNoteNo` in procurement is the supplier's note number on an incoming delivery. | New tables. Use the i18n prefix `dsp.`; leave `prc.deliveryNote` alone. |
| `createDispatch` | Refuses only `cancelled` orders, so a draft or a purchase order can be dispatched. Any quantity marks the **whole** lot `dispatched`. | Decisions 3 and 4. |
| Hold checks | `trace_lots.status` plus the latest `inv_lot_hold_events` row. PHI and withdrawal holds reach lots as `quarantined` with a `quarantine_reason`. | One shared check is enough. |
| `pp_bulk_handoffs` (not in the brief) | A second way out for lots, with its own plate, seal number and document reference. It ignores inventory holds. | Stays separate. The missing hold check is recorded as a gap. |
| `lvs_trips` | Has plate, driver and destination, but no order or buyer link. Leaving runs the withdrawal and quarantine checks and writes the sale to the herd ledger. | Decision 5. |
| Procurement, kemitraan | Built (`136`–`138`, `125`). Unpriced settlements stay `null`. | No work. |
| `costing.batch@1` labor | Counts zone attendance × daily rate only. **Piecework is not included**, and a farm-wide run returns `0.0` instead of missing. | The brief says piecework feeds `C_labor`; it does not. Document it, do not change it here. |
| Crew records | Attendance and piecework have **no approval state**. A correction is a new row with a new id and `corrects_id`. | Decisions 8 and 9. |
| `CrewService.earnings` | Reads at most 500 attendance and 500 piecework rows, without a warning. 20 workers over a month already pass that. | The labor export reads the rows itself. The earnings screen defect is recorded as a gap. |
| `com_export_batches` | `invoice_count > 0`, `total_amount_idr not null`; items need an `invoice_id`. | A labor line cannot be an item row. Decision 8. |
| Scopes | `ck_fm_scopes` has 13 tokens, including `commerce`. Orders, weighbridge and dispatches need `supervisor` in Java, and row rules hide sales orders and dispatches from operators. UAT case `BA-30-013` expects `403` when an operator reads orders. | **No `logistics` scope.** Lower the minimum role and add read policies. |
| Photos | Attachments need an existing subject row. `photoCaller` sends unknown types to the `field_ops` scope. Files are JPEG or PNG. | Decisions 6 and 7. |
| Next migration | `165` is the last on `main`. `feat/batch3-digest-push-scorecards` and `feat/stationary-device-pinning` both use `166`, so one of them will have to move. | Use `167` (`166_device_attachment_pins` reached `main` before the build started). Check `main` and all branches again before the final report, and rename if `167` was taken. |
| Boundaries | The brief says "three" and lists four. | Document all four. |

## Decisions

| # | Decision | Reason |
|---|---|---|
| 1 | Document numbers come from the server: `ProductionLotService.lotCode(prefix, day, id)` with `LS`, `DN`, `HR`. The client picks the row id. | Repeat-safe from a phone; no typed duplicates. |
| 2 | Loading Sheet status: `draft` → `checked` → `issued`, or `cancelled` from `draft` or `checked`. Lines change only in `draft`. Checking records user and time. "Delivered" is derived from the receipt. | The check-off must mean what was loaded. |
| 3 | Sheets, notes and `POST /dispatches` need a **sale** order in status `confirmed` or `partial`, at creation and again at issue. `draft`, `cancelled`, `fulfilled` and purchase orders are refused. | Owner's rule. Multi-truck orders must stay shippable. |
| 4 | **Whole lots only**: line quantity and unit must equal the lot's, otherwise `409 LOT_PARTIAL`. | Partial dispatch silently loses the rest of a lot today. Splitting lots is separate work. |
| 5 | A line is either a trace lot or live heads. Heads need `trip_id` of a `sale` or `slaughter` trip. The note can be issued only when that trip is `left`, and heads per herd must match the trip. | The trip already checks withdrawal and writes the ledger. Nothing is counted twice. |
| 6 | The receipt stores the client ids of the signature and photo it promises. Uploads follow. `proofStatus` is `complete` or `waiting_upload`, derived from `attachments`. | The receipt is append-only and the buyer's gate may be offline. Uses the existing photo queue. |
| 7 | New photo subjects: `loading_sheet` (at most 5, optional) and `handover_receipt` (only the promised ids). The Delivery Note shows its sheet's photos. | One truck photo serves both documents. |
| 8 | Labor sources are deduplicated by `(source_type, source_id)`, where the type is `crew_attendance` or `crew_piece_entries`. Only priced sources enter the lock table. Unpriced ones appear in the batch as a separate line with a `null` amount and stay exportable. | Same-day attendance and piecework do not collide. Late entries are picked up by the next export. |
| 8a | If a source was exported and later corrected or voided, the new row is **not** exported. It shows as a `null` line with `CORRECTED_AFTER_EXPORT`, for the manager to settle in the payroll tool. | A correction has a new id, so a plain id check would pay the same day twice. |
| 9 | A manager approves the labor period while exporting (`laborApproved: true`). The batch stores `approved_by` and `approved_at`. | No approval step exists for crews. |
| 10 | Contractor jobs are not in the labor export. They become `farm_expenses` after sign-off. | Prevents double counting. |
| 11 | A wrong plate, driver, seal or ticket on an issued note is fixed by a new row with `corrects_id`, until a receipt exists. Lots never change. | Append-only, same as weighbridge tickets. |
| 11a | `no_photo_reason` fully replaces the photo. Such a receipt is `complete` as soon as the signature has arrived. Without a reason the photo is awaited. | A receipt must not wait for a photo nobody can take. |
| 12 | Received amounts may differ either way: `differenceQty = accepted + rejected − sent`. It is `null` when rejected was not recorded. | Scales differ; missing is not zero. |
| 13 | Phone scope is the Handover Receipt only. Sheets and notes are web, usable at phone width. | The buyer's gate is the offline place. |
| 14 | "Shareable" means print or save as PDF from the browser. No public link. | No new public surface. |
| 15 | Operators with scope `commerce` may **read** sales orders through the existing `GET /orders`: no purchase orders, and every `*_idr` field `null`. Creating and changing orders stays with managers. | Owner's rule. It replaces the `403` in `BA-30-013`, and no second order route is needed. |
| 16 | A Delivery Note shows the buyer's name and address to operators. Phone, email and tax number stay hidden below `supervisor`, as in the contact list today. | The driver needs the address; the rest is not needed. |

## Global Constraints

- English only for tables, files, routes, DTOs and EN labels. ID labels: *Dokumen Muat*, *Surat Jalan*, *Serah Terima / BAST*. Never `SJ` or `BAST` in code, table names or file names.
- No payment, payroll, tax or ledger feature. The labor export is gross only.
- Missing weights, prices and counts stay `null` and show as `—`, never `0`.
- Routes under `/api/v1/farms/{farmId}/commerce/...`, through `CommerceController.requireCommerce` (module `commerce_b2b`, scope `commerce`). Every POST takes `Idempotency-Key`.
- No `*_idr` field in any dispatch DTO, and no amount in any order sent below `manager`. Labor and export routes need `manager`.
- New tables: row level security on, `authenticated` may only select, migration ends with `call public.apply_api_policies();`.
- UI text in `en.ts`/`id.ts` and `app_en.arb`/`app_id.arb` with equal keys.
- Leave unrelated work in progress alone. Do not touch the running container `bumi-it-b3`; it belongs to another session.

## Review Focus

1. A lot is put on hold after the sheet was checked but before the note is issued: issue returns `409 LOT_HELD`, and no lot of that sheet is dispatched. (Task 3)
2. The same lot is on two open sheets: the second check-off returns `409 LOT_ON_OTHER_SHEET`. (Task 2)
3. The receipt syncs but the signature upload never finishes: the receipt shows `waiting_upload`, never "complete". (Task 4)
4. A piece-rate worker has attendance but no piece entries: gross is `null` with `NO_PIECE_ENTRIES`, not `0`. (Task 5)
5. An attendance row is corrected after it was exported: the worker is not paid twice, and the manager sees the correction. (Task 5)
6. A period has more than 500 entries: all are exported. (Task 5)

---

### Task 1: Schema

**Files:**
- Create: `supabase/migrations/167_b2b_document_pack.sql`
- Modify: `supabase/seed/099_full_demo_dev_seed.sql`; `SchemaParityTest.java`

**Produces** (all tables have `organization_id`, `farm_id`, `created_by`, `created_at`, `unique (id, farm_id)` and farm-scoped foreign keys):

| Table | Columns and rules |
|---|---|
| `com_loading_sheets` | `id` (client), `sheet_no` unique per farm, `order_id`, `trip_id` null → `lvs_trips`, `vehicle_plate` ≤32 null, `driver_name` ≤120 null, `seal_number` ≤60 null, `status`, `checked_by`, `checked_at`, `notes`. Check: `checked` and `issued` need `checked_by` and `checked_at`. Trigger `guard_com_loading_sheet`: no delete; only decision 2 transitions; other columns frozen outside `draft`. |
| `com_loading_sheet_lines` | `sheet_id`, `line_no`, `trace_lot_id` null, `group_id` null → `animal_groups`, `grade`, `quantity` >0, `uom_code`, `package_count` int null, `head_count` int null, `weight_kg` null, `origin_label` null. Check: exactly one of `trace_lot_id` and `group_id`; a group line needs `head_count`. Trigger: insert, update and delete only while the sheet is `draft`. |
| `com_delivery_notes` | `id`, `note_no`, `sheet_id`, `dispatched_at`, `vehicle_plate` not null, `driver_name` not null, `seal_number` null, `weighbridge_ticket_id` null, `corrects_id` unique null, `notes`. `forbid_mutation()`. One uncorrected first note per sheet: unique index on `sheet_id where corrects_id is null`. View `current_com_delivery_notes` (`security_invoker`). |
| `com_handover_receipts` | `id` (client), `receipt_no`, `sheet_id` **unique**, `delivery_note_id`, `received_at`, `receiver_name` 1–120, `received_weight_kg` null, `signature_client_id` not null, `photo_client_id` null, `no_photo_reason` ≤500 null, `notes`. Check: exactly one of photo id and reason. `forbid_mutation()`. |
| `com_handover_receipt_lines` | `receipt_id`, `sheet_line_id`, `accepted_qty` ≥0 not null, `rejected_qty` ≥0 null, `reject_reason` null. Check: reason present when `rejected_qty > 0`. Unique `(receipt_id, sheet_line_id)`. `forbid_mutation()`. |
| `com_export_batch_labor_items` | `batch_id`, `worker_id`, `worker_code`, `worker_name`, `worker_kind`, `contractor_company`, `crew_code`, `source_type` (`crew_attendance`, `crew_piece_entries`), `entry_count` ≥0, `days_present` null, `half_days` null, `total_hours` null, `amount_idr` null, `missing_reasons text[]`. Check: `amount_idr` is null exactly when `missing_reasons` is not empty. `forbid_mutation()`. |
| `com_export_batch_labor_sources` (lock table) | `batch_id`, `item_id`, `source_type`, `source_id`, `amount_idr numeric(18,5)` **not null**. `unique (farm_id, source_type, source_id)`. `forbid_mutation()`. No foreign key on `source_id`, because it points at two tables; the service fills it from the rows it has just read. |

- [ ] **Step 1:** Extend `SchemaParityTest` with `b2bDocumentPackMatchesMigratedSchema`: the seven tables and the view exist; `total_amount_idr` is nullable; updating a `com_handover_receipts` row raises `55000`.
- [ ] **Step 2:** Start the scratch database (see Verification), run `SchemaParityTest`. Expected: FAIL, tables missing.
- [ ] **Step 3:** Write the migration. Besides the tables:

```sql
alter table com_export_batches
    drop constraint com_export_batches_invoice_count_check,
    alter column total_amount_idr drop not null,
    add column labor_from date, add column labor_to date,
    add column labor_worker_count integer not null default 0,
    add column labor_unpriced_count integer not null default 0,
    add column labor_priced_idr numeric(18,2),         -- sum of priced lines; null without labor
    add column labor_total_idr numeric(18,2),          -- null while anything is unpriced
    add column approved_by uuid, add column approved_at timestamptz,
    add constraint ck_ceb_counts check (invoice_count >= 0 and labor_worker_count >= 0
        and invoice_count + labor_worker_count > 0),
    add constraint ck_ceb_labor_approved check (labor_worker_count = 0
        or (labor_from is not null and labor_to >= labor_from
            and approved_by is not null and approved_at is not null));

-- 069 lets only supervisors read these; prices are removed in the API, so bumi_api only
create policy com_orders_sale_api_sel on com_orders for select to bumi_api
    using (direction = 'sale' and auth_has_farm_role(farm_id, 'field_operator'));
create policy com_order_lines_sale_api_sel on com_order_lines for select to bumi_api
    using (auth_has_farm_role(farm_id, 'field_operator') and exists (
        select 1 from com_orders o where o.id = order_id and o.direction = 'sale'));
create policy com_lot_dispatches_api_sel on com_lot_dispatches for select to bumi_api
    using (auth_has_farm_role(farm_id, 'field_operator'));
```

  Select policies: document tables `field_operator`, labor items and sources `manager`. Add `loading_sheet` and `handover_receipt` to `attachments_subject_type_check`, copying the full list from the newest migration that defines it.
- [ ] **Step 4:** Seed one confirmed sale order with a buyer, one `issued` sheet with its note and a receipt (`no_photo_reason = 'DEV DEMO'`), one `checked` sheet, and one batch with a priced and an unpriced labor line. Guard with `if exists` like the block near line 940, so a second run changes nothing.
- [ ] **Step 5:** Run `SchemaParityTest`, then the seed twice. Expected: PASS, no errors. Commit.

### Task 2: Loading Sheet and clerk access

**Files:**
- Create: `backend/src/main/java/com/bumi/agropastura/commerce/dispatch/{DispatchDocumentController,DispatchDtos,LoadingSheetService,LotDispatchGuard}.java`
- Modify: `commerce/CommerceController.java` (weighbridge GET and POST, and `GET /orders`, to `FIELD_OPERATOR`), `commerce/CommerceService.java` and `commerce/OrderDispatchService.java` (`listOrders` gains `boolean saleOnly`, true below `supervisor`), `docs/uat-ba-scenarios.md`
- Test: `backend/src/test/java/com/bumi/agropastura/commerce/dispatch/LoadingSheetApiTest.java`, `commerce/CommerceApiTest.java`

**Interfaces — produces:**
- `LotDispatchGuard.requireDispatchable(UUID farmId, UUID lotId) -> DispatchableLot(UUID id, String lotCode, BigDecimal quantity, String uomCode)`: locks the lot; throws `ConflictException("LOT_HELD", …)` with the hold reason. Moved out of `createDispatch`, which now calls it.
- `LotDispatchGuard.requireSaleOrder(UUID farmId, UUID orderId)`: `409 ORDER_NOT_DISPATCHABLE` unless a sale in `confirmed` or `partial`.
- `LoadingSheetService.lock(UUID farmId, UUID sheetId) -> LoadingSheetDto` (`select … for update`).
- Routes, all `FIELD_OPERATOR`: `GET /dispatchable-lots` (code, quantity, unit, grade, origin label, `heldReason`), `GET|POST /loading-sheets`, `PUT /loading-sheets/{id}`, `POST /loading-sheets/{id}/check`, `POST /loading-sheets/{id}/cancel`.

`/dispatchable-lots` exists because a clerk with only the `commerce` scope should not need lot access from another module. `origin_label` is saved on the line from the lot's block, zone or herd code.

- [ ] **Step 1:** Write failing tests:
  - `operatorWithCommerceScope_preparesAndChecksSheet`: 201, then 200; `status = checked`, `checkedBy` is the caller.
  - In `CommerceApiTest`, `operatorReadsSaleOrdersOnly_withoutPrices`: with a priced sale and a priced purchase order, the operator gets 200, only the sale, no `unitPriceIdr` or `lineTotalIdr` value; `POST /orders` and `PATCH /orders/{id}/status` return 403.
  - `wrongScope_disabledModule_otherFarm_return403`.
  - `onlyConfirmedSaleOrders`, parameterized over draft, fulfilled, cancelled and a confirmed purchase order: `409 ORDER_NOT_DISPATCHABLE` for the sheet and for `POST /dispatches`; `partialSaleOrder_canStillShip` gives 201.
  - `heldLot_cannotBeChecked`, parameterized: quarantined with `PHI_HOLD`, quarantined with `WITHDRAWAL_HOLD`, linked inventory lot with `QA_HOLD`.
  - `partialLot_returns409_LOT_PARTIAL`; `lotOnAnotherCheckedSheet_returns409_LOT_ON_OTHER_SHEET`.
  - `headsLine_needsSaleTrip_andMatchingHeads`.
  - `checkedSheet_linesAreFrozen`; `missingWeight_staysNull`.
- [ ] **Step 2:** Run `LoadingSheetApiTest`. Expected: FAIL with 404.
- [ ] **Step 3:** Implement. Lock lots in id order so two check-offs cannot deadlock.
- [ ] **Step 4:** Run `LoadingSheetApiTest` and `*Commerce*`. Expected: PASS. `quarantinedLotDispatchBlocked_activeLotDispatches` dispatches against a draft order today: confirm the order in that test, and assert code `LOT_HELD` so it still proves the hold.
- [ ] **Step 5:** Rewrite `BA-30-013` as a positive case: `200`, sales orders only, every `*_idr` value hidden. Add a case for an operator who tries to create an order (`403`). Commit.

### Task 3: Delivery Note

**Files:**
- Create: `commerce/dispatch/DeliveryNoteService.java`; test `DeliveryNoteApiTest.java`
- Modify: `DispatchDocumentController.java`, `DispatchDtos.java`, `events/DomainEventPublisher.java` (`COMMERCE_DELIVERY_NOTE_ISSUED`)

**Interfaces:**
- Consumes: `LoadingSheetService.lock`, `LotDispatchGuard`, `OrderDispatchService.createDispatch`.
- Produces: `GET /delivery-notes`, `POST /loading-sheets/{id}/delivery-note`, `POST /delivery-notes/{id}/correct`. `DeliveryNoteDto` has the note, order code, buyer name and address, ticket `grossKg`/`tareKg`/`netKg` (null without a ticket), lines with `originLabel`, sheet photos and `handedOver`.

Issuing is one transaction: lock the sheet (must be `checked`), check the order again, create one `com_lot_dispatches` row per lot line with code `<note_no>-<line_no>`, insert the note, set the sheet to `issued`, publish the event.

- [ ] **Step 1:** Write failing tests:
  - `issue_dispatchesEveryLot_andMarksSheetIssued`.
  - `orderCancelledAfterCheck_returns409_ORDER_NOT_DISPATCHABLE`, and nothing is dispatched.
  - `lotHeldAfterCheck_rollsBackWholeNote`: two lots, the second held; 409; both lots keep their status; no note row; sheet still `checked`.
  - `sameIdempotencyKey_returnsSameNote_onceDispatched`.
  - `withoutTicket_weightsAreNull`; `voidedOrCorrectedTicket_returns409`.
  - `headsSheet_needsTripLeft`: draft trip 409; `left` trip 201 and no `com_lot_dispatches` row.
  - `correction_replacesCurrentNote_withoutNewDispatch`; `correctionAfterHandover_returns409` (insert the receipt by SQL).
- [ ] **Step 2:** Run and see them fail. Implement. Run `DeliveryNoteApiTest`. Expected: PASS. Commit.

### Task 4: Handover Receipt and photos

**Files:**
- Create: `commerce/dispatch/HandoverReceiptService.java`; test `HandoverReceiptApiTest.java`
- Modify: `service/AttachmentService.java` (`init`), `dto/FieldOpsDtos.java` (subject pattern), `controller/FieldOpsController.java` (`photoCaller`)

**Interfaces:**
- Produces: `GET|POST /handover-receipts`.

```java
record HandoverReceiptRequest(@NotNull UUID id, @NotNull UUID deliveryNoteId, @NotNull OffsetDateTime receivedAt,
    @NotBlank @Size(max = 120) String receiverName, @DecimalMin("0") BigDecimal receivedWeightKg,
    @NotNull UUID signatureClientId, UUID photoClientId, @Size(max = 500) String noPhotoReason,
    @Size(max = 1000) String notes, @NotEmpty @Valid List<HandoverLineRequest> lines) {}
record HandoverLineRequest(@NotNull UUID sheetLineId, @NotNull @DecimalMin("0") BigDecimal acceptedQty,
    @DecimalMin("0") BigDecimal rejectedQty,
    @Pattern(regexp = "damaged|expired|wrong_item|poor_quality|other") String rejectReason) {}
```

  The response adds `sentQty`, `differenceQty`, `proofStatus`, and attachment references named `signature` and `photo`.
- `photoCaller`: both new subjects need `FIELD_OPERATOR`, scope `commerce`, module `commerce_b2b`.

- [ ] **Step 1:** Write failing tests:
  - `receipt_needsPhotoOrReason_andSignatureId`: 400 for each missing part.
  - `everySheetLineMustBeAnswered`: 400 if a line is missing or belongs to another sheet.
  - `difference_isNullWhenRejectedNotRecorded_andSignedOtherwise`: sent 100, accepted 90, rejected 4 gives −6; accepted 103, rejected 0 gives 3; rejected null gives null.
  - `proofStatus_waitsUntilSignatureAndPhotoComplete`.
  - `noPhotoReason_isCompleteOnceSignatureArrives`; a photo id together with a reason returns 400.
  - `unpromisedClientId_cannotBeAttached`: 409.
  - `secondReceiptForSameSheet_returns409`; a retry with the same id and body returns the first receipt.
  - `correctedNote_usesCurrentRevision`: a receipt sent for the older revision is accepted and stored against the current one, because the phone may have been offline.
  - `commerceOperatorWithoutFieldOps_canUploadSignature`.
- [ ] **Step 2:** Run and see them fail. Implement. Run `HandoverReceiptApiTest` and `*Attachment*`. Expected: PASS. Commit.

### Task 5: Labor in export batches

**Files:**
- Create: `commerce/LaborExportLines.java`, `commerce/LaborExportService.java`; tests `LaborExportLinesTest.java`, `LaborExportApiTest.java`
- Modify: `commerce/InvoiceExportService.java`, `CommerceDtos.java`, `CommerceController.java`; `crews/CrewService.java` (make `resolvePieceRate` public static, no behavior change)

**Interfaces:**
- Produces: `LaborExportLines.build(List<WorkerDto>, List<AttendanceSource>, List<PieceSource>, List<PieceRateDto>, Set<SourceKey> exported) -> List<LaborLine>` (pure). `SourceKey(String sourceType, UUID sourceId)`. A source record carries its id, the ids it corrects (whole chain) and whether it is voided. `LaborLine` carries its priced sources with amounts.
- `LaborExportService.addToBatch(UUID farmId, UUID orgId, UUID batchId, LocalDate from, LocalDate to)`, called inside the `createExportBatch` transaction.
- `ExportBatchCreateRequest` gains `Boolean includeInvoices` (null means true), `LocalDate laborFrom`, `LocalDate laborTo`, `Boolean laborApproved`. `ExportBatchDto` gains `laborFrom`, `laborTo`, `laborWorkerCount`, `laborUnpricedCount`, `laborPricedIdr`, `laborTotalIdr`, `approvedBy`, `approvedAt`, `laborItems`; `totalAmountIdr` stays invoices only and is null without invoices.

Rules:

| Source | Amount |
|---|---|
| Attendance, `daily` or `mixed` worker | `present` = daily rate, `half_day` = half of it. No rate: unpriced, `MISSING_DAILY_RATE`. |
| Attendance `absent` or `leave`, or any attendance of a `piece` worker | Pays nothing: no amount, no lock. |
| Piecework | Quantity × the rate valid on that day, crew rate before farm rate. No rate: unpriced, `MISSING_PIECE_RATE:<task>:<unit>`. |
| `piece` worker present in the period with no piece entry at all | One unpriced line, `NO_PIECE_ENTRIES`. |
| Row whose correction chain contains an exported id, including a void | Unpriced line, `CORRECTED_AFTER_EXPORT`. |

One line per worker, source type and priced or unpriced. Source amounts keep five decimals; only the line is rounded to two, as the earnings screen does. Read the rows with their own queries, without a limit. Labor also needs scope and module `field_ops`, like the crew screens. The period is at most 366 days and `laborTo` may not be after the farm's today.

- [ ] **Step 1:** Write failing unit tests:
  - `sameDayAttendanceAndPiecework_giveTwoPricedLines` for a `mixed` worker.
  - `unpricedEntries_goToTheirOwnNullLine`: 2 priced and 1 unpriced piece entry give a priced line with 2 sources and a `null` line with none.
  - `pieceWorkerPresentWithoutEntries_isNull_NO_PIECE_ENTRIES`; `workerWithNothingPayable_isLeftOut`.
  - `correctedOrVoidedAfterExport_isNull_notPaidAgain`; `correctedBeforeExport_paysTheCorrectionOnly`.
  - `halfDay_paysHalf`; `lineRoundsOnce`.
- [ ] **Step 2:** Write failing API tests:
  - `laborWithoutApproval_returns400`; `supervisor_returns403`; `managerWithoutFieldOps_returns403`.
  - `batchStoresApprovedByAndApprovedAt`; an invoice-only batch leaves both null.
  - `laborOnlyBatch_hasNullInvoiceTotal`; `anyUnpricedLine_makesLaborTotalNull_butKeepsPricedSum`.
  - `overlappingPeriod_exportsOnlyNewSources`; `unpricedEntry_isExportedAfterRateIsSet`.
  - `nothingPricedAndNoInvoices_returns409_NOTHING_TO_EXPORT`.
  - `lockConflict_returns409_LABOR_ALREADY_EXPORTED_andRollsBackInvoices`: insert the lock row after the read, through a spy on `LaborExportService`.
  - `moreThan500Entries_areAllExported`: insert 501 attendance rows with one SQL statement.
  - `sameIdempotencyKey_returnsSameBatch`; `invoiceOnlyRequest_isUnchanged`.
- [ ] **Step 3:** Implement. Run both classes, `CommerceApiTest`, `*Crew*` and `*Finance*`. Expected: PASS. Commit.

### Task 6: API contract and web

**Files:**
- Create: `frontend/src/components/commerce/{DispatchTab,LoadingSheetForm,DeliveryNotePrint,HandoverForm,SignaturePad}.tsx`, `DispatchTab.test.tsx`
- Modify: `CommercePanel.tsx`, `ExportsTab.tsx`, `commerceMath.ts`, `WeighbridgeTab.tsx`, `api/client.ts`, `types/api.ts`, `i18n/en.ts`, `i18n/id.ts`, `style.css`, `ContractTest.java`, `docs/api/openapi.json`

**Interfaces:**
- `SignaturePad({ locale, onChange }: { locale: Locale; onChange: (png: File | null) => void })`: canvas with pointer events and a clear button; `null` while empty.
- `laborToCsvRows(batch: ExportBatch): CsvRow[]`, downloaded as `labor-<batchCode>.csv`; unknown money is an empty cell.
- Upload through the existing `uploadAttachment(farmId, subject, id, file, clientId)`.

- [ ] **Step 1:** Add the new types and `ContractTest` pairs. Regenerate `openapi.json` with `BUMI_WRITE_API_DOCS=1`. Run `ContractTest` and `OpenApiTest`. Expected: PASS.
- [ ] **Step 2:** Write failing web tests in both languages: an operator sees Dispatch, Weighbridge and a read-only Orders list with no price column and no form, but not Invoices or Exports; only `confirmed` and `partial` sales orders can be picked; held lots are disabled and show the reason; no `IDR` text in Dispatch; a note without a ticket prints `—` for gross, tare and net; the handover form cannot be sent without a signature or without photo or reason; `waiting_upload` shows a retry button; an unpriced labor line shows `—`, its reason and an empty CSV cell.
- [ ] **Step 3:** Build a **Dispatch** tab (*Pengiriman*), visible from `field_operator`, with one list of sheets and the next action per row: check, issue, print, record handover. `DeliveryNotePrint` follows `TripPrint` (A4, language switch, `printing-delivery-note` body class). The export form gets a labor period and the checkbox "I confirm this labor period is approved".
- [ ] **Step 4:** Keep `signatureClientId` and `photoClientId` in form state, so a retry after a failed upload reuses them.
- [ ] **Step 5:** Run `npx tsc --noEmit`, `npm test`, `npm run build`. Expected: PASS. Commit.

### Task 7: Phone handover

**Files:**
- Create: `mobile/lib/features/ops/{handover_screen,signature_pad}.dart`; test `mobile/test/handover_test.dart`
- Modify: `core/sync/sync_engine.dart`, `features/work/field_work_actions.dart`, `core/network/api_client.dart`, `features/work/{field_work_controller,field_work_state,field_work_sync}.dart`, `features/ops/ops_screen.dart`, `features/work/sync_sheet.dart`, `features/profile/profile_screen.dart`, both `.arb` files

**Interfaces:**
- `const handoverReceiptType = 'handover_receipt'`, policy `appendOnly`.
- `Map<String, Object?>? buildHandoverReceipt({...})`: null while something required is missing; a blank rejected amount is sent as `null`, **not** `0` (unlike `_amount` in `goods_receipt_screen.dart`).
- `queuePhoto(..., {String? clientId})`: uses the given id instead of a new one.
- `submitHandoverReceipt(body, signature, photo)`, modelled on `submitGoodsReceipt`.

- [ ] **Step 1:** Write failing tests: blank rejected gives null; missing signature gives null; no photo and no reason gives null; the queued attachment ids equal `signatureClientId` and `photoClientId` in the body.
- [ ] **Step 2:** Implement. Delivery notes without a receipt are cached for offline use. The signature is drawn with `CustomPaint` and saved as PNG; no new package. Use `FormDraftMixin`, so a closed app does not lose the form.
- [ ] **Step 3:** Run `flutter gen-l10n`, `flutter analyze --no-pub`, `flutter test`. Expected: PASS. Commit.

### Task 8: Documentation and final check

**Files:** `about_project.md`, `docs/superpowers/plans/README.md`

- [ ] **Step 1:** §1.2: state all four boundaries explicitly — physical chain of custody in scope; payment execution, HR and payroll, and statutory ledger and tax out of scope. Say that `costing.batch@1` uses zone attendance, so the text does not claim piecework feeds it.
- [ ] **Step 2:** New §2.x with the next free number for the document pack and labor export. Update §2.33 (routes, roles), the migration table, the seed summary and the `commerce_b2b` module row.
- [ ] **Step 3:** Part 3, tracked follow-up gaps, each with the class where it lives:
  - `pp_bulk_handoffs` (`PostProductionService`) ships lots without checking inventory holds.
  - `costing.batch@1` (`CostingBatchService.queryLaborCost`) ignores piecework, and a farm-wide run returns `0` labor instead of missing.
  - `CrewService.earnings` silently stops at 500 attendance and 500 piecework rows.
  - Partial lots cannot be dispatched with documents.

  Leave the other gaps as they are.
- [ ] **Step 4:** Check unique headings and anchors, working `(#s-…)` links and balanced `<details>`. Add this plan to the plan index.
- [ ] **Step 5:** Run the full verification, commit, report and **stop for merge approval**.

## Verification

Database: a new container `bumi-it-b2b` from `postgis/postgis:16-3.4` on a free port, all migrations and seeds applied, `BUMI_IT_DB_URL` ending in `?stringtype=unspecified`, `BUMI_DB_RLS_ROLE=bumi_api`.

Run backend, web and phone checks at the same time; they share nothing. Keep the backend classes in one Maven run, because parallel runs would share `target/` and the database.

| Part | Command |
|---|---|
| Backend | `mvn test -Dtest='*Commerce*,*Finance*,*Attachment*,LoadingSheetApiTest,DeliveryNoteApiTest,HandoverReceiptApiTest,LaborExport*,*Crew*,ContractTest,OpenApiTest,SchemaParityTest'` |
| Web | `npx tsc --noEmit && npm test && npm run build` |
| Phone | `flutter gen-l10n && flutter analyze --no-pub && flutter test` |

Afterwards remove only `bumi-it-b2b`, and remove a `node_modules` junction with `cmd /c rmdir`, never with a recursive delete. Report the Step 0 findings, test counts and `git diff --stat`. Real-browser, printer and physical-phone checks are not covered by these tests and must be reported as open.
