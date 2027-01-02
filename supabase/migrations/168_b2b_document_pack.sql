-- =====================================================================
-- 168_b2b_document_pack.sql
-- B2B chain of custody: loading sheet, delivery note, handover receipt,
-- and gross labor cost lines in the accounting CSV export.
-- NO payment execution, NO payroll, NO tax filing, NO general ledger.
-- Missing weights, counts and amounts stay NULL (never 0).
-- =====================================================================

create table com_loading_sheets (
    id              uuid primary key,
    organization_id uuid not null references organizations(id),
    farm_id         uuid not null references farms(id),
    sheet_no        text not null check (length(btrim(sheet_no)) between 1 and 60),
    order_id        uuid not null,
    trip_id         uuid,
    vehicle_plate   text check (vehicle_plate is null or length(btrim(vehicle_plate)) between 1 and 32),
    driver_name     text check (driver_name is null or length(btrim(driver_name)) between 1 and 120),
    seal_number     text check (seal_number is null or length(btrim(seal_number)) between 1 and 60),
    status          text not null default 'draft' check (status in ('draft', 'checked', 'issued', 'cancelled')),
    checked_by      uuid,
    checked_at      timestamptz,
    notes           text check (notes is null or length(notes) <= 1000),
    created_by      uuid,
    created_at      timestamptz not null default now(),
    check (status not in ('checked', 'issued') or (checked_by is not null and checked_at is not null)),
    unique (farm_id, sheet_no),
    unique (id, farm_id),
    foreign key (order_id, farm_id) references com_orders(id, farm_id),
    foreign key (trip_id, farm_id) references lvs_trips(id, farm_id)
);
create index ix_com_loading_sheets_farm on com_loading_sheets (farm_id, status, created_at desc);

create or replace function guard_com_loading_sheet() returns trigger language plpgsql as $$
begin
    if tg_op = 'DELETE' then
        raise exception 'com_loading_sheets rows cannot be deleted' using errcode = '55000';
    end if;
    if old.status in ('issued', 'cancelled') then
        raise exception 'loading sheet is % and cannot change', old.status using errcode = '55000';
    end if;
    if new.id is distinct from old.id
       or new.organization_id is distinct from old.organization_id
       or new.farm_id is distinct from old.farm_id
       or new.sheet_no is distinct from old.sheet_no
       or new.order_id is distinct from old.order_id
       or new.created_by is distinct from old.created_by
       or new.created_at is distinct from old.created_at then
        raise exception 'loading sheet identity fields are immutable' using errcode = '55000';
    end if;
    if new.status is distinct from old.status and not (
           (old.status = 'draft'   and new.status in ('checked', 'cancelled'))
        or (old.status = 'checked' and new.status in ('issued', 'cancelled'))) then
        raise exception 'invalid loading sheet status transition: % -> %', old.status, new.status
            using errcode = '55000';
    end if;
    if old.status = 'checked' and (
           new.trip_id is distinct from old.trip_id
        or new.vehicle_plate is distinct from old.vehicle_plate
        or new.driver_name is distinct from old.driver_name
        or new.seal_number is distinct from old.seal_number
        or new.checked_by is distinct from old.checked_by
        or new.checked_at is distinct from old.checked_at
        or new.notes is distinct from old.notes) then
        raise exception 'a checked loading sheet only changes status' using errcode = '55000';
    end if;
    return new;
end $$;
create trigger trg_com_loading_sheets_guard before update or delete on com_loading_sheets
    for each row execute function guard_com_loading_sheet();

create table com_loading_sheet_lines (
    id              uuid primary key default gen_random_uuid(),
    organization_id uuid not null references organizations(id),
    farm_id         uuid not null references farms(id),
    sheet_id        uuid not null,
    line_no         integer not null check (line_no >= 1),
    trace_lot_id    uuid,
    group_id        uuid,
    grade           text check (grade is null or length(btrim(grade)) <= 40),
    quantity        numeric(14,4) not null check (quantity > 0),
    uom_code        text not null references uom_definitions(code),
    package_count   integer check (package_count is null or package_count >= 0),
    head_count      integer check (head_count is null or head_count > 0),
    weight_kg       numeric(14,3) check (weight_kg is null or weight_kg >= 0),
    origin_label    text check (origin_label is null or length(origin_label) <= 200),
    created_by      uuid,
    created_at      timestamptz not null default now(),
    check ((trace_lot_id is null) <> (group_id is null)),
    check (group_id is null or head_count is not null),
    unique (id, farm_id),
    unique (sheet_id, line_no),
    unique (sheet_id, trace_lot_id),
    unique (sheet_id, group_id),
    foreign key (sheet_id, farm_id) references com_loading_sheets(id, farm_id),
    foreign key (trace_lot_id, farm_id) references trace_lots(id, farm_id),
    foreign key (group_id, farm_id) references animal_groups(id, farm_id)
);
create index ix_com_loading_sheet_lines_lot on com_loading_sheet_lines (farm_id, trace_lot_id)
    where trace_lot_id is not null;

