-- =====================================================================
-- 064_budgets_margin.sql
-- H2 Slice 8: Budgets & Margin (D9).
-- Money/cost management & CSV export only — NO banking/payments,
-- NO general ledger. Missing costs remain NULL / incomplete = true.
-- Manager/owner-only RLS on all four tables and two views.
-- =====================================================================

-- 1. Organization-level overhead allocation policy
create table finance_allocation_policies (
    organization_id uuid primary key references organizations(id) on delete cascade,
    crop_basis      text not null default 'area_ha' check (crop_basis in ('area_ha', 'output_kg')),
    livestock_basis text not null default 'head_days' check (livestock_basis in ('head_days', 'output_kg')),
    overhead_split  text not null default 'direct_cost' check (overhead_split in ('direct_cost', 'equal')),
    currency        text not null default 'IDR',
    updated_by      uuid,
    updated_at      timestamptz not null default now()
);

-- 2. Append-only farm expenses (direct or farm-wide overhead)
create table farm_expenses (
    id           uuid primary key,
    farm_id      uuid not null references farms(id),
    expense_date date not null,
    category     text not null check (category in (
        'seed', 'fertilizer', 'chemical', 'feed', 'vet_health', 'labour',
        'fuel_energy', 'repairs', 'land_rent', 'utilities', 'transport', 'overhead', 'other'
    )),
    target_type  text not null default 'farm' check (target_type in ('farm', 'block', 'zone', 'batch', 'herd')),
    block_id     uuid,
    zone_id      uuid,
    batch_id     uuid references batches(id),
    group_id     uuid,
    description  text not null check (length(btrim(description)) between 1 and 240),
    vendor_name  text check (vendor_name is null or length(btrim(vendor_name)) <= 120),
    amount_idr   numeric(16,2) not null check (amount_idr >= 0),
    currency     text not null default 'IDR',
    receipt_ref  text check (receipt_ref is null or length(btrim(receipt_ref)) <= 80),
    note         text check (note is null or length(note) <= 1000),
    recorded_by  uuid not null,
    created_at   timestamptz not null default now(),
    corrects_id  uuid references farm_expenses(id),
    voided       boolean not null default false,
    foreign key (block_id, farm_id) references blocks(id, farm_id),
    foreign key (zone_id, farm_id) references zones(id, farm_id),
    foreign key (group_id, farm_id) references animal_groups(id, farm_id),
    check (
        (target_type = 'farm'  and block_id is null and zone_id is null and batch_id is null and group_id is null) or
        (target_type = 'block' and block_id is not null and zone_id is null and batch_id is null and group_id is null) or
        (target_type = 'zone'  and zone_id is not null and batch_id is null and group_id is null) or
        (target_type = 'batch' and batch_id is not null and group_id is null) or
        (target_type = 'herd'  and group_id is not null and block_id is null and zone_id is null and batch_id is null)
    )
);

create unique index if not exists ux_farm_expenses_corrects
    on farm_expenses (corrects_id) where corrects_id is not null;
create index if not exists ix_farm_expenses_farm_date
    on farm_expenses (farm_id, expense_date desc);

create trigger trg_farm_expenses_append_only
    before update or delete on farm_expenses
    for each row execute function forbid_mutation();

create view current_farm_expenses with (security_invoker = true) as
    select e.*
      from farm_expenses e
     where not e.voided
       and not exists (select 1 from farm_expenses c where c.corrects_id = e.id);

-- 3. Append-only simple income entries (direct or farm-level)
create table farm_income (
    id            uuid primary key,
    farm_id       uuid not null references farms(id),
    income_date   date not null,
    source_type   text not null check (source_type in (
        'crop_sale', 'palm_ffb', 'livestock_sale', 'milk_egg_wool', 'byproduct', 'other'
    )),
    target_type   text not null default 'farm' check (target_type in ('farm', 'block', 'zone', 'batch', 'herd')),
    block_id      uuid,
    zone_id       uuid,
    batch_id      uuid references batches(id),
    group_id      uuid,
    trace_lot_id  uuid references trace_lots(id),
    buyer_name    text check (buyer_name is null or length(btrim(buyer_name)) <= 120),
    product_label text not null check (length(btrim(product_label)) between 1 and 160),
    quantity      numeric(14,3) check (quantity is null or quantity > 0),
    uom_code      text references uom_definitions(code),
    unit_price_idr numeric(14,2) check (unit_price_idr is null or unit_price_idr >= 0),
    amount_idr    numeric(16,2) not null check (amount_idr >= 0),
    currency      text not null default 'IDR',
    note          text check (note is null or length(note) <= 1000),
    recorded_by   uuid not null,
    created_at    timestamptz not null default now(),
    corrects_id   uuid references farm_income(id),
    voided        boolean not null default false,
    foreign key (block_id, farm_id) references blocks(id, farm_id),
    foreign key (zone_id, farm_id) references zones(id, farm_id),
    foreign key (group_id, farm_id) references animal_groups(id, farm_id),
    check (
        (target_type = 'farm'  and block_id is null and zone_id is null and batch_id is null and group_id is null) or
        (target_type = 'block' and block_id is not null and zone_id is null and batch_id is null and group_id is null) or
        (target_type = 'zone'  and zone_id is not null and batch_id is null and group_id is null) or
        (target_type = 'batch' and batch_id is not null and group_id is null) or
        (target_type = 'herd'  and group_id is not null and block_id is null and zone_id is null and batch_id is null)
    )
);

