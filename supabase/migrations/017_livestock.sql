-- =====================================================================
-- 017_livestock.sql
-- H2 / D3 Livestock Intelligence on top of 014.
-- One herd registry (animal_groups) and one append-only herd ledger (livestock_events), shared by
-- the mobile field API and the livestock API. Adds individual animals, rations, matings and grazing.
-- =====================================================================

create table lvs_animals (
    id              uuid primary key default gen_random_uuid(),
    organization_id uuid not null references organizations(id),
    farm_id         uuid not null references farms(id),
    group_id        uuid not null,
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
    unique (organization_id, rfid),
    foreign key (group_id, farm_id) references animal_groups(id, farm_id)
);
create index ix_lvs_animals_group on lvs_animals (farm_id, group_id, status);

-- New ledger event kinds. head is positive except for a signed adjustment.
alter table livestock_events
    drop constraint livestock_events_event_type_check,
    drop constraint livestock_events_head_check,
    add constraint livestock_events_event_type_check check (event_type in (
        'feeding', 'weighing', 'health', 'treatment', 'vaccination', 'birth', 'mortality', 'movement', 'output',
        'purchase', 'sale', 'cull', 'adjustment', 'transfer_in', 'transfer_out')),
    add constraint livestock_events_head_check check (head <> 0 and (head > 0 or event_type = 'adjustment')),
    add column animal_id    uuid references lvs_animals(id),
    add column item_id      uuid references inv_items(id),
    add column reference_id uuid;

-- The only definition of how an event changes a head count.
create function livestock_head_delta(e livestock_events) returns int language sql immutable as $$
    select coalesce(case
        when e.event_type in ('birth', 'purchase', 'transfer_in', 'adjustment') then e.head
        when e.event_type in ('mortality', 'sale', 'cull', 'transfer_out') or e.product = 'live_animal' then -e.head
    end, 0)
$$;

-- The calendar day of an event is the farm's day, never the database session's.
create function livestock_day(p_farm uuid, p_at timestamptz) returns date language sql stable as $$
    select (p_at at time zone f.timezone)::date from farms f where f.id = p_farm
$$;

-- Latest plan with valid_from <= day wins, per group and feed item.
create table lvs_ration_plans (
    id              uuid primary key default gen_random_uuid(),
    farm_id         uuid not null references farms(id),
    group_id        uuid not null,
    item_id         uuid not null references inv_items(id),
    kg_per_head_day numeric(10,4) not null check (kg_per_head_day >= 0),
    valid_from      date not null,
    created_by      uuid not null,
    created_at      timestamptz not null default clock_timestamp(),
    foreign key (group_id, farm_id) references animal_groups(id, farm_id)
);
create index ix_lvs_ration_group on lvs_ration_plans (farm_id, group_id, item_id, valid_from desc);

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

-- A group occupies at most one paddock (block) at a time. Pens (014) are housing; blocks are pasture.
create table lvs_grazing (
    id          uuid primary key default gen_random_uuid(),
    farm_id     uuid not null references farms(id),
    group_id    uuid not null,
    block_id    uuid not null references blocks(id),
    entered_on  date not null,
    exited_on   date check (exited_on >= entered_on),
    recorded_by uuid not null,
    created_at  timestamptz not null default now(),
    foreign key (group_id, farm_id) references animal_groups(id, farm_id)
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
    foreach t in array array['lvs_ration_plans', 'lvs_matings'] loop
        execute format('create trigger trg_%s_append_only before update or delete on %I'
                       || ' for each row execute function forbid_mutation()', t, t);
    end loop;
    foreach t in array array['lvs_animals', 'lvs_ration_plans', 'lvs_matings', 'lvs_grazing'] loop
        execute format('alter table %I enable row level security', t);
        execute format('create policy %I on %I for select using (auth_has_farm_role(farm_id, ''field_operator''))',
                       t || '_sel', t);
        execute format('grant select on %I to authenticated', t);
    end loop;
end $$;
