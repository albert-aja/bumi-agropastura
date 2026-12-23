-- =====================================================================
-- 013_livestock.sql
-- H2 / D3 Livestock Intelligence.
-- Herds/flocks, individual animal registry (ear tag / RFID, lineage), append-only head count
-- ledger (head count = sum of signed rows), weighings, ration plans, feeding logs, matings and
-- grazing rotations. All writes go through the Java API; RLS grants read only.
-- =====================================================================

create table lvs_groups (
    id              uuid primary key default gen_random_uuid(),
    organization_id uuid not null references organizations(id),
    farm_id         uuid not null references farms(id),
    code            text not null check (length(btrim(code)) between 1 and 40),
    name            text not null check (length(btrim(name)) between 1 and 120),
    species         text not null check (species in (
                        'cattle', 'buffalo', 'goat', 'sheep', 'pig', 'horse', 'rabbit',
                        'chicken', 'duck', 'quail', 'fish', 'shrimp', 'other')),
    purpose         text not null check (purpose in (
                        'meat', 'dairy', 'eggs', 'wool', 'breeding', 'draft', 'other')),
    created_by      uuid not null,
    created_at      timestamptz not null default now(),
    unique (farm_id, code)
);

create table lvs_animals (
    id              uuid primary key default gen_random_uuid(),
    organization_id uuid not null references organizations(id),
    farm_id         uuid not null references farms(id),
    group_id        uuid not null references lvs_groups(id),
    tag             text not null check (length(btrim(tag)) between 1 and 60),
    rfid            text check (length(btrim(rfid)) between 1 and 60),
    sex             text not null check (sex in ('female', 'male', 'unknown')),
    birth_date      date,
    dam_id          uuid references lvs_animals(id),
    sire_id         uuid references lvs_animals(id),
    status          text not null default 'active' check (status in ('active', 'sold', 'dead', 'culled')),
    created_by      uuid not null,
    created_at      timestamptz not null default now(),
    unique (farm_id, tag),
    unique (organization_id, rfid)
);
create index ix_lvs_animals_group on lvs_animals (farm_id, group_id, status);

-- One row per head change. quantity is signed. A move between groups is a transfer_out plus a
-- transfer_in sharing reference_id.
create table lvs_head_ledger (
    id           uuid primary key default gen_random_uuid(),
    farm_id      uuid not null references farms(id),
    group_id     uuid not null references lvs_groups(id),
    animal_id    uuid references lvs_animals(id),
    event_type   text not null check (event_type in (
                     'opening', 'birth', 'purchase', 'transfer_in', 'transfer_out',
                     'sale', 'death', 'cull', 'adjustment')),
    quantity     int not null check (quantity <> 0),
    event_date   date not null,
    reason       text,
    reference_id uuid,
    recorded_by  uuid not null,
    created_at   timestamptz not null default now(),
    constraint ck_lvs_head_sign check (
        (event_type in ('opening', 'birth', 'purchase', 'transfer_in') and quantity > 0)
     or (event_type in ('transfer_out', 'sale', 'death', 'cull') and quantity < 0)
     or (event_type = 'adjustment' and reason is not null and length(btrim(reason)) > 0)),
    constraint ck_lvs_head_animal check (animal_id is null or abs(quantity) = 1)
);
create index ix_lvs_head_group on lvs_head_ledger (farm_id, group_id, event_date);

create table lvs_weighings (
    id              uuid primary key default gen_random_uuid(),
    farm_id         uuid not null references farms(id),
    group_id        uuid not null references lvs_groups(id),
    animal_id       uuid references lvs_animals(id),
    weighed_on      date not null,
    head_count      int not null check (head_count > 0),
    total_weight_kg numeric(14,3) not null check (total_weight_kg > 0),
    recorded_by     uuid not null,
    created_at      timestamptz not null default now(),
    constraint ck_lvs_weigh_animal check (animal_id is null or head_count = 1)
);
create index ix_lvs_weigh_group on lvs_weighings (farm_id, group_id, weighed_on);

-- Latest plan with valid_from <= day wins, per group and feed item.
create table lvs_ration_plans (
    id              uuid primary key default gen_random_uuid(),
    farm_id         uuid not null references farms(id),
    group_id        uuid not null references lvs_groups(id),
    item_id         uuid not null references inv_items(id),
    kg_per_head_day numeric(10,4) not null check (kg_per_head_day >= 0),
    valid_from      date not null,
    created_by      uuid not null,
    created_at      timestamptz not null default clock_timestamp()
);
create index ix_lvs_ration_group on lvs_ration_plans (farm_id, group_id, item_id, valid_from desc);

