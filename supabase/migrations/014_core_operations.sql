-- =====================================================================
-- 014_core_operations.sql
-- Mobile Phase 3: crop observations, harvest reports, livestock groups,
-- append-only livestock events and quarantine holds.
-- All writes go through the Java API; RLS grants read only.
-- =====================================================================

create table crop_observations (
    id            uuid primary key,
    farm_id       uuid not null references farms(id),
    zone_id       uuid not null,
    ec_ms_cm      numeric(8,3) check (ec_ms_cm >= 0),
    ph            numeric(4,2) check (ph between 0 and 14),
    do_mg_l       numeric(6,2) check (do_mg_l >= 0),
    water_temp_c  numeric(5,2),
    problem       text,
    severity      text check (severity in ('low', 'medium', 'high')),
    note          text,
    observed_at   timestamptz not null,
    recorded_by   uuid not null,
    created_at    timestamptz not null default now(),
    foreign key (zone_id, farm_id) references zones(id, farm_id)
);

create table harvest_reports (
    id            uuid primary key,
    farm_id       uuid not null references farms(id),
    zone_id       uuid not null,
    quantity      numeric(14,3) not null check (quantity >= 0),
    uom           text not null check (uom in ('kg', 't', 'bunch', 'crate', 'piece')),
    grade         text,
    note          text,
    observed_at   timestamptz not null,
    recorded_by   uuid not null,
    created_at    timestamptz not null default now(),
    foreign key (zone_id, farm_id) references zones(id, farm_id)
);

create table livestock_pens (
    id            uuid primary key default gen_random_uuid(),
    farm_id       uuid not null references farms(id),
    code          text not null,
    name          text not null,
    is_quarantine boolean not null default false,
    unique (farm_id, code),
    unique (id, farm_id)
);

create table animal_groups (
    id            uuid primary key default gen_random_uuid(),
    farm_id       uuid not null references farms(id),
    code          text not null,
    name          text not null,
    species       text not null check (species in ('cattle', 'buffalo', 'goat', 'sheep', 'pig', 'poultry', 'fish', 'other')),
    pen_id        uuid not null,
    initial_head  int not null check (initial_head >= 0),
    created_at    timestamptz not null default now(),
    unique (farm_id, code),
    unique (id, farm_id),
    foreign key (pen_id, farm_id) references livestock_pens(id, farm_id)
);

create table livestock_events (
    id              uuid primary key,
    farm_id         uuid not null references farms(id),
    group_id        uuid not null,
    event_type      text not null check (event_type in
                    ('feeding', 'weighing', 'health', 'treatment', 'vaccination', 'birth', 'mortality', 'movement', 'output')),
    head            int check (head > 0),
    quantity        numeric(14,3) check (quantity >= 0),
    uom             text check (uom in ('kg', 'l', 'piece', 'head')),
    item            text,
    product         text check (product in ('milk', 'egg', 'live_animal')),
    from_pen_id     uuid references livestock_pens(id),
    to_pen_id       uuid references livestock_pens(id),
    withdrawal_days int check (withdrawal_days between 0 and 3650),
    note            text,
    observed_at     timestamptz not null,
    recorded_by     uuid not null,
    created_at      timestamptz not null default now(),
    foreign key (group_id, farm_id) references animal_groups(id, farm_id)
);
create index ix_livestock_events_group on livestock_events (group_id, observed_at);

create table quarantine_holds (
    id            uuid primary key default gen_random_uuid(),
    farm_id       uuid not null references farms(id),
    group_id      uuid not null,
    reason        text not null check (length(btrim(reason)) > 0),
    starts_at     timestamptz not null,
    released_at   timestamptz check (released_at >= starts_at),
    created_by    uuid not null,
    released_by   uuid,
    foreign key (group_id, farm_id) references animal_groups(id, farm_id)
);
create unique index ux_quarantine_open on quarantine_holds (group_id) where released_at is null;

do $$
declare
    t text;
begin
    foreach t in array array['crop_observations', 'harvest_reports', 'livestock_events'] loop
        execute format('create trigger trg_%s_append_only before update or delete on %I'
                       ' for each row execute function forbid_mutation()', t, t);
    end loop;
    foreach t in array array['crop_observations', 'harvest_reports', 'livestock_pens',
                             'animal_groups', 'livestock_events', 'quarantine_holds'] loop
        execute format('alter table %I enable row level security', t);
        execute format('create policy %s_sel on %I for select'
                       ' using (auth_has_farm_role(farm_id, ''field_operator''))', t, t);
        execute format('grant select on %I to authenticated', t);
    end loop;
end $$;
