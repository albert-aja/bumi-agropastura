-- =====================================================================
-- 062_plantation_nursery.sql
-- H2 Slice 6: Plantation stands & age groups, append-only palm counts,
-- nursery seedling batches & movements, and replanting plans (D2a).
-- Planning and cost-tracking only; missing costs remain NULL.
-- =====================================================================

create table plantation_stands (
    id                 uuid primary key default gen_random_uuid(),
    farm_id            uuid not null references farms(id),
    block_id           uuid not null,
    stand_code         text not null check (length(btrim(stand_code)) between 1 and 40),
    planting_year      int not null check (planting_year between 1950 and 2100),
    crop_variety       text check (crop_variety is null or length(btrim(crop_variety)) <= 120),
    area_ha            numeric(10,3) check (area_ha > 0),
    initial_palm_count int not null check (initial_palm_count >= 0),
    status             text not null default 'immature'
                       check (status in ('immature', 'mature', 'replanting', 'cleared')),
    notes              text check (notes is null or length(notes) <= 1000),
    created_by         uuid not null,
    created_at         timestamptz not null default now(),
    unique (farm_id, block_id, stand_code),
    unique (id, farm_id),
    foreign key (block_id, farm_id) references blocks(id, farm_id)
);

create table plantation_palm_counts (
    id          uuid primary key,
    farm_id     uuid not null references farms(id),
    stand_id    uuid not null,
    counted_on  date not null,
    event_type  text not null check (event_type in ('census', 'infill', 'mortality', 'cull', 'replant_clear')),
    delta_count int not null,
    reason      text check (reason is null or length(reason) <= 500),
    recorded_by uuid not null,
    created_at  timestamptz not null default now(),
    foreign key (stand_id, farm_id) references plantation_stands(id, farm_id)
);

create index if not exists ix_plantation_palm_counts_stand
    on plantation_palm_counts (stand_id, counted_on desc);

create trigger trg_plantation_palm_counts_append_only
    before update or delete on plantation_palm_counts
    for each row execute function forbid_mutation();

create table nursery_batches (
    id                uuid primary key default gen_random_uuid(),
    farm_id           uuid not null references farms(id),
    batch_code        text not null check (length(btrim(batch_code)) between 1 and 40),
    variety           text not null check (length(btrim(variety)) between 1 and 120),
    seed_source       text check (seed_source is null or length(btrim(seed_source)) <= 160),
    stage             text not null default 'pre_nursery'
                      check (stage in ('pre_nursery', 'main_nursery', 'ready', 'depleted', 'closed')),
    sown_on           date not null,
    expected_ready_on date,
    initial_seedlings int not null check (initial_seedlings > 0),
    unit_cost_idr     numeric(14,2) check (unit_cost_idr >= 0),
    currency          text not null default 'IDR',
    notes             text check (notes is null or length(notes) <= 1000),
    created_by        uuid not null,
    created_at        timestamptz not null default now(),
    unique (farm_id, batch_code),
    unique (id, farm_id)
);

create table nursery_movements (
    id            uuid primary key,
    farm_id       uuid not null references farms(id),
    batch_id      uuid not null,
    moved_on      date not null,
    movement_type text not null check (movement_type in ('sown', 'transfer_main', 'cull', 'mortality', 'transplant_out')),
    quantity      int not null,
    dest_block_id uuid,
    dest_stand_id uuid,
    reason        text check (reason is null or length(reason) <= 500),
    recorded_by   uuid not null,
    created_at    timestamptz not null default now(),
    foreign key (batch_id, farm_id) references nursery_batches(id, farm_id),
    foreign key (dest_block_id, farm_id) references blocks(id, farm_id),
    foreign key (dest_stand_id, farm_id) references plantation_stands(id, farm_id)
);

create index if not exists ix_nursery_movements_batch
    on nursery_movements (batch_id, moved_on desc);

create trigger trg_nursery_movements_append_only
    before update or delete on nursery_movements
    for each row execute function forbid_mutation();

create table replanting_plans (
    id                 uuid primary key default gen_random_uuid(),
    farm_id            uuid not null references farms(id),
    block_id           uuid not null,
    stand_id           uuid,
    plan_code          text not null check (length(btrim(plan_code)) between 1 and 40),
    planned_year       int not null check (planned_year between 2000 and 2100),
    area_ha            numeric(10,3) check (area_ha > 0),
    target_seedlings   int not null check (target_seedlings > 0),
    nursery_batch_id   uuid,
    status             text not null default 'planned'
                       check (status in ('planned', 'approved', 'in_progress', 'completed', 'cancelled')),
    estimated_cost_idr numeric(16,2) check (estimated_cost_idr >= 0),
    currency           text not null default 'IDR',
    notes              text check (notes is null or length(notes) <= 1000),
    created_by         uuid not null,
    created_at         timestamptz not null default now(),
    updated_at         timestamptz not null default now(),
    unique (farm_id, plan_code),
    foreign key (block_id, farm_id) references blocks(id, farm_id),
    foreign key (stand_id, farm_id) references plantation_stands(id, farm_id),
    foreign key (nursery_batch_id, farm_id) references nursery_batches(id, farm_id)
);

-- RLS: read-only for authenticated role; all writes go through Java API
alter table plantation_stands      enable row level security;
alter table plantation_palm_counts enable row level security;
alter table nursery_batches        enable row level security;
alter table nursery_movements      enable row level security;
alter table replanting_plans       enable row level security;

create policy plantation_stands_sel on plantation_stands for select using (auth_has_farm_role(farm_id, 'field_operator'));
create policy plantation_palm_counts_sel on plantation_palm_counts for select using (auth_has_farm_role(farm_id, 'field_operator'));
create policy nursery_batches_sel on nursery_batches for select using (auth_has_farm_role(farm_id, 'field_operator'));
create policy nursery_movements_sel on nursery_movements for select using (auth_has_farm_role(farm_id, 'field_operator'));
create policy replanting_plans_sel on replanting_plans for select using (auth_has_farm_role(farm_id, 'field_operator'));

revoke insert, update, delete on plantation_stands, plantation_palm_counts, nursery_batches, nursery_movements, replanting_plans from authenticated;
grant select on plantation_stands, plantation_palm_counts, nursery_batches, nursery_movements, replanting_plans to authenticated;