create or replace function guard_com_loading_sheet_line() returns trigger language plpgsql as $$
declare st text;
begin
    select status into st from com_loading_sheets
     where id = case when tg_op = 'DELETE' then old.sheet_id else new.sheet_id end;
    if st is distinct from 'draft' or (tg_op = 'UPDATE' and new.sheet_id is distinct from old.sheet_id) then
        raise exception 'loading sheet lines change only while the sheet is a draft' using errcode = '55000';
    end if;
    if tg_op = 'DELETE' then
        return old;
    end if;
    return new;
end $$;
create trigger trg_com_loading_sheet_lines_guard before insert or update or delete on com_loading_sheet_lines
    for each row execute function guard_com_loading_sheet_line();

create table com_delivery_notes (
    id                    uuid primary key default gen_random_uuid(),
    organization_id       uuid not null references organizations(id),
    farm_id               uuid not null references farms(id),
    note_no               text not null check (length(btrim(note_no)) between 1 and 60),
    sheet_id              uuid not null,
    dispatched_at         timestamptz not null,
    vehicle_plate         text not null check (length(btrim(vehicle_plate)) between 1 and 32),
    driver_name           text not null check (length(btrim(driver_name)) between 1 and 120),
    seal_number           text check (seal_number is null or length(btrim(seal_number)) between 1 and 60),
    weighbridge_ticket_id uuid,
    corrects_id           uuid unique,
    notes                 text check (notes is null or length(notes) <= 1000),
    created_by            uuid,
    created_at            timestamptz not null default now(),
    unique (farm_id, note_no),
    unique (id, farm_id),
    foreign key (sheet_id, farm_id) references com_loading_sheets(id, farm_id),
    foreign key (weighbridge_ticket_id, farm_id) references com_weighbridge_tickets(id, farm_id),
    foreign key (corrects_id, farm_id) references com_delivery_notes(id, farm_id)
);
create unique index ux_com_delivery_notes_first on com_delivery_notes (sheet_id) where corrects_id is null;
create index ix_com_delivery_notes_farm on com_delivery_notes (farm_id, dispatched_at desc);
create trigger trg_com_delivery_notes_append_only before update or delete on com_delivery_notes
    for each row execute function forbid_mutation();

create view current_com_delivery_notes with (security_invoker = true) as
    select n.*
      from com_delivery_notes n
     where not exists (select 1 from com_delivery_notes c where c.corrects_id = n.id);

create table com_handover_receipts (
    id                  uuid primary key,
    organization_id     uuid not null references organizations(id),
    farm_id             uuid not null references farms(id),
    receipt_no          text not null check (length(btrim(receipt_no)) between 1 and 60),
    sheet_id            uuid not null unique,
    delivery_note_id    uuid not null,
    received_at         timestamptz not null,
    receiver_name       text not null check (length(btrim(receiver_name)) between 1 and 120),
    received_weight_kg  numeric(14,3) check (received_weight_kg is null or received_weight_kg >= 0),
    signature_client_id uuid not null,
    photo_client_id     uuid,
    no_photo_reason     text check (no_photo_reason is null or length(btrim(no_photo_reason)) between 1 and 500),
    notes               text check (notes is null or length(notes) <= 1000),
    created_by          uuid,
    created_at          timestamptz not null default now(),
    check ((photo_client_id is null) <> (no_photo_reason is null)),
    check (photo_client_id is null or photo_client_id <> signature_client_id),
    unique (farm_id, receipt_no),
    unique (id, farm_id),
    foreign key (sheet_id, farm_id) references com_loading_sheets(id, farm_id),
    foreign key (delivery_note_id, farm_id) references com_delivery_notes(id, farm_id)
);
create index ix_com_handover_receipts_farm on com_handover_receipts (farm_id, received_at desc);
create trigger trg_com_handover_receipts_append_only before update or delete on com_handover_receipts
    for each row execute function forbid_mutation();

