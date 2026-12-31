# Procurement Workflow and Supplier Scorecards Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Status:** all 9 tasks built (migrations `136`–`138`). Not yet checked in a browser or on a phone, merged into local `main`, not pushed.

**Goal:** Let a farm go from "we are running low" to checked goods in the warehouse, with a record of who asked, who approved, what arrived, and how reliable each supplier is.

**Architecture:** Purchase orders already exist as `com_orders` with `direction = 'purchase'`, so this plan extends them instead of adding a second kind of order. A new `procurement` server package adds purchase requests, goods receipts, and scorecards. Stock counts go in the existing `inventory` package. Every stock change still goes through `InventoryService` and the append-only `inv_ledger`.

**Tech Stack:** PostgreSQL migrations, Spring Boot (`JdbcTemplate`), React + Vitest, Flutter + Riverpod.

**Spec:** the "Procurement workflow" item in [about_project.md §4.3](../../../about_project.md#s-4-3). The decisions below complete that spec.

## What the code shows

| Part of the item | State on `main` |
|---|---|
| Suppliers | `com_counterparties` (`068`) holds suppliers per farm. Its endpoints need the `commerce_b2b` module, which is off by default. |
| Purchase orders | **Half built.** `com_orders` and `com_order_lines` (`069`) store purchase orders with statuses, and the web can create them. A line has a free-text `product_code`, not a stock item, so an order cannot add stock. |
| Supplier invoices | `com_invoices` (`070`) can already point to a purchase order. No change needed. |
| Low stock and demand | `InventoryService.lowStock` and `MrpForecastService.forecast` exist. Neither suggests a quantity to buy, and neither knows what is already on order. |
| Goods receipt | `InventoryService.receiveWithLedger` books stock with an optional unit cost. It has no order, no photo, no rejected quantity, and no review. |
| Stock count | Missing. A supervisor can only enter one correction at a time (`adjust`). |
| Photos | `attachments` accepts five subject types. A new one needs a constraint change, `AttachmentService.init`, and the pattern in `FieldOpsDtos`. |
| Phone | Shows stock and queues stock use offline. It has no list of bins, lots, or orders. |

## Decisions

| # | Decision | Reason |
|---|---|---|
| 1 | Extend `com_orders`; do not add another purchase order table. | Invoices and contracts already point to it. Two order lists would disagree. |
| 2 | Procurement needs the `inventory` module and scope, not `commerce_b2b`. | A farm that sells nothing through the app still buys feed. |
| 3 | A *stock order* is a purchase order whose lines all have a stock item. Older free-text orders keep working as they do today. | No data conversion, and no guessing which item an old text meant. |
| 4 | Suggestions are computed on read. A request exists only after a person clicks **Create draft**. No scheduler creates or sends anything. | The item says "advisory". |
| 5 | Roles: supervisor writes requests; manager approves them, writes orders, and sees prices; field operator records deliveries and counts; supervisor confirms both. | Matches today's rules: receipts and adjustments need a supervisor, commerce writes need a manager. |
| 6 | The same person may record and approve, but the record then shows "Recorded and approved by the same person". | Small farms may have one manager. Blocking would stop them; hiding it would mislead an auditor. |
| 7 | A delivery adds stock only when it is confirmed. Rejected goods never enter stock. | A field entry must not change stock value without review. |
| 8 | A photo is expected, not forced. Confirming without an uploaded photo needs a written reason. | Photos upload later than the record, and a camera can fail. |
| 9 | Order quantities use the stock item's own unit, such as kilograms. No sack-to-kilogram conversion. | Confirmed by the owner. A wrong conversion would corrupt stock. Pack size can go in the notes. |
| 10 | A missing price stays empty and marks the lot as unpriced, as it does today. | Never `0`. |
| 11 | Counts are blind: the phone does not show the expected quantity on the count screen. | People tend to confirm the number they see. |
| 12 | A lot that was not counted is reported as "not counted". It is never treated as zero. | Otherwise one skipped shelf would delete stock. |
| 13 | Scorecards show four separate measures and no combined score. Fewer than 3 finished orders shows "Not enough data". | Any weighting would be invented. |
| 14 | The app never sends an order to a supplier and never pays. It offers a CSV download. | Existing rule: no banking and no payment. |

**Out of scope:** payments, tax calculation, supplier logins, comparing bids, live-animal purchases (they keep their own livestock flow), and automatic reordering.

## Global Constraints

- Every user-facing string goes in `mobile/lib/l10n/app_en.arb` and `app_id.arb`, or `frontend/src/i18n/en.ts` and `id.ts`, with full EN/ID key parity. The server sends codes, never sentences.
- Missing values show as `—`, never `0`. Prices are `null` in every response below `manager`.
- Dates such as `deliveredOn` are farm-local dates. "In the future" is checked in the farm's time zone.
- Migrations take the next free number at merge time (`132` when this was approved) and end with `call public.apply_api_policies();`. Every new table has `organization_id`, `farm_id`, row-level security, and composite `(id, farm_id)` foreign keys.
- Phone records use a client-made UUID as their id and the existing `Idempotency-Key` header. A retry must not create a second record.
- New tables and columns get rows in `supabase/seed/099_full_demo_dev_seed.sql` (fixed UUIDs, `on conflict do nothing`).
- Touch targets are at least 48dp. No overflow at text scale 1.5 on a 360×640 screen.
- After every endpoint or DTO change, regenerate `openapi.json`, update `frontend/src/types/api.ts`, and register the DTO in `ContractTest`.
- When a slice ships, describe it in Part 2 of `about_project.md`, update the migration table in Part 1, and shorten the §4.3 item to what is left.
- Tests: `mvn test -Dtest=<Class>` in `backend/`; `npx vitest run <file>` in `frontend/`; `flutter test <file>` in `mobile/`. API tests need `BUMI_IT_DB_URL`, `BUMI_IT_DB_USER`, and `BUMI_IT_DB_PASSWORD`, and are skipped without them. Report skipped tests as skipped.

## Review Focus

1. Two supervisors confirm the same delivery at once: stock is added once (Task 2).
2. An order is cancelled while a phone is offline, then the phone sends the delivery: the record is kept, but it cannot be confirmed (Task 2).
3. A phone syncs a stock use after the shelf was counted: the correction must not remove the same goods twice (Task 7).
4. Two counts of one shelf wait for review: posting both must not correct the difference twice (Task 7).
5. A supervisor calls every new endpoint: no price appears anywhere, including CSV (Tasks 1, 2, 3, 6).
6. A low item is already on order: the suggestion shrinks or disappears (Task 5).

## File map

| File | Responsibility |
|---|---|
| `backend/.../procurement/ProcurementDtos.java` | all request and response records |
| `backend/.../procurement/ProcurementController.java` | routes, module, scope, and role checks |
| `backend/.../procurement/StockOrderService.java` | suppliers and stock orders |
| `backend/.../procurement/GoodsReceiptService.java` | deliveries, variance flags, confirmation |
| `backend/.../procurement/PurchaseSuggestionService.java` | suggested quantities |
| `backend/.../procurement/PurchaseRequestService.java` | requests and approval |
| `backend/.../procurement/SupplierScorecardService.java` | the four measures |
| `backend/.../inventory/StockCountService.java`, `StockCountController.java`, `StockCountDtos.java` | stock counts |
| `frontend/src/components/procurement/*.tsx` | **Purchasing** tab, one file per sub-view |
| `frontend/src/components/inventory/StockCountReview.tsx` | count review |
| `mobile/lib/features/stock/goods_receipt_screen.dart`, `stock_count_screen.dart` | phone forms |

`backend/...` stands for `backend/src/main/java/com/bumi/agropastura`. Tests sit in the matching test folders.

## Order

| Slice | Tasks | Size | Why here |
|---|---|---|---|
| A. Orders and deliveries | 1, 2, 3, 4 | `L` | The largest gain: checked deliveries. Everything except counts needs it. |
| B. Purchase requests | 5, 6 | `M` | Needs stock orders to know what is already coming |
| C. Stock counts | 7, 8 | `M` | Independent; can run beside B |
| D. Supplier scorecards | 9 | `S` | Needs confirmed deliveries |

Use one branch and worktree per slice, and merge one at a time: they share the language files, the seed, and `field_work_controller.dart`.

The order code is in `commerce/OrderDispatchService` and the supplier code in `commerce/CounterpartyService`.

---

## Slice A: orders and deliveries

### Task 1: Suppliers and stock orders

**Files:**
- Create: `supabase/migrations/132_procurement_receipts.sql`, `ProcurementDtos.java`, `ProcurementController.java`, `StockOrderService.java`
- Modify: `commerce/OrderDispatchService.java`, the dev seed
- Test: `StockOrderApiTest.java`, `CommerceApiTest.java`

**Interfaces:**
- Consumes: `CounterpartyService.createCounterparty(UUID farmId, UUID orgId, CounterpartyCreateRequest, UUID actor)`, `listCounterparties(UUID farmId)`
- Produces: `GET` and `POST /api/v1/farms/{farmId}/procurement/suppliers` (read: field operator; write: manager; `party_kind` must be `supplier` or `both`). Tax ID, phone, email, and address are `null` below supervisor.
- Produces: `GET /procurement/orders`, `POST /procurement/orders`, `POST /procurement/orders/{id}/confirm`, `/cancel`, `/close-short` (writes: manager; reads: field operator)
- Produces: `record StockOrderDto(UUID id, String orderCode, UUID supplierId, String supplierName, LocalDate orderDate, LocalDate expectedDate, String status, String closedShortReason, List<StockOrderLineDto> lines)` and `record StockOrderLineDto(UUID id, UUID itemId, String itemName, String uomCode, BigDecimal orderedQty, BigDecimal acceptedQty, BigDecimal outstandingQty, BigDecimal unitPriceIdr)`

**Schema:**

```sql
alter table com_order_lines
    add column inv_item_id uuid references inv_items(id);
create index ix_com_order_lines_item
    on com_order_lines (farm_id, inv_item_id) where inv_item_id is not null;
alter table com_order_lines add constraint uq_com_order_lines_id_farm unique (id, farm_id);

alter table com_orders
    add column closed_short_reason text
        check (closed_short_reason is null or length(btrim(closed_short_reason)) between 1 and 500);
```

- [ ] **Step 1: Write failing tests:** `manager_createsStockOrder_withCommerceModuleOff`; `supervisor_seesOrderWithoutPrices`; `supervisor_cannotCreateOrder` (403); `itemOfOtherOrganization_isRefused` (403); `supplierOfOtherFarm_isRefused`; `customerOnlyParty_cannotBeSupplier` (400); `missingPrice_staysNull`; `inventoryModuleOff_isRefused`.
- [ ] **Step 2: Run** `mvn test -Dtest=StockOrderApiTest`. Expected: compilation fails.
- [ ] **Step 3: Write the migration and `StockOrderService`.** Set `product_code` to the item code and `uom_code` to the item's unit; the client sends neither. Every line needs an item. `orderedQty` is `quantity`; `acceptedQty` is `0` until Task 2.
- [ ] **Step 4: Protect stock orders in the commerce endpoint.** Add tests to `CommerceApiTest`: changing a stock order to `partial` or `fulfilled` through `PATCH /commerce/orders/{id}/status` returns 409 `USE_GOODS_RECEIPT`; cancelling a partly delivered stock order there is refused too; a free-text purchase order still changes as before.
- [ ] **Step 5: Add `close-short`:** allowed only from `partial`, needs a reason, sets `fulfilled`. Cancelling is allowed from `draft` and `confirmed` only, because a partly delivered order must be closed short instead. Test each refused status.
- [ ] **Step 6: Run** `mvn test -Dtest=StockOrderApiTest+CommerceApiTest+ContractTest`. Expected: pass. Commit.

### Task 2: Goods receipt on the server

**Files:** create `GoodsReceiptService.java`; modify the Task 1 migration (same slice, not yet merged), `InventoryService.java`, `AttachmentService.java`, `FieldOpsDtos.java`, `ProcurementController.java`; test `GoodsReceiptFlagsTest.java`, `GoodsReceiptApiTest.java`, `InventoryApiTest.java`

**Interfaces:**
- Produces: `InventoryService.receiveWithLedger(UUID farmId, UUID orgId, UUID user, ReceiptRequest r, String referenceType, UUID referenceId)`. The existing four-argument method calls it with two nulls.
- Produces: `POST /procurement/receipts` (field operator), `GET /procurement/receipts?status=`, `POST /procurement/receipts/{id}/confirm` and `/reject` (supervisor)
- Produces: `record GoodsReceiptRequest(UUID id, UUID orderId, LocalDate deliveredOn, String deliveryNoteNo, String notes, List<GoodsReceiptLineInput> lines)`, `record GoodsReceiptLineInput(UUID orderLineId, BigDecimal acceptedQty, BigDecimal rejectedQty, String rejectReason, String lotCode, LocalDate expiresOn, UUID binId)`, `record ConfirmReceiptRequest(String note, String noPhotoReason)`
- Produces: `GoodsReceiptDto` with `status`, lines, `flags`, `photoCount`, and `samePerson`
- Produces: `static List<String> flags(...)`, a pure function, with codes `SHORT`, `OVER`, `REJECTED`, `EXPIRED`, `NO_PHOTO`, `ORDER_CANCELLED`, `DUPLICATE_DELIVERY_NOTE`

**Schema:**

```sql
create table prc_goods_receipts (
    id               uuid primary key,
    organization_id  uuid not null references organizations(id),
    farm_id          uuid not null references farms(id),
    order_id         uuid not null,
    delivered_on     date not null,
    delivery_note_no text check (delivery_note_no is null or length(btrim(delivery_note_no)) between 1 and 60),
    notes            text check (notes is null or length(notes) <= 1000),
    status           text not null default 'submitted' check (status in ('submitted', 'confirmed', 'rejected')),
    recorded_by      uuid not null,
    created_at       timestamptz not null default now(),
    decided_by       uuid,
    decided_at       timestamptz,
    decision_note    text check (decision_note is null or length(decision_note) <= 500),
    no_photo_reason  text check (no_photo_reason is null or length(no_photo_reason) <= 500),
    unique (id, farm_id),
    foreign key (order_id, farm_id) references com_orders(id, farm_id),
    check ((status = 'submitted') = (decided_by is null and decided_at is null))
);
create index ix_prc_goods_receipts_status on prc_goods_receipts (farm_id, status, delivered_on desc);
create index ix_prc_goods_receipts_order on prc_goods_receipts (farm_id, order_id);

create table prc_goods_receipt_lines (
    id              uuid primary key default gen_random_uuid(),
    organization_id uuid not null references organizations(id),
    farm_id         uuid not null references farms(id),
    receipt_id      uuid not null,
    order_line_id   uuid not null,
    accepted_qty    numeric(14,4) not null check (accepted_qty >= 0),
    rejected_qty    numeric(14,4) not null default 0 check (rejected_qty >= 0),
    reject_reason   text check (reject_reason in ('damaged', 'expired', 'wrong_item', 'poor_quality', 'other')),
    lot_code        text check (lot_code is null or length(btrim(lot_code)) between 1 and 80),
    expires_on      date,
    bin_id          uuid references inv_bins(id),
    foreign key (receipt_id, farm_id) references prc_goods_receipts(id, farm_id),
    foreign key (order_line_id, farm_id) references com_order_lines(id, farm_id),
    check (accepted_qty + rejected_qty > 0),
    check ((rejected_qty > 0) = (reject_reason is not null)),
    check (accepted_qty = 0 or (lot_code is not null and bin_id is not null))
);
create index ix_prc_goods_receipt_lines_receipt on prc_goods_receipt_lines (farm_id, receipt_id);
create index ix_prc_goods_receipt_lines_order_line on prc_goods_receipt_lines (farm_id, order_line_id);
```

Lines are protected by `forbid_mutation()`. A guard trigger on the header, written like `guard_inv_reservation()` in `012`, allows only `submitted` to `confirmed` or `rejected`, and blocks deletes and any other change. The migration also adds `goods_receipt` to `attachments_subject_type_check` and to `ck_inv_ledger_reference_type`, repeating every value already listed in `056` and `114`.

- [ ] **Step 1: Write failing tests for `flags`:** ordered 100, accepted 60 gives `SHORT`; accepted 60 then 50 gives `OVER` on the second; accepted 90 and rejected 10 gives `SHORT` and `REJECTED`; an expiry before `deliveredOn` gives `EXPIRED`; the same delivery note on the same order gives `DUPLICATE_DELIVERY_NOTE`; an exact delivery with a photo gives none.
- [ ] **Step 2: Implement `flags` and run** `mvn test -Dtest=GoodsReceiptFlagsTest`. Expected: pass.
- [ ] **Step 3: Write failing API tests for submitting:** `fieldOperator_submits_andStockDoesNotChange`; `sameIdTwice_returnsTheFirstRecord`; `futureDate_isRefused`; `draftOrder_isRefused`; `cancelledOrder_isAccepted_withFlag`; `lineOfAnotherOrder_isRefused`; `binOfAnotherFarm_isRefused`.
- [ ] **Step 4: Write failing API tests for confirming:** `confirm_addsAcceptedQuantityOnly`; `confirm_usesOrderPriceAsUnitCost`; `confirm_withoutPrice_leavesLotUnpriced`; `confirmTwice_addsStockOnce` (the second call returns 409); `partialDelivery_setsOrderPartial`; `lastDelivery_setsOrderFulfilled`; `cancelledOrder_cannotBeConfirmed` (409); `over_needsManagerAndNote`; `expired_needsNote`; `noUploadedPhoto_needsReason`; `lotWithDifferentExpiry_rollsBackEverything`; `reject_needsNote_andAddsNoStock`.
- [ ] **Step 5: Implement.** In one transaction: lock the order row `for update`, then the receipt row, and check both statuses again. Book lines sorted by item id so two confirmations cannot deadlock. Recompute the order status from the sum of accepted quantities in confirmed receipts. Fill in `acceptedQty` in `StockOrderDto`.
- [ ] **Step 6: Extend photos.** Add `goods_receipt` to `AttachmentService.init` (table `prc_goods_receipts`, at most 5 photos, with the row lock used for `trip_paper`) and to the pattern in `FieldOpsDtos`. In `FieldOpsController`, every photo route first requires the `field_ops` scope (line 47), so a storekeeper with only `inventory` would be refused. For `goods_receipt`, check the `inventory` scope and module **instead of** `field_ops` on all photo routes: start, send parts, finish, and view. Test that an `inventory`-only member can do all four, and that a `crop`-only member gets 403.
- [ ] **Step 7: Add seed rows:** one confirmed order without deliveries, one partial order with a confirmed delivery, and one delivery waiting for review with a rejected line.
- [ ] **Step 8: Run** `mvn test -Dtest=GoodsReceipt*+StockOrderApiTest+InventoryApiTest+ContractTest`. Expected: pass. Commit.

A mistake found after confirmation is corrected with the existing stock adjustment. The receipt itself stays as recorded.

### Task 3: Orders and deliveries on the web

**Files:** create `procurement/ProcurementTab.tsx`, `StockOrders.tsx`, `StockOrderForm.tsx`, `ReceiptReview.tsx`; modify `InventoryPanel.tsx`, `api/client.ts`, `types/api.ts`, `en.ts`, `id.ts`; test `StockOrders.test.tsx`, `ReceiptReview.test.tsx`

**Interfaces:**
- Consumes: Task 1 and 2 endpoints
- Produces: `ProcurementTab({ farm, role, locale })`, shown as **Purchasing** in Inventory for supervisor and above, with sub-views **Orders** and **Deliveries**. Later tasks add **Requests** and **Suppliers**.

- [ ] **Step 1: Write failing tests:** the order form shows the item's unit as fixed text; an empty price is sent as `null`; a supervisor sees no price column and no **New order** button; the CSV has no price columns for a supervisor; the review shows ordered, already received, accepted, and rejected side by side; each flag code shows its text; **Confirm** stays disabled until every required note is filled; `samePerson` shows its label.
- [ ] **Step 2: Implement the views.** Use the shared drawer, table, and `downloadCsv` helpers already used by `MrpForecastPanel`. Below 640px, tables become stacked cards. The delivery sub-view shows the number waiting for review.
- [ ] **Step 3: Let the web record a delivery too,** with the same form fields as the phone, for farms that receive goods at an office.
- [ ] **Step 4: Run** `npx vitest run src/components/procurement src/i18n` and `npm run build`. Expected: pass. Commit.

### Task 4: Record a delivery on the phone

**Files:** create `goods_receipt_screen.dart`; modify `stock_screen.dart`, `field_work_controller.dart`, `core/network/api_client.dart`, both `.arb` files; test `mobile/test/goods_receipt_test.dart`

**Interfaces:**
- Consumes: `GET /procurement/orders?status=confirmed,partial`, `GET /inventory/bins`, `POST /procurement/receipts`, and the existing `queuePhoto(String subjectType, String subjectId, CapturedPhoto photo)`
- Produces: cached document types `stock_order` and `inv_bin`; `Future<void> submitGoodsReceipt(Map<String, Object?> body, List<CapturedPhoto> photos)`, built like `submitMillTicket`

- [ ] **Step 1: Write failing tests:** the form opens from a cached order while offline; the quantity starts empty, with the outstanding amount shown beside it; a line left empty is not sent; one order line can be split into two lots; a rejected quantity requires a reason; a photo waits until its record has synced; a refused record stays visible with its error; the draft comes back after the app is closed; a 404 from an older server hides the button and does not fail the sync; the layout fits at 360×640 with text scale 1.5.
- [ ] **Step 2: Extend the existing `inventory` sync step** with the two requests, each in its own `try` block as `invItems` is today. Do not add a new sync step.
- [ ] **Step 3: Implement the screen** with `FormDraftMixin`, and a **Receive delivery** button on the stock screen. If no photo is attached, show a reminder but allow saving.
- [ ] **Step 4: Run** `flutter test test/goods_receipt_test.dart test/stock_test.dart test/l10n_parity_test.dart`. Expected: pass. Commit.

---

## Slice B: purchase requests

### Task 5: Suggestions and requests on the server

**Files:** create the next free migration `<n>_purchase_requests.sql`, `PurchaseSuggestionService.java`, `PurchaseRequestService.java`; modify `ProcurementController.java`, `ProcurementDtos.java`, `StockOrderService.java`, the dev seed; test `PurchaseSuggestionTest.java`, `PurchaseRequestApiTest.java`

**Interfaces:**
- Consumes: `InventoryService.lowStock(farmId, orgId)`, `MrpForecastService.forecast(farmId, orgId, 90, false)`, stock orders
- Produces: `GET /procurement/suggestions` (supervisor), returning `record SuggestionDto(UUID itemId, String itemName, String uomCode, BigDecimal suggestedQty, BigDecimal lowStockGap, BigDecimal forecastGap, BigDecimal incomingQty, LocalDate neededBy, List<String> reasons, boolean placeholder)` and the number of forecast lines without a stock item
- Produces: `POST /procurement/requests`, `PUT /requests/{id}` (draft only), `POST /requests/{id}/submit`, `/approve`, `/reject`, `/cancel`
- Produces: `StockOrderLineInput.requestLineId`, nullable

**Calculation:**

- `lowStockGap` = reorder threshold − available. Empty if no threshold is set.
- `forecastGap` = sum of `projectedDemandQty` over the item's forecast lines − `availableStockQty`, subtracted once. Each forecast line subtracts the full stock by itself, so adding their `shortfallQty` values would be wrong. Lines without an item, with unknown demand, or in a different unit are skipped.
- `incomingQty` = outstanding quantity on `confirmed` and `partial` stock orders + request lines not yet ordered (`draft`, `submitted`, `approved`).
- `suggestedQty` = the larger of the two gaps − `incomingQty`. Only results above zero are returned.

**Schema:** `prc_purchase_requests` (`id`, organization, farm, `status` in `draft`, `submitted`, `approved`, `rejected`, `cancelled`; `note`, `created_by`, `created_at`, `decided_by`, `decided_at`, `decision_note`) and `prc_purchase_request_lines` (`id`, organization, farm, `request_id`, `inv_item_id`, `quantity > 0`, `needed_by`, `source` in `manual`, `low_stock`, `forecast`; unique on request and item). `com_order_lines` gains `purchase_request_line_id` with a composite foreign key. A guard trigger blocks line changes once the request leaves `draft`, and blocks every change after `rejected` or `cancelled`.

- [ ] **Step 1: Write failing calculation tests:** threshold 100, available 30 gives 70; the same item with a forecast gap of 200 gives 200, not 270; 50 already on order gives 150; 250 on order gives no suggestion; a draft request counts as incoming; two forecast lines of 80 and 60 with 100 available give 40; a missing threshold and unknown demand give no suggestion; a placeholder forecast sets `placeholder`.
- [ ] **Step 2: Implement as a pure function** over loaded rows, then the loader. Use at most three queries per farm besides the two existing services.
- [ ] **Step 3: Write failing API tests:** `supervisor_createsAndSubmits`; `supervisor_cannotApprove` (403); `submittedRequest_cannotBeEdited` (409); `approveTwice_returns409`; `reject_needsNote`; `orderFromUnapprovedRequest_isRefused`; `sameRequestLine_cannotBeOrderedTwice`; `cancelledOrder_freesItsRequestLines`.
- [ ] **Step 4: Implement.** One request can be split over several suppliers. "Ordered" and "partly ordered" are computed from the linked order lines, not stored. Lock the request row while an order is created from it.
- [ ] **Step 5: Add seed rows** for a draft, a submitted, and an approved request.
- [ ] **Step 6: Run** `mvn test -Dtest=PurchaseSuggestionTest+PurchaseRequestApiTest+StockOrderApiTest+ContractTest`. Expected: pass. Commit.

### Task 6: Requests on the web

**Files:** create `procurement/Suggestions.tsx`, `PurchaseRequests.tsx`; modify `ProcurementTab.tsx`, `StockOrderForm.tsx`, `MrpForecastPanel.tsx`, client, types, language files; test `PurchaseRequests.test.tsx`

- [ ] **Step 1: Write failing tests:** a suggestion shows why it appears and what is already coming; selecting two suggestions and choosing **Create draft** sends both with editable quantities; nothing is sent before that click; a placeholder forecast shows the existing placeholder tag; the notice "{count} forecast lines have no stock item" appears when the count is above zero; only a manager sees **Approve**; **Create order** copies the approved lines and leaves supplier and price for the manager to fill in.
- [ ] **Step 2: Implement,** with a link from the forecast tab to **Requests**. The forecast itself stays read-only.
- [ ] **Step 3: Run** `npx vitest run src/components/procurement src/components/MrpForecastPanel.test.tsx src/i18n` and `npm run build`. Expected: pass. Commit.

---

## Slice C: stock counts

### Task 7: Stock counts on the server

**Files:** create the next free migration `<n>_stock_counts.sql`, `StockCountService.java`, `StockCountController.java`, `StockCountDtos.java`; modify `InventoryService.java`, the dev seed; test `StockCountMathTest.java`, `StockCountApiTest.java`

**Interfaces:**
- Produces: `GET /inventory/count-sheet` (field operator): every lot with stock per bin, with item, lot code, expiry, and unit, but **no quantity**
- Produces: `POST /inventory/counts` (field operator), `GET /inventory/counts?status=`, `POST /inventory/counts/{id}/post` and `/reject` (supervisor)
- Produces: `record StockCountRequest(UUID id, UUID binId, Instant countedAt, String notes, List<StockCountLineInput> lines)`, `record StockCountLineInput(UUID lotId, UUID itemId, String foundLotCode, BigDecimal countedQty)`
- Produces: `record PostLineDecision(UUID lineId, boolean apply, String reason, String movementTiming)` with `movementTiming` in `before_count`, `after_count`
- Produces: `InventoryService.adjust(..., String referenceType, UUID referenceId)`; the existing method passes `"manual"` and `null`

**Rules:**

- `bookAtCount` is the sum of ledger rows for the lot and bin with `created_at <= countedAt`.
- With no later movement, the correction is `countedQty − bookAtCount`.
- A movement stored after `countedAt` gives the flag `MOVED_SINCE_COUNT`. It may be a real later movement, or an earlier one that synced late, and the ledger cannot tell which. The supervisor must choose: `after_count` uses `bookAtCount`; `before_count` uses the current book quantity.
- If one of those later movements is itself a stock-count correction, the line cannot be posted (409 `COUNTED_AGAIN`). The shelf must be counted again.
- A lot in the bin that has stock but no line gives `NOT_COUNTED` and no correction.
- A found lot that is not in the system is kept as a note with `UNKNOWN_LOT`. It is never posted; the supervisor enters it as a normal receipt.

**Schema:** `inv_stock_counts` (client `id`, organization, farm, `bin_id`, `counted_at`, `notes`, `status` in `submitted`, `posted`, `rejected`, recorder, decider, `decision_note`) and `inv_stock_count_lines` (`id`, organization, farm, `count_id`, `item_id`, `lot_id` or `found_lot_code` but not both, `counted_qty >= 0`, unique on count and lot). `inv_stock_count_postings` is append-only and keeps `line_id`, `book_qty`, `correction_qty`, `movement_timing`, `reason`, and `ledger_id`. `ck_inv_ledger_reference_type` gains `stock_count`; repeat the full list, including `goods_receipt` if Slice A is merged.

- [ ] **Step 1: Write failing calculation tests:** book 50, counted 47 gives −3; counted equal to book gives no ledger row; counted `0` gives −50; an issue of 10 stored after the count gives `after_count` = −3 and `before_count` = +7; an uncounted lot gives no correction.
- [ ] **Step 2: Implement the pure function and run** `mvn test -Dtest=StockCountMathTest`. Expected: pass.
- [ ] **Step 3: Write failing API tests:** `countSheet_hasNoQuantities`; `fieldOperator_submits_andStockDoesNotChange`; `sameIdTwice_returnsTheFirstRecord`; `countedAtInFuture_isRefused` (more than 5 minutes ahead); `lotOfAnotherFarm_isRefused`; `post_writesAdjustmentWithReference`; `postTwice_correctsOnce`; `movedLine_withoutChoice_isRefused`; `secondCountOfSameBin_isRefused_COUNTED_AGAIN`; `skippedLine_needsReason`; `fieldOperator_cannotSeeBookQuantity`.
- [ ] **Step 4: Implement.** Lock the count row, then the items in id order, before reading the book quantity. All lines post in one transaction.
- [ ] **Step 5: Add seed rows** for one posted count and one waiting count with a difference.
- [ ] **Step 6: Run** `mvn test -Dtest=StockCount*+InventoryApiTest+ContractTest`. Expected: pass. Commit.

### Task 8: Count on the phone, review on the web

**Files:** create `stock_count_screen.dart`, `inventory/StockCountReview.tsx`; modify `stock_screen.dart`, `field_work_controller.dart`, `api_client.dart`, `InventoryPanel.tsx`, client, types, all four language files; test `mobile/test/stock_count_test.dart`, `StockCountReview.test.tsx`

**Interfaces:**
- Consumes: Task 7 endpoints; `inv_bin` cache from Task 4 (add it here if Slice C ships first)
- Produces: cached document type `count_sheet`; `Future<void> submitStockCount(Map<String, Object?> body)`

- [ ] **Step 1: Write failing phone tests:** the sheet for a bin opens offline and shows no expected quantity; an empty field is sent as "not counted", and `0` is sent as zero; before saving, the screen lists the lots left empty; if this phone has unsent stock use, it says "Send your saved stock use first"; the count time is the time of saving, not of syncing; the draft comes back after the app is closed; the layout fits at 360×640 with text scale 1.5.
- [ ] **Step 2: Implement the phone screen** with `FormDraftMixin`, and a **Count stock** button on the stock screen.
- [ ] **Step 3: Write failing web tests:** the review shows counted, book, and difference; `MOVED_SINCE_COUNT` lines need a choice before **Post**; `NOT_COUNTED` and `UNKNOWN_LOT` lines have no **Apply** box; the notice "Make sure all phones have synced before you post" is visible; difference value in rupiah shows only to managers and is `—` for unpriced lots.
- [ ] **Step 4: Implement the review** as a **Stock counts** tab in Inventory for supervisor and above.
- [ ] **Step 5: Run** `flutter test test/stock_count_test.dart test/stock_test.dart test/l10n_parity_test.dart`, `npx vitest run src/components/inventory src/i18n`, and `npm run build`. Expected: pass. Commit.

---

## Slice D: supplier scorecards

### Task 9: Scorecards

**Files:** create `SupplierScorecardService.java`, `procurement/Suppliers.tsx`; modify `ProcurementController.java`, `ProcurementDtos.java`, `PurchaseSuggestionService.java`, `ProcurementTab.tsx`, client, types, language files; test `SupplierScorecardTest.java`, `SupplierScorecardApiTest.java`, `Suppliers.test.tsx`

**Interfaces:**
- Produces: `GET /procurement/suppliers/scorecards?months=12` (supervisor; months limited to 3–24)
- Produces: `record ScorecardDto(UUID supplierId, String supplierName, int finishedOrders, Integer medianLeadDays, BigDecimal onTimePct, int onTimeSample, BigDecimal fillPct, BigDecimal rejectedLinePct, int overdueOpenOrders, boolean enoughData)`

**Measures,** over stock orders dated inside the period:

| Measure | Definition |
|---|---|
| Lead time | median days from `order_date` to the first confirmed delivery |
| On time | share of orders with an expected date whose last confirmed delivery was on or before it. An open order past its date counts as late. Orders without an expected date are left out. |
| Filled | per order line, accepted ÷ ordered, limited to 100%, then averaged over the lines of finished orders. Quantities are never added across units. |
| Rejected | share of confirmed delivery lines with a rejected quantity |

- [ ] **Step 1: Write failing calculation tests:** lead days 3, 5, 10 give 5; an even number of values averages the middle two; two on-time orders and one late order give 66.7%; an order without an expected date does not change the sample; an overdue open order lowers "on time"; an over-delivery counts as 100%; an order closed short at 60 of 100 gives 60%; two finished orders give `enoughData = false`; cancelled orders and rejected deliveries are ignored.
- [ ] **Step 2: Implement** as a pure function over rows loaded by one query per farm. Return the numbers even when `enoughData` is false; the screen decides how to show them.
- [ ] **Step 3: Write API tests:** `fieldOperator_isRefused`; `otherFarmsSuppliers_areNotIncluded`; `supplierWithoutOrders_isListedWithEmptyValues`.
- [ ] **Step 4: Use lead time in suggestions.** Add `orderBy` = `neededBy` − median lead time of the supplier last used for the item. Leave it empty without enough data or without an earlier supplier. Test both, and a date already past (shown as overdue, not hidden).
- [ ] **Step 5: Implement `Suppliers.tsx`:** supplier list and form, the four measures, each with its sample size, and "Not enough data" below 3 finished orders. No ranking, no stars, no combined score.
- [ ] **Step 6: Close the item.** Update Parts 1 and 2 of `about_project.md`, delete the §4.3 item, and update the plan index.
- [ ] **Step 7: Run** `mvn test -Dtest=SupplierScorecard*+PurchaseSuggestionTest+ContractTest`, `npx vitest run src/components/procurement src/i18n`, and `npm run build`. Expected: pass. Commit.

---

## Checks that need a person

- One real delivery on a real phone: offline entry, photo, sync, then confirmation on the web.
- One shelf counted with a second phone still offline, to try the `MOVED_SINCE_COUNT` choice.
- A storekeeper reads the Indonesian text for "goods receipt", "short", "closed short", and "stock count".

## Questions for the owner

The plan works with the default if there is no answer.

| # | Question | Default |
|---|---|---|
| 1 | May a supervisor confirm deliveries, or only a manager? | Supervisor; an over-delivery needs a manager |
| 2 | May the same person record and approve? | Yes, and the record says so |

**Answered on 31 December 2026:** orders stay in the stock unit (kilograms), with no sack conversion. See decision 9.