-- Each feeding also draws the quantity from the inventory ledger (FEFO) in the same transaction.
create table lvs_feeding_logs (
    id          uuid primary key default gen_random_uuid(),
    farm_id     uuid not null references farms(id),
    group_id    uuid not null references lvs_groups(id),
    item_id     uuid not null references inv_items(id),
    fed_on      date not null,
    quantity    numeric(14,4) not null check (quantity > 0),  -- item uom
    quantity_kg numeric(14,4) not null check (quantity_kg > 0),
    head_count  int not null check (head_count > 0),
    recorded_by uuid not null,
    created_at  timestamptz not null default now()
);
create index ix_lvs_feed_group on lvs_feeding_logs (farm_id, group_id, fed_on);

create table lvs_matings (
    id              uuid primary key default gen_random_uuid(),
    farm_id         uuid not null references farms(id),
    dam_id          uuid not null references lvs_animals(id),
    sire_id         uuid references lvs_animals(id),
    bred_on         date not null,
    method          text not null check (method in ('natural', 'ai')),
    expected_due_on date,
    recorded_by     uuid not null,
    created_at      timestamptz not null default now()
);
create index ix_lvs_matings_dam on lvs_matings (farm_id, dam_id, bred_on desc);

-- A group occupies at most one paddock (block) at a time.
create table lvs_grazing (
    id          uuid primary key default gen_random_uuid(),
    farm_id     uuid not null references farms(id),
    group_id    uuid not null references lvs_groups(id),
    block_id    uuid not null references blocks(id),
    entered_on  date not null,
    exited_on   date check (exited_on >= entered_on),
    recorded_by uuid not null,
    created_at  timestamptz not null default now()
);
create unique index ux_lvs_grazing_current on lvs_grazing (group_id) where exited_on is null;
create index ix_lvs_grazing_farm on lvs_grazing (farm_id, entered_on desc);

-- Only the current group and the status of an animal may change; a removed animal stays removed.
create function guard_lvs_animal() returns trigger language plpgsql as $$
begin
    if tg_op = 'DELETE' then
        raise exception 'animals cannot be deleted' using errcode = '55000';
    end if;
    if to_jsonb(new) - 'group_id' - 'status' is distinct from to_jsonb(old) - 'group_id' - 'status' then
        raise exception 'animal facts are immutable' using errcode = '55000';
    end if;
    if old.status <> 'active' then
        raise exception 'animal is % and cannot change', old.status using errcode = '23514';
    end if;
    return new;
end $$;
create trigger trg_lvs_animals_guard before update or delete on lvs_animals
    for each row execute function guard_lvs_animal();

-- A grazing row is closed once; nothing else changes.
create function guard_lvs_grazing() returns trigger language plpgsql as $$
begin
    if tg_op = 'DELETE' then
        raise exception 'grazing records cannot be deleted' using errcode = '55000';
    end if;
    if old.exited_on is not null
       or to_jsonb(new) - 'exited_on' is distinct from to_jsonb(old) - 'exited_on' then
        raise exception 'grazing facts are immutable' using errcode = '55000';
    end if;
    return new;
end $$;
create trigger trg_lvs_grazing_guard before update or delete on lvs_grazing
    for each row execute function guard_lvs_grazing();

do $$
declare t text;
begin
    foreach t in array array['lvs_groups', 'lvs_head_ledger', 'lvs_weighings', 'lvs_ration_plans',
                             'lvs_feeding_logs', 'lvs_matings']
    loop
        execute format('create trigger trg_%s_append_only before update or delete on %I'
                       || ' for each row execute function forbid_mutation()', t, t);
    end loop;
    foreach t in array array['lvs_groups', 'lvs_animals', 'lvs_head_ledger', 'lvs_weighings',
                             'lvs_ration_plans', 'lvs_feeding_logs', 'lvs_matings', 'lvs_grazing']
    loop
        execute format('alter table %I enable row level security', t);
        execute format('create policy %I on %I for select using (auth_has_farm_role(farm_id, ''field_operator''))',
                       t || '_sel', t);
        execute format('grant select on %I to authenticated', t);
    end loop;
end $$;