create table com_handover_receipt_lines (
    id              uuid primary key default gen_random_uuid(),
    organization_id uuid not null references organizations(id),
    farm_id         uuid not null references farms(id),
    receipt_id      uuid not null,
    sheet_line_id   uuid not null,
    accepted_qty    numeric(14,4) not null check (accepted_qty >= 0),
    rejected_qty    numeric(14,4) check (rejected_qty is null or rejected_qty >= 0),
    reject_reason   text check (reject_reason in ('damaged', 'expired', 'wrong_item', 'poor_quality', 'other')),
    created_by      uuid,
    created_at      timestamptz not null default now(),
    check (coalesce(rejected_qty, 0) = 0 or reject_reason is not null),
    unique (id, farm_id),
    unique (receipt_id, sheet_line_id),
    foreign key (receipt_id, farm_id) references com_handover_receipts(id, farm_id),
    foreign key (sheet_line_id, farm_id) references com_loading_sheet_lines(id, farm_id)
);
create trigger trg_com_handover_receipt_lines_append_only before update or delete on com_handover_receipt_lines
    for each row execute function forbid_mutation();

-- A promised photo that never arrived can be explained afterwards. The receipt itself stays as signed.
create table com_handover_proof_waivers (
    id              uuid primary key default gen_random_uuid(),
    organization_id uuid not null references organizations(id),
    farm_id         uuid not null references farms(id),
    receipt_id      uuid not null unique,
    no_photo_reason text not null check (length(btrim(no_photo_reason)) between 1 and 500),
    created_by      uuid,
    created_at      timestamptz not null default now(),
    foreign key (receipt_id, farm_id) references com_handover_receipts(id, farm_id)
);
create trigger trg_com_handover_proof_waivers_append_only before update or delete on com_handover_proof_waivers
    for each row execute function forbid_mutation();

-- Labor in export batches. A labor line has no invoice, so it gets its own tables.
alter table com_export_batches
    drop constraint com_export_batches_invoice_count_check,
    alter column total_amount_idr drop not null,
    add column labor_from date,
    add column labor_to date,
    add column labor_worker_count integer not null default 0,
    add column labor_unpriced_count integer not null default 0,
    add column labor_priced_idr numeric(18,2),
    add column labor_total_idr numeric(18,2),
    add column approved_by uuid,
    add column approved_at timestamptz,
    add constraint ck_ceb_counts check (invoice_count >= 0 and labor_worker_count >= 0
        and invoice_count + labor_worker_count > 0),
    add constraint ck_ceb_labor_approved check (labor_worker_count = 0
        or (labor_from is not null and labor_to is not null and labor_to >= labor_from
            and approved_by is not null and approved_at is not null));

create table com_export_batch_labor_items (
    id                 uuid primary key default gen_random_uuid(),
    organization_id    uuid not null references organizations(id),
    farm_id            uuid not null references farms(id),
    batch_id           uuid not null,
    worker_id          uuid not null,
    worker_code        text not null,
    worker_name        text not null,
    worker_kind        text not null,
    contractor_company text,
    crew_code          text,
    source_type        text not null check (source_type in ('crew_attendance', 'crew_piece_entries')),
    entry_count        integer not null check (entry_count >= 0),
    days_present       integer,
    half_days          integer,
    total_hours        numeric(9,2),
    amount_idr         numeric(18,2) check (amount_idr is null or amount_idr >= 0),
    missing_reasons    text[] not null default '{}',
    created_by         uuid,
    created_at         timestamptz not null default now(),
    check ((amount_idr is null) = (cardinality(missing_reasons) > 0)),
    unique (id, farm_id),
    foreign key (batch_id, farm_id) references com_export_batches(id, farm_id),
    foreign key (worker_id, farm_id) references crew_workers(id, farm_id)
);
create index ix_com_export_labor_items_batch on com_export_batch_labor_items (farm_id, batch_id);
create trigger trg_com_export_batch_labor_items_append_only before update or delete on com_export_batch_labor_items
    for each row execute function forbid_mutation();

