-- Aquaculture foundation: profiles, water units, cohorts, water readings, cohort events.
-- Advisory and records only: nothing here drives a pump, aerator or feeder.

-- =====================================================================
-- 1. module flag (per organization, off by default) and farm scope
-- =====================================================================
alter table org_module_configs drop constraint org_module_configs_module_key_check;
alter table org_module_configs add constraint org_module_configs_module_key_check check (module_key in (
    'crop_plantation', 'horticulture_hydroponics', 'livestock', 'water_iot',
    'field_ops', 'inventory', 'health_biosecurity',
    'post_production', 'commerce_b2b', 'ag_business', 'aquaculture'));

create or replace function seed_default_org_modules()
returns trigger language plpgsql security definer set search_path = public as $$
begin
    insert into org_module_configs (organization_id, module_key, enabled)
    values
        (new.id, 'crop_plantation',          true),
        (new.id, 'horticulture_hydroponics', true),
        (new.id, 'livestock',                true),
        (new.id, 'water_iot',                true),
        (new.id, 'field_ops',                true),
        (new.id, 'inventory',                true),
        (new.id, 'health_biosecurity',       true),
        (new.id, 'ag_business',              true),
        (new.id, 'post_production',          false),
        (new.id, 'commerce_b2b',             false),
        (new.id, 'aquaculture',              false)
    on conflict (organization_id, module_key) do nothing;
    return new;
end $$;

insert into org_module_configs (organization_id, module_key, enabled)
select id, 'aquaculture', false from organizations
on conflict (organization_id, module_key) do nothing;

alter table farm_memberships drop constraint ck_fm_scopes;
alter table farm_memberships add constraint ck_fm_scopes check (
    cardinality(scopes) > 0
    and scopes <@ array['all', 'crop', 'livestock', 'inventory', 'equipment', 'post_production', 'commerce',
                        'water', 'sensors', 'map', 'field_ops', 'aquaculture']::text[]);

-- =====================================================================
-- 2. profiles (organization_id null = global template)
-- =====================================================================
create table aqua_profiles (
    id              uuid primary key default gen_random_uuid(),
    organization_id uuid references organizations(id),
    code            text not null,
    name            text not null,
    commodity_group text not null check (commodity_group in (
        'finfish_fresh_brackish', 'finfish_marine', 'crustacean', 'bivalve', 'macroalgae')),
    uses_feed       boolean not null,
    created_at      timestamptz not null default now(),
    constraint ck_aqua_profiles_feed check (uses_feed = (commodity_group not in ('bivalve', 'macroalgae')))
);
create unique index ux_aqua_profiles_code_global on aqua_profiles (code) where organization_id is null;
create unique index ux_aqua_profiles_code_org on aqua_profiles (organization_id, code) where organization_id is not null;

-- A null limit means "not set", never "no limit is safe".
create table aqua_profile_versions (
    id                         uuid primary key default gen_random_uuid(),
    aqua_profile_id            uuid not null references aqua_profiles(id),
    version_no                 int not null check (version_no > 0),
    effective_from             date not null,
    temp_min_c                 numeric,
    temp_max_c                 numeric,
    do_min_mg_l                numeric check (do_min_mg_l >= 0),
    ph_min                     numeric check (ph_min between 0 and 14),
    ph_max                     numeric check (ph_max between 0 and 14),
    salinity_min_psu           numeric check (salinity_min_psu >= 0),
    salinity_max_psu           numeric check (salinity_max_psu >= 0),
    nh3_max_mg_l               numeric check (nh3_max_mg_l >= 0),
    stocking_unit              text check (stocking_unit in (
        'head_per_m3', 'kg_per_m3', 'head_per_m2', 'kg_per_m2', 'kg_per_line_m')),
    max_stocking_density       numeric check (max_stocking_density > 0),
    target_fcr                 numeric check (target_fcr > 0),
    expected_moisture_loss_pct numeric check (expected_moisture_loss_pct between 0 and 100),
    created_at                 timestamptz not null default now(),
    unique (aqua_profile_id, version_no),
    check (max_stocking_density is null or stocking_unit is not null)
);
create trigger trg_aqua_profile_versions_immutable before update or delete on aqua_profile_versions
    for each row execute function forbid_mutation();

-- =====================================================================
-- 3. water units and cohorts
-- =====================================================================
create table water_units (
    id            uuid primary key default gen_random_uuid(),
    farm_id       uuid not null references farms(id),
    code          text not null,
    name          text not null,
    unit_type     text not null check (unit_type in (
        'earthen_pond', 'biofloc_tank', 'ras_tank', 'marine_cage', 'raft_rack', 'longline_plot')),
    water_type    text not null check (water_type in ('freshwater', 'brackish', 'marine')),
    volume_m3     numeric check (volume_m3 > 0),
    area_m2       numeric check (area_m2 > 0),
    depth_m       numeric check (depth_m > 0),
    line_length_m numeric check (line_length_m > 0),
    is_active     boolean not null default true,
    created_at    timestamptz not null default now(),
    unique (farm_id, code),
    unique (id, farm_id)
);

