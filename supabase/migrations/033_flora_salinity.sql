-- Bumi Agropastura F2 part 2 - flora.salinity@1: soil tests (EC_e) and calc config. Advisory only.
-- Only new objects, one index and a wider ref_type list, so this applies on a database that has data.

-- =====================================================================
-- 1. soil tests (append-only). ec_e_ds_m is the EC of the saturation extract from a lab, not a probe's bulk EC.
--    A correction is a new row for the same sample_date: the highest seq wins.
-- =====================================================================
create table soil_tests (
    id           uuid primary key default gen_random_uuid(),
    seq          bigint generated always as identity,
    farm_id      uuid not null references farms(id),
    zone_id      uuid not null,
    sample_date  date not null,
    ec_e_ds_m    numeric(6,3) not null check (ec_e_ds_m >= 0),
    source       text not null check (source in ('manual', 'weather_api', 'simulated', 'iot_sensor')),
    quality      text not null check (quality in ('measured', 'imported', 'estimated')),
    notes        text,
    recorded_by  uuid,
    created_at   timestamptz not null default now(),
    foreign key (zone_id, farm_id) references zones(id, farm_id)
);
create index ix_soil_tests_zone_date on soil_tests (zone_id, sample_date desc, seq desc);
create trigger trg_soil_tests_immutable before update or delete on soil_tests
    for each row execute function forbid_mutation();

alter table soil_tests enable row level security;
create policy soil_tests_sel on soil_tests for select using (auth_has_farm_role(farm_id, 'field_operator'));
create policy soil_tests_ins on soil_tests for insert with check (auth_has_farm_role(farm_id, 'supervisor'));

-- =====================================================================
-- 2. lineage
-- =====================================================================
alter table run_input_refs drop constraint run_input_refs_ref_type_check;
alter table run_input_refs add constraint run_input_refs_ref_type_check check (ref_type in (
    'field_reading', 'irrigation_plan', 'irrigation_event', 'batch', 'storage_baseline',
    'prior_snapshot', 'soil_profile_version', 'crop_profile_version', 'calc_config_version',
    'spatial_feature_version',
    'zone_attribute_version', 'irrigation_line_attribute_version', 'crop_water_param_version',
    'soil_water_param_version', 'soil_test'));

-- =====================================================================
-- 3. calc config
-- =====================================================================
insert into calc_config_versions (module, version, module_version, effective_from, organization_id, config, notes)
values ('flora.salinity', 1, 1, '1970-01-01', null, '{"soil_test_max_age_days":365}'::jsonb,
        'PLACEHOLDER: age after which a soil test no longer counts, pending agronomic review');

-- =====================================================================
-- 4. FieldModuleScheduler asks which subjects of a farm, module and day already have a job (done ones too)
-- =====================================================================
create index ix_calc_jobs_farm_module_date on calc_jobs (farm_id, module_key, period_date);
