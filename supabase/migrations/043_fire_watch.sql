-- Bumi Agropastura - fire watch: daily rain, satellite hot spots and patrol rounds.
-- The backend is the only writer; users may only read.

create table fire_rain_days (
    farm_id    uuid not null references farms(id) on delete cascade,
    rain_date  date not null,
    rain_mm    numeric(8,2) not null check (rain_mm >= 0),
    fetched_at timestamptz not null default now(),
    primary key (farm_id, rain_date)
);

create table fire_hotspots (
    id          uuid primary key default gen_random_uuid(),
    farm_id     uuid not null references farms(id) on delete cascade,
    source      text not null,
    acquired_at timestamptz not null,
    latitude    numeric(9,5) not null,
    longitude   numeric(9,5) not null,
    confidence  text not null check (confidence in ('low', 'nominal', 'high')),
    frp         numeric(8,2),
    distance_km numeric(6,2) not null,
    bearing     text not null,
    created_at  timestamptz not null default now(),
    unique (farm_id, source, acquired_at, latitude, longitude)
);
create index ix_fire_hotspots_recent on fire_hotspots (farm_id, acquired_at desc);

create table fire_sync_status (
    farm_id         uuid primary key references farms(id) on delete cascade,
    last_fetched_at timestamptz,   -- last successful fetch
    last_status     text not null check (last_status in ('ok', 'failed', 'skipped_no_coords', 'skipped_no_key')),
    last_error      text,
    updated_at      timestamptz not null default now()
);

create table fire_patrols (
    id          uuid primary key,   -- made by the phone, so a resend is harmless
    farm_id     uuid not null references farms(id) on delete cascade,
    started_by  uuid not null,
    started_at  timestamptz not null,
    finished_at timestamptz,
    created_at  timestamptz not null default now(),
    unique (id, farm_id)
);
create index ix_fire_patrols_farm on fire_patrols (farm_id, started_at desc);

create table fire_patrol_stops (
    id         uuid primary key,
    patrol_id  uuid not null,
    farm_id    uuid not null,
    at         timestamptz not null,
    latitude   numeric(9,6),
    longitude  numeric(9,6),
    accuracy_m numeric(8,1),
    answers    jsonb not null,
    note       text,
    created_at timestamptz not null default now(),
    check ((latitude is null) = (longitude is null)),
    foreign key (patrol_id, farm_id) references fire_patrols (id, farm_id) on delete cascade
);
create index ix_fire_patrol_stops_patrol on fire_patrol_stops (patrol_id, at);

alter table attachments drop constraint attachments_subject_type_check;
alter table attachments add constraint attachments_subject_type_check
    check (subject_type in ('work_order', 'field_report', 'fire_stop'));

do $$
declare t text;
begin
    foreach t in array array['fire_rain_days', 'fire_hotspots', 'fire_sync_status', 'fire_patrols',
                             'fire_patrol_stops'] loop
        execute format('alter table %I enable row level security', t);
        execute format('create policy %I on %I for select using (auth_has_farm_role(farm_id, ''field_operator''))',
                       t || '_sel', t);
        execute format('revoke insert, update, delete on %I from authenticated', t);
        execute format('grant select on %I to authenticated', t);
    end loop;
end $$;
