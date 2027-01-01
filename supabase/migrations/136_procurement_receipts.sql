-- =====================================================================
-- 136_procurement_receipts.sql
-- Procurement slice A: purchase order lines can point to a stock item, and
-- goods receipts record what actually arrived. Stock changes only when a
-- supervisor confirms a receipt. Missing prices stay NULL (never 0).
-- =====================================================================

alter table com_order_lines
    add column if not exists inv_item_id uuid references inv_items(id);
create index if not exists ix_com_order_lines_item
    on com_order_lines (farm_id, inv_item_id) where inv_item_id is not null;
alter table com_order_lines add constraint uq_com_order_lines_id_farm unique (id, farm_id);

alter table com_orders
    add column if not exists closed_short_reason text
        check (closed_short_reason is null or length(btrim(closed_short_reason)) between 1 and 500);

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

-- A receipt's facts never change. Only submitted -> confirmed or rejected is allowed.
create function guard_prc_goods_receipt() returns trigger language plpgsql as $$
begin
    if tg_op = 'DELETE' then
        raise exception 'goods receipts cannot be deleted' using errcode = '55000';
    end if;
    if to_jsonb(new) - 'status' - 'decided_by' - 'decided_at' - 'decision_note' - 'no_photo_reason'
       is distinct from
       to_jsonb(old) - 'status' - 'decided_by' - 'decided_at' - 'decision_note' - 'no_photo_reason' then
        raise exception 'goods receipt facts are immutable' using errcode = '55000';
    end if;
    if old.status <> 'submitted' or new.status not in ('confirmed', 'rejected') then
        raise exception 'illegal goods receipt status change % -> %', old.status, new.status using errcode = '23514';
    end if;
    return new;
end $$;

create trigger trg_prc_goods_receipts_guard before update or delete on prc_goods_receipts
    for each row execute function guard_prc_goods_receipt();
create trigger trg_prc_goods_receipt_lines_append_only before update or delete on prc_goods_receipt_lines
    for each row execute function forbid_mutation();

-- 068/069 let only supervisors read commerce rows. A field worker recording a delivery
-- must read the purchase order and supplier name through the API.
create policy com_orders_purchase_sel on com_orders for select to bumi_api
    using (direction = 'purchase' and auth_has_farm_role(farm_id, 'field_operator'));
create policy com_order_lines_purchase_sel on com_order_lines for select to bumi_api
    using (inv_item_id is not null and auth_has_farm_role(farm_id, 'field_operator'));
create policy com_counterparties_supplier_sel on com_counterparties for select to bumi_api
    using (party_kind in ('supplier', 'both') and auth_has_farm_role(farm_id, 'field_operator'));

alter table prc_goods_receipts enable row level security;
alter table prc_goods_receipt_lines enable row level security;
create policy prc_goods_receipts_sel on prc_goods_receipts for select
    using (auth_has_farm_role(farm_id, 'field_operator'));
create policy prc_goods_receipt_lines_sel on prc_goods_receipt_lines for select
    using (auth_has_farm_role(farm_id, 'field_operator'));

alter table attachments drop constraint attachments_subject_type_check;
alter table attachments add constraint attachments_subject_type_check check (subject_type in (
    'work_order', 'field_report', 'fire_stop', 'mill_ticket', 'trip_paper', 'contractor_progress', 'goods_receipt'));

alter table inv_ledger drop constraint if exists ck_inv_ledger_reference_type;
alter table inv_ledger
    add constraint ck_inv_ledger_reference_type
    check (reference_type in (
        'work_order', 'zone', 'herd', 'aqua_cohort', 'bioconversion_batch',
        'equipment', 'reservation', 'manual', 'goods_receipt'));

call public.apply_api_policies();