create unique index if not exists ux_farm_income_corrects
    on farm_income (corrects_id) where corrects_id is not null;
create index if not exists ix_farm_income_farm_date
    on farm_income (farm_id, income_date desc);

create trigger trg_farm_income_append_only
    before update or delete on farm_income
    for each row execute function forbid_mutation();

create view current_farm_income with (security_invoker = true) as
    select i.*
      from farm_income i
     where not i.voided
       and not exists (select 1 from farm_income c where c.corrects_id = i.id);

-- 4. Budgets (budget vs actual variance)
create table farm_budgets (
    id                 uuid primary key default gen_random_uuid(),
    farm_id            uuid not null references farms(id),
    budget_code        text not null check (length(btrim(budget_code)) between 1 and 40),
    name               text not null check (length(btrim(name)) between 1 and 120),
    period_start       date not null,
    period_end         date not null,
    category           text not null check (category in (
        'seed', 'fertilizer', 'chemical', 'feed', 'vet_health', 'labour',
        'fuel_energy', 'repairs', 'land_rent', 'utilities', 'transport', 'overhead', 'other', 'all'
    )),
    target_type        text not null default 'farm' check (target_type in ('farm', 'block', 'zone', 'batch', 'herd')),
    block_id           uuid,
    zone_id            uuid,
    batch_id           uuid references batches(id),
    group_id           uuid,
    planned_amount_idr numeric(16,2) not null check (planned_amount_idr >= 0),
    currency           text not null default 'IDR',
    status             text not null default 'active' check (status in ('draft', 'active', 'archived')),
    notes              text check (notes is null or length(notes) <= 1000),
    created_by         uuid not null,
    created_at         timestamptz not null default now(),
    updated_at         timestamptz not null default now(),
    unique (farm_id, budget_code),
    check (period_end >= period_start),
    foreign key (block_id, farm_id) references blocks(id, farm_id),
    foreign key (zone_id, farm_id) references zones(id, farm_id),
    foreign key (group_id, farm_id) references animal_groups(id, farm_id),
    check (
        (target_type = 'farm'  and block_id is null and zone_id is null and batch_id is null and group_id is null) or
        (target_type = 'block' and block_id is not null and zone_id is null and batch_id is null and group_id is null) or
        (target_type = 'zone'  and zone_id is not null and batch_id is null and group_id is null) or
        (target_type = 'batch' and batch_id is not null and group_id is null) or
        (target_type = 'herd'  and group_id is not null and block_id is null and zone_id is null and batch_id is null)
    )
);

create index if not exists ix_farm_budgets_farm_period
    on farm_budgets (farm_id, status, period_start, period_end);

-- 5. Manager-only RLS: all writes go through Java API
alter table finance_allocation_policies enable row level security;
alter table farm_expenses               enable row level security;
alter table farm_income                 enable row level security;
alter table farm_budgets                enable row level security;

create policy fin_alloc_sel on finance_allocation_policies
    for select using (auth_has_org_role(organization_id, 'manager'));
create policy farm_expenses_sel on farm_expenses
    for select using (auth_has_farm_role(farm_id, 'manager'));
create policy farm_income_sel on farm_income
    for select using (auth_has_farm_role(farm_id, 'manager'));
create policy farm_budgets_sel on farm_budgets
    for select using (auth_has_farm_role(farm_id, 'manager'));

revoke insert, update, delete on finance_allocation_policies, farm_expenses, farm_income, farm_budgets from authenticated;
grant select on finance_allocation_policies, farm_expenses, current_farm_expenses,
    farm_income, current_farm_income, farm_budgets to authenticated;