alter table trace_lots add constraint uq_trace_lots_id_farm unique (id, farm_id);

create table aqua_cohorts (
    id                      uuid primary key default gen_random_uuid(),
    farm_id                 uuid not null references farms(id),
    water_unit_id           uuid not null,
    aqua_profile_version_id uuid not null references aqua_profile_versions(id),
    code                    text not null,
    status                  text not null default 'planned' check (status in (
        'planned', 'active', 'quarantined', 'harvested', 'cancelled')),
    culture_mode            text not null default 'monoculture' check (culture_mode in ('monoculture', 'polyculture')),
    sub_slot_key            varchar(40) not null default 'default' check (btrim(sub_slot_key) <> ''),
    start_date              date not null,
    end_date                date,
    initial_count           bigint check (initial_count > 0),
    initial_biomass_kg      numeric check (initial_biomass_kg > 0),
    origin_lot_id           uuid,
    withdrawal_until_date   date,
    created_by              uuid,
    created_at              timestamptz not null default now(),
    unique (farm_id, code),
    unique (id, farm_id),
    foreign key (water_unit_id, farm_id) references water_units(id, farm_id),
    foreign key (origin_lot_id, farm_id) references trace_lots(id, farm_id),
    check (culture_mode <> 'monoculture' or sub_slot_key = 'default'),
    -- end = start is an empty range: a cohort cancelled or closed the day it started
    check (end_date is null or end_date >= start_date),
    check (status <> 'harvested' or end_date is not null),
    constraint aqua_cohorts_slot_no_overlap exclude using gist (
        water_unit_id with =, sub_slot_key with =,
        daterange(start_date, coalesce(end_date, date '9999-12-31'), '[)') with &&)
        where (status in ('planned', 'active', 'quarantined')),
    -- a monoculture never shares a unit with a polyculture, whatever the slot names
    constraint aqua_cohorts_mode_no_overlap exclude using gist (
        water_unit_id with =, culture_mode with <>,
        daterange(start_date, coalesce(end_date, date '9999-12-31'), '[)') with &&)
        where (status in ('planned', 'active', 'quarantined'))
);
create index ix_aqua_cohorts_farm on aqua_cohorts (farm_id, status);

-- =====================================================================
-- 4. water quality (revisioned; only is_current true -> false may change)
-- =====================================================================
create table water_quality_readings (
    id            uuid primary key default gen_random_uuid(),
    farm_id       uuid not null references farms(id),
    water_unit_id uuid not null,
    reading_at    timestamptz not null,
    temp_c        numeric check (temp_c between -5 and 60),
    do_mg_l       numeric check (do_mg_l between 0 and 50),
    ph            numeric check (ph between 0 and 14),
    salinity_psu  numeric check (salinity_psu between 0 and 100),
    nh3_mg_l      numeric check (nh3_mg_l between 0 and 1000),
    source        text not null check (source in ('manual', 'iot_sensor', 'lab', 'imported', 'simulated')),
    quality       text not null check (quality in ('measured', 'imported', 'estimated', 'missing')),
    revision      int not null default 1 check (revision > 0),
    is_current    boolean not null default true,
    recorded_by   uuid not null,
    created_at    timestamptz not null default now(),
    foreign key (water_unit_id, farm_id) references water_units(id, farm_id),
    unique (water_unit_id, reading_at, revision),
    -- 'missing' means every measurement is null, and only then
    constraint ck_wqr_missing check ((quality = 'missing') =
        (num_nonnulls(temp_c, do_mg_l, ph, salinity_psu, nh3_mg_l) = 0))
);
create unique index ux_wqr_current on water_quality_readings (water_unit_id, reading_at) where is_current;

create function water_quality_readings_guard() returns trigger language plpgsql as $$
begin
    if tg_op = 'DELETE' then
        raise exception 'water quality readings are append-only' using errcode = '55000';
    end if;
    if (to_jsonb(new) - 'is_current') is distinct from (to_jsonb(old) - 'is_current')
       or (new.is_current and not old.is_current) then
        raise exception 'water quality readings are immutable except demotion of is_current' using errcode = '55000';
    end if;
    return new;
end $$;
create trigger trg_water_quality_readings_guard before update or delete on water_quality_readings
    for each row execute function water_quality_readings_guard();