-- One row per paid crew entry: the unique key is what stops a second payment.
create table com_export_batch_labor_sources (
    id              uuid primary key default gen_random_uuid(),
    organization_id uuid not null references organizations(id),
    farm_id         uuid not null references farms(id),
    batch_id        uuid not null,
    item_id         uuid not null,
    source_type     text not null check (source_type in ('crew_attendance', 'crew_piece_entries')),
    source_id       uuid not null,
    amount_idr      numeric(18,5) not null check (amount_idr >= 0),
    created_by      uuid,
    created_at      timestamptz not null default now(),
    unique (farm_id, source_type, source_id),
    foreign key (batch_id, farm_id) references com_export_batches(id, farm_id),
    foreign key (item_id, farm_id) references com_export_batch_labor_items(id, farm_id)
);
create trigger trg_com_export_batch_labor_sources_append_only before update or delete on com_export_batch_labor_sources
    for each row execute function forbid_mutation();

-- Row-level security. All writes go through the Java API.
alter table com_loading_sheets              enable row level security;
alter table com_loading_sheet_lines         enable row level security;
alter table com_delivery_notes              enable row level security;
alter table com_handover_receipts           enable row level security;
alter table com_handover_receipt_lines      enable row level security;
alter table com_handover_proof_waivers      enable row level security;
alter table com_export_batch_labor_items    enable row level security;
alter table com_export_batch_labor_sources  enable row level security;

create policy com_loading_sheets_sel on com_loading_sheets
    for select using (auth_has_farm_role(farm_id, 'field_operator'));
create policy com_loading_sheet_lines_sel on com_loading_sheet_lines
    for select using (auth_has_farm_role(farm_id, 'field_operator'));
create policy com_delivery_notes_sel on com_delivery_notes
    for select using (auth_has_farm_role(farm_id, 'field_operator'));
create policy com_handover_receipts_sel on com_handover_receipts
    for select using (auth_has_farm_role(farm_id, 'field_operator'));
create policy com_handover_receipt_lines_sel on com_handover_receipt_lines
    for select using (auth_has_farm_role(farm_id, 'field_operator'));
create policy com_handover_proof_waivers_sel on com_handover_proof_waivers
    for select using (auth_has_farm_role(farm_id, 'field_operator'));
create policy com_export_batch_labor_items_sel on com_export_batch_labor_items
    for select using (auth_has_farm_role(farm_id, 'manager'));
create policy com_export_batch_labor_sources_sel on com_export_batch_labor_sources
    for select using (auth_has_farm_role(farm_id, 'manager'));
create policy com_export_batch_labor_items_api_ins on com_export_batch_labor_items
    for insert to bumi_api with check (auth_has_farm_role(farm_id, 'manager'));
create policy com_export_batch_labor_sources_api_ins on com_export_batch_labor_sources
    for insert to bumi_api with check (auth_has_farm_role(farm_id, 'manager'));

-- 069 lets only supervisors read these. A dispatch clerk reads sales orders through
-- the API, which removes every price; Supabase clients keep the old rule.
create policy com_orders_sale_api_sel on com_orders for select to bumi_api
    using (direction = 'sale' and auth_has_farm_role(farm_id, 'field_operator'));
create policy com_order_lines_sale_api_sel on com_order_lines for select to bumi_api
    using (auth_has_farm_role(farm_id, 'field_operator') and exists (
        select 1 from com_orders o where o.id = order_id and o.direction = 'sale'));
create policy com_lot_dispatches_api_sel on com_lot_dispatches for select to bumi_api
    using (auth_has_farm_role(farm_id, 'field_operator'));

revoke insert, update, delete on com_loading_sheets, com_loading_sheet_lines, com_delivery_notes,
    com_handover_receipts, com_handover_receipt_lines, com_handover_proof_waivers,
    com_export_batch_labor_items, com_export_batch_labor_sources from authenticated;
grant select on com_loading_sheets, com_loading_sheet_lines, com_delivery_notes, current_com_delivery_notes,
    com_handover_receipts, com_handover_receipt_lines, com_handover_proof_waivers,
    com_export_batch_labor_items, com_export_batch_labor_sources to authenticated;

-- Photos and signatures of dispatch documents.
alter table attachments drop constraint attachments_subject_type_check;
alter table attachments add constraint attachments_subject_type_check check (subject_type in (
    'work_order', 'field_report', 'fire_stop', 'mill_ticket', 'trip_paper', 'contractor_progress', 'goods_receipt',
    'livestock_event', 'aqua_event', 'harvest_write_off', 'cold_movement', 'loading_sheet', 'handover_receipt'));

call public.apply_api_policies();
grant select on current_com_delivery_notes to bumi_api;
