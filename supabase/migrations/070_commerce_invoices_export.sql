-- =====================================================================
-- 070_commerce_invoices_export.sql
-- H5 Slice 16: Commercial invoice records and repeat-safe accounting
-- CSV export batches. NO payment processing, NO banking/disbursement,
-- NO double-entry general ledger.
-- unique (farm_id, invoice_id) on com_export_batch_items guarantees no
-- invoice can ever be exported twice in two different batches.
-- =====================================================================

create table com_invoices (
    id              uuid primary key default gen_random_uuid(),
    organization_id uuid not null references organizations(id),
    farm_id         uuid not null references farms(id),
    invoice_no      text not null check (length(btrim(invoice_no)) between 1 and 60),
    direction       text not null check (direction in ('sale', 'purchase')),
    counterparty_id uuid not null,
    order_id        uuid,
    issued_on       date not null,
    due_on          date,
    subtotal_idr    numeric(18,2) not null check (subtotal_idr >= 0),
    tax_idr         numeric(18,2) not null default 0 check (tax_idr >= 0),
    total_idr       numeric(18,2) not null check (total_idr >= 0),
    currency        text not null default 'IDR' check (currency = 'IDR'),
    status          text not null default 'draft' check (status in ('draft', 'issued', 'exported', 'voided')),
    notes           text check (notes is null or length(notes) <= 1000),
    created_by      uuid,
    created_at      timestamptz not null default now(),
    check (due_on is null or due_on >= issued_on),
    check (total_idr = subtotal_idr + tax_idr),
    unique (farm_id, invoice_no),
    unique (id, farm_id),
    foreign key (counterparty_id, farm_id) references com_counterparties(id, farm_id),
    foreign key (order_id, farm_id) references com_orders(id, farm_id)
);

create index ix_com_invoices_farm_status
    on com_invoices (farm_id, status, issued_on desc);
create index ix_com_invoices_farm_counterparty
    on com_invoices (farm_id, counterparty_id);

-- Core immutability guard: only valid status transitions allowed; no DELETE.
create or replace function guard_com_invoice_core() returns trigger
language plpgsql as $$
begin
    if tg_op = 'DELETE' then
        raise exception 'com_invoices rows cannot be deleted' using errcode = '55000';
    end if;
    if new.organization_id is distinct from old.organization_id
       or new.farm_id is distinct from old.farm_id
       or new.invoice_no is distinct from old.invoice_no
       or new.direction is distinct from old.direction
       or new.counterparty_id is distinct from old.counterparty_id
       or new.order_id is distinct from old.order_id
       or new.issued_on is distinct from old.issued_on
       or new.due_on is distinct from old.due_on
       or new.subtotal_idr is distinct from old.subtotal_idr
       or new.tax_idr is distinct from old.tax_idr
       or new.total_idr is distinct from old.total_idr
       or new.currency is distinct from old.currency
       or new.created_by is distinct from old.created_by
       or new.created_at is distinct from old.created_at
    then
        raise exception 'core fields of com_invoices are immutable' using errcode = '55000';
    end if;
    if new.status is distinct from old.status then
        if not (
            (old.status = 'draft'    and new.status in ('issued', 'voided')) or
            (old.status = 'issued'   and new.status in ('exported', 'voided')) or
            (old.status = 'exported' and new.status = 'voided')
        ) then
            raise exception 'invalid com_invoices status transition: % -> %', old.status, new.status
                using errcode = '55000';
        end if;
    end if;
    return new;
end $$;

create trigger trg_com_invoices_immutable_core
    before update or delete on com_invoices
    for each row execute function guard_com_invoice_core();

-- Append-only export batches (repeat-safe plain CSV until an external accounting system is named)
create table com_export_batches (
    id               uuid primary key default gen_random_uuid(),
    organization_id  uuid not null references organizations(id),
    farm_id          uuid not null references farms(id),
    batch_code       text not null check (length(btrim(batch_code)) between 1 and 40),
    target_system    text not null default 'plain_csv' check (target_system in ('plain_csv')),
    from_date        date,
    to_date          date,
    invoice_count    integer not null check (invoice_count > 0),
    total_amount_idr numeric(18,2) not null check (total_amount_idr >= 0),
    idempotency_key  text check (idempotency_key is null or length(btrim(idempotency_key)) between 1 and 128),
    exported_by      uuid,
    exported_at      timestamptz not null default now(),
    check (from_date is null or to_date is null or to_date >= from_date),
    unique (farm_id, batch_code),
    unique (id, farm_id)
);

create unique index ux_com_export_batches_idem
    on com_export_batches (farm_id, idempotency_key)
    where idempotency_key is not null;

create index ix_com_export_batches_farm_exported
    on com_export_batches (farm_id, exported_at desc);

create trigger trg_com_export_batches_append_only
    before update or delete on com_export_batches
    for each row execute function forbid_mutation();

-- Frozen snapshot rows inside each export batch; unique (farm_id, invoice_id) prevents double export
create table com_export_batch_items (
    id                uuid primary key default gen_random_uuid(),
    organization_id   uuid not null references organizations(id),
    farm_id           uuid not null references farms(id),
    batch_id          uuid not null,
    invoice_id        uuid not null,
    invoice_no        text not null,
    direction         text not null,
    counterparty_code text not null,
    counterparty_name text not null,
    issued_on         date not null,
    due_on            date,
    subtotal_idr      numeric(18,2) not null check (subtotal_idr >= 0),
    tax_idr           numeric(18,2) not null check (tax_idr >= 0),
    total_idr         numeric(18,2) not null check (total_idr >= 0),
    currency          text not null default 'IDR' check (currency = 'IDR'),
    unique (farm_id, invoice_id),
    foreign key (batch_id, farm_id) references com_export_batches(id, farm_id),
    foreign key (invoice_id, farm_id) references com_invoices(id, farm_id)
);

create index ix_com_export_batch_items_batch
    on com_export_batch_items (farm_id, batch_id);

create trigger trg_com_export_batch_items_append_only
    before update or delete on com_export_batch_items
    for each row execute function forbid_mutation();

-- Manager-only RLS: all writes go through Java API.
alter table com_invoices           enable row level security;
alter table com_export_batches     enable row level security;
alter table com_export_batch_items enable row level security;

create policy com_invoices_sel on com_invoices
    for select using (auth_has_farm_role(farm_id, 'manager'));
create policy com_export_batches_sel on com_export_batches
    for select using (auth_has_farm_role(farm_id, 'manager'));
create policy com_export_batch_items_sel on com_export_batch_items
    for select using (auth_has_farm_role(farm_id, 'manager'));

revoke insert, update, delete on com_invoices, com_export_batches, com_export_batch_items from authenticated;
grant select on com_invoices, com_export_batches, com_export_batch_items to authenticated;
