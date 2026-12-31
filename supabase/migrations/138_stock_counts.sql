-- =====================================================================
-- 138_stock_counts.sql
-- Procurement slice C: physical stock counts. A count changes no stock
-- until a supervisor posts it, and each correction is an adjustment row
-- in the append-only ledger.
-- =====================================================================

create table inv_stock_counts (
    id              uuid primary key,
    organization_id uuid not null references organizations(id),
    farm_id         uuid not null references farms(id),
    bin_id          uuid not null references inv_bins(id),
    counted_at      timestamptz not null,
    notes           text check (notes is null or length(notes) <= 1000),
    status          text not null default 'submitted' check (status in ('submitted', 'posted', 'rejected')),
    recorded_by     uuid not null,
    created_at      timestamptz not null default now(),
    decided_by      uuid,
    decided_at      timestamptz,
    decision_note   text check (decision_note is null or length(decision_note) <= 500),
    unique (id, farm_id)
);
create index ix_inv_stock_counts_status on inv_stock_counts (farm_id, status, counted_at desc);

create table inv_stock_count_lines (
    id              uuid primary key default gen_random_uuid(),
    organization_id uuid not null references organizations(id),
    farm_id         uuid not null references farms(id),
    count_id        uuid not null,
    item_id         uuid not null references inv_items(id),
    lot_id          uuid references inv_lots(id),
    found_lot_code  text check (found_lot_code is null or length(btrim(found_lot_code)) between 1 and 80),
    counted_qty     numeric(14,4) not null check (counted_qty >= 0),
    check ((lot_id is null) <> (found_lot_code is null)),
    unique (count_id, lot_id),
    unique (id, farm_id),
    foreign key (count_id, farm_id) references inv_stock_counts(id, farm_id)
);
create index ix_inv_stock_count_lines_count on inv_stock_count_lines (farm_id, count_id);

create table inv_stock_count_postings (
    id              uuid primary key default gen_random_uuid(),
    organization_id uuid not null references organizations(id),
    farm_id         uuid not null references farms(id),
    line_id         uuid not null,
    applied         boolean not null,
    book_qty        numeric(14,4) not null,
    correction_qty  numeric(14,4) not null,
    movement_timing text check (movement_timing in ('before_count', 'after_count')),
    reason          text check (reason is null or length(reason) <= 300),
    ledger_id       uuid references inv_ledger(id),
    created_at      timestamptz not null default now(),
    unique (line_id),
    foreign key (line_id, farm_id) references inv_stock_count_lines(id, farm_id)
);
create index ix_inv_stock_count_postings_farm on inv_stock_count_postings (farm_id, line_id);

create function guard_inv_stock_count() returns trigger language plpgsql as $$
begin
    if tg_op = 'DELETE' then
        raise exception 'stock counts cannot be deleted' using errcode = '55000';
    end if;
    if old.status <> 'submitted' then
        raise exception 'a % stock count cannot change', old.status using errcode = '55000';
    end if;
    return new;
end $$;
create trigger trg_inv_stock_counts_guard before update or delete on inv_stock_counts
    for each row execute function guard_inv_stock_count();
create trigger trg_inv_stock_count_lines_append_only before update or delete on inv_stock_count_lines
    for each row execute function forbid_mutation();
create trigger trg_inv_stock_count_postings_append_only before update or delete on inv_stock_count_postings
    for each row execute function forbid_mutation();

alter table inv_stock_counts enable row level security;
alter table inv_stock_count_lines enable row level security;
alter table inv_stock_count_postings enable row level security;
create policy inv_stock_counts_sel on inv_stock_counts for select
    using (auth_has_farm_role(farm_id, 'field_operator'));
create policy inv_stock_count_lines_sel on inv_stock_count_lines for select
    using (auth_has_farm_role(farm_id, 'field_operator'));
create policy inv_stock_count_postings_sel on inv_stock_count_postings for select
    using (auth_has_farm_role(farm_id, 'supervisor'));

alter table inv_ledger drop constraint ck_inv_ledger_reference_type;
alter table inv_ledger add constraint ck_inv_ledger_reference_type check (reference_type in (
    'work_order', 'zone', 'herd', 'aqua_cohort', 'bioconversion_batch', 'equipment', 'reservation', 'manual',
    'goods_receipt', 'stock_count'));

call public.apply_api_policies();
