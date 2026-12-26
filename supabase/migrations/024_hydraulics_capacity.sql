-- Bumi Agropastura F2 part 2 - hydraulics.capacity@1: plan times, power supplies, pump power and calc config.
-- Advisory only: nothing here switches a pump. New plan columns are nullable, so this applies on a database that has
-- data (a plan without a start time is reported as unchecked, never assumed to fit).

-- =====================================================================
-- 1. plan start (farm-local time) and duration: both or neither, and only with a line
-- =====================================================================
alter table irrigation_plans
    add column start_time   time,
    add column duration_min numeric(7,1) check (duration_min > 0 and duration_min <= 1440),
    add constraint irrigation_plans_schedule_check check (
        (start_time is null) = (duration_min is null)
        and (start_time is null or irrigation_line_id is not null));
create index if not exists ix_irrigation_plans_farm_date on irrigation_plans (farm_id, plan_date);

-- =====================================================================
-- 2. power supplies with their limit, and the rated power of each pump on a supply (append-only versions).
--    The version in force on a day is the one with the latest effective_from, then the highest seq.
-- =====================================================================
create table power_supplies (
    id          uuid primary key default gen_random_uuid(),
    farm_id     uuid not null references farms(id),
    code        text not null,
    name        text not null,
    created_by  uuid,
    created_at  timestamptz not null default now(),
    unique (farm_id, code),
    unique (id, farm_id)
);

create table power_supply_versions (
    id               uuid primary key default gen_random_uuid(),
    seq              bigint generated always as identity,
    farm_id          uuid not null references farms(id),
    power_supply_id  uuid not null,
    effective_from   date not null,
    max_power_w      numeric(12,1) not null check (max_power_w > 0),
    created_by       uuid,
    created_at       timestamptz not null default now(),
    foreign key (power_supply_id, farm_id) references power_supplies(id, farm_id)
);
create index ix_power_supply_versions on power_supply_versions (power_supply_id, effective_from desc, seq desc);

create table pump_power_versions (
    id               uuid primary key default gen_random_uuid(),
    seq              bigint generated always as identity,
    farm_id          uuid not null references farms(id),
    pump_id          uuid not null,
    power_supply_id  uuid not null,
    effective_from   date not null,
    rated_power_w    numeric(12,1) not null check (rated_power_w > 0),
    created_by       uuid,
    created_at       timestamptz not null default now(),
    foreign key (pump_id, farm_id) references pumps(id, farm_id),
    foreign key (power_supply_id, farm_id) references power_supplies(id, farm_id)
);
create index ix_pump_power_versions on pump_power_versions (pump_id, effective_from desc, seq desc);

create trigger trg_power_supply_versions_immutable before update or delete on power_supply_versions
    for each row execute function forbid_mutation();
create trigger trg_pump_power_versions_immutable before update or delete on pump_power_versions
    for each row execute function forbid_mutation();

alter table power_supplies enable row level security;
alter table power_supply_versions enable row level security;
alter table pump_power_versions enable row level security;
create policy power_supplies_sel on power_supplies for select using (auth_has_farm_role(farm_id, 'field_operator'));
create policy power_supplies_ins on power_supplies for insert with check (auth_has_farm_role(farm_id, 'manager'));
create policy power_supply_versions_sel on power_supply_versions for select using (auth_has_farm_role(farm_id, 'field_operator'));
create policy power_supply_versions_ins on power_supply_versions for insert with check (auth_has_farm_role(farm_id, 'manager'));
create policy pump_power_versions_sel on pump_power_versions for select using (auth_has_farm_role(farm_id, 'field_operator'));
create policy pump_power_versions_ins on pump_power_versions for insert with check (auth_has_farm_role(farm_id, 'manager'));

-- =====================================================================
-- 3. lineage and calc config (no threshold: the limits are the rated values themselves)
-- =====================================================================
alter table run_input_refs drop constraint run_input_refs_ref_type_check;
alter table run_input_refs add constraint run_input_refs_ref_type_check check (ref_type in (
    'field_reading', 'irrigation_plan', 'irrigation_event', 'batch', 'storage_baseline',
    'prior_snapshot', 'soil_profile_version', 'crop_profile_version', 'calc_config_version',
    'spatial_feature_version',
    'zone_attribute_version', 'irrigation_line_attribute_version', 'crop_water_param_version',
    'soil_water_param_version', 'soil_test', 'power_supply_version', 'pump_power_version'));

insert into calc_config_versions (module, version, module_version, effective_from, organization_id, config, notes)
values ('hydraulics.capacity', 1, 1, '1970-01-01', null, '{}'::jsonb,
        'No thresholds: planned flow and power are compared with the rated values');