-- =====================================================================
-- 5. cohort events (append-only; a mistake is fixed by a new row)
-- =====================================================================
create table aqua_cohort_events (
    id                uuid primary key default gen_random_uuid(),
    farm_id           uuid not null references farms(id),
    cohort_id         uuid not null,
    event_at          timestamptz not null,
    event_type        text not null check (event_type in (
        'stocking', 'sampling', 'mortality', 'feeding', 'treatment',
        'cutting_harvest', 'full_harvest', 'drying_yield')),
    count_qty         bigint check (count_qty > 0),
    weight_kg         numeric check (weight_kg >= 0),
    avg_weight_g      numeric check (avg_weight_g > 0),
    moisture_pct      numeric check (moisture_pct between 0 and 100),
    withdrawal_days   int check (withdrawal_days between 0 and 3650),
    reference_id      uuid,
    notes             text check (length(notes) <= 2000),
    corrects_event_id uuid,
    recorded_by       uuid not null,
    created_at        timestamptz not null default now(),
    unique (id, cohort_id),
    unique (corrects_event_id),
    foreign key (cohort_id, farm_id) references aqua_cohorts(id, farm_id),
    foreign key (corrects_event_id, cohort_id) references aqua_cohort_events(id, cohort_id),
    constraint ck_ace_required check (case event_type
        when 'stocking' then num_nonnulls(count_qty, weight_kg) > 0
        when 'sampling' then avg_weight_g is not null
        when 'mortality' then num_nonnulls(count_qty, weight_kg) > 0
        when 'feeding' then weight_kg is not null
        when 'treatment' then withdrawal_days is not null and btrim(coalesce(notes, '')) <> ''
        when 'cutting_harvest' then num_nonnulls(count_qty, weight_kg) > 0
        when 'full_harvest' then num_nonnulls(count_qty, weight_kg) > 0
        when 'drying_yield' then weight_kg is not null and moisture_pct is not null
    end),
    check (withdrawal_days is null or event_type = 'treatment')
);
create index ix_aqua_cohort_events on aqua_cohort_events (cohort_id, event_at);
create trigger trg_aqua_cohort_events_append_only before update or delete on aqua_cohort_events
    for each row execute function forbid_mutation();

-- =====================================================================
-- 6. read-only RLS (the backend writes; its role bypasses RLS)
-- =====================================================================
alter table aqua_profiles enable row level security;
create policy aqua_profiles_sel on aqua_profiles for select to authenticated
    using (organization_id is null or auth_has_org_role(organization_id, 'field_operator'));
alter table aqua_profile_versions enable row level security;
create policy aqua_profile_versions_sel on aqua_profile_versions for select to authenticated
    using (exists (select 1 from aqua_profiles p where p.id = aqua_profile_id
                    and (p.organization_id is null or auth_has_org_role(p.organization_id, 'field_operator'))));
grant select on aqua_profiles, aqua_profile_versions to authenticated;

do $$
declare t text;
begin
    foreach t in array array['water_units', 'aqua_cohorts', 'water_quality_readings', 'aqua_cohort_events'] loop
        execute format('alter table %I enable row level security', t);
        execute format('create policy %I on %I for select to authenticated using'
                       || ' (auth_has_farm_role(farm_id, ''field_operator'')'
                       || ' and auth_has_farm_scope(farm_id, ''aquaculture''))', t || '_sel', t);
        execute format('grant select on %I to authenticated', t);
    end loop;
end $$;

-- =====================================================================
-- 7. starter profiles: thresholds stay null until an expert confirms them
-- =====================================================================
insert into aqua_profiles (code, name, commodity_group, uses_feed) values
    ('CATFISH',      'Catfish (Clarias)',                    'finfish_fresh_brackish', true),
    ('BANDENG',      'Milkfish (Bandeng)',                   'finfish_fresh_brackish', true),
    ('KERAPU',       'Grouper (Kerapu)',                     'finfish_marine',         true),
    ('KAKAP',        'Barramundi / snapper (Kakap)',         'finfish_marine',         true),
    ('VANNAMEI',     'Whiteleg shrimp (Vannamei)',           'crustacean',             true),
    ('LOBSTER',      'Spiny lobster',                        'crustacean',             true),
    ('GREEN_MUSSEL', 'Green mussel (Perna viridis)',         'bivalve',                false),
    ('COTTONII',     'Seaweed (Kappaphycus alvarezii)',      'macroalgae',             false),
    ('GRACILARIA',   'Seaweed (Gracilaria)',                 'macroalgae',             false);

insert into aqua_profile_versions (aqua_profile_id, version_no, effective_from)
select id, 1, date '2020-01-01' from aqua_profiles;
