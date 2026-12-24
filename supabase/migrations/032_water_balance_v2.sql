-- Bumi Agropastura F2 part 1 - water_balance@2 (dual crop coefficient, De carry, Hargreaves fallback).
-- In force from 2027-01-01 through calc_config_versions.effective_from; earlier dates keep running version 1.
-- Everything added to existing tables is nullable or defaulted, so this applies on a database that has data.
-- ALL agronomic numbers below are PLACEHOLDERS pending agronomic review. A reviewed value is a NEW version row with
-- a later effective_from, never an edit. Advisory only: nothing here controls an actuator.

-- =====================================================================
-- 1. field_readings: optional v2 weather inputs (NULL quality = never reported; 'missing' = reported as missing)
--    et0_forecast_mm is the forecast ET0 of the day AFTER reading_date.
-- =====================================================================
alter table field_readings
    add column temp_min_c           numeric(5,2),
    add column temp_min_source      text check (temp_min_source in ('manual', 'weather_api', 'simulated', 'iot_sensor')),
    add column temp_min_quality     text check (temp_min_quality in ('measured', 'imported', 'estimated', 'carried_forward', 'missing')),
    add column rh_mean_pct          numeric(5,2) check (rh_mean_pct between 0 and 100),
    add column rh_mean_source       text check (rh_mean_source in ('manual', 'weather_api', 'simulated', 'iot_sensor')),
    add column rh_mean_quality      text check (rh_mean_quality in ('measured', 'imported', 'estimated', 'carried_forward', 'missing')),
    add column et0_forecast_mm      numeric(8,2) check (et0_forecast_mm >= 0),
    add column et0_forecast_source  text check (et0_forecast_source in ('manual', 'weather_api', 'simulated', 'iot_sensor')),
    add column et0_forecast_quality text check (et0_forecast_quality in ('measured', 'imported', 'estimated', 'carried_forward', 'missing')),
    add constraint ck_readings_temp_min check ((temp_min_c is null) = (coalesce(temp_min_quality, 'missing') = 'missing')),
    add constraint ck_readings_rh_mean check ((rh_mean_pct is null) = (coalesce(rh_mean_quality, 'missing') = 'missing')),
    add constraint ck_readings_et0_forecast check ((et0_forecast_mm is null) = (coalesce(et0_forecast_quality, 'missing') = 'missing')),
    add constraint ck_readings_temp_order check (temp_min_c is null or temp_max_c is null or temp_min_c <= temp_max_c);

-- =====================================================================
-- 2. irrigation line attributes (effective-dated, append-only)
-- =====================================================================
create table irrigation_line_attribute_versions (
    id                  uuid primary key default gen_random_uuid(),
    farm_id             uuid not null references farms(id),
    irrigation_line_id  uuid not null,
    effective_from      date not null,
    method              text not null check (method in ('drip', 'micro_sprinkler', 'sprinkler', 'furrow', 'flood')),
    wetted_fraction     numeric(4,3) check (wetted_fraction > 0 and wetted_fraction <= 1),  -- f_w; null = unknown
    water_ec_ds_m       numeric(6,3) check (water_ec_ds_m >= 0),                            -- EC_w; null = not tested
    notes               text,
    created_by          uuid,
    created_at          timestamptz not null default now(),
    unique (irrigation_line_id, effective_from),
    foreign key (irrigation_line_id, farm_id) references irrigation_lines(id, farm_id)
);
create trigger trg_line_attr_immutable before update or delete on irrigation_line_attribute_versions
    for each row execute function forbid_mutation();

-- =====================================================================
-- 3. water parameters per crop / soil PROFILE (effective-dated, append-only)
--    Batches and zones stay pinned to their crop/soil version; these add only what v2 needs and v1 never had.
--    crop params: {"kc_max":n,"interception_capacity_mm":n,"alpha_heat":n,"alpha_exp":n,"ec_e_threshold_ds_m":n,
--                  "stages":{"<stage>":{"kcb":n,"target_fraction":n,"ks_critical":n}}}; every key is optional.
-- =====================================================================
create table crop_water_param_versions (
    id               uuid primary key default gen_random_uuid(),
    crop_profile_id  uuid not null references crop_profiles(id),
    effective_from   date not null,
    params           jsonb not null check (jsonb_typeof(params) = 'object'),
    notes            text,
    created_at       timestamptz not null default now(),
    unique (crop_profile_id, effective_from)
);
create table soil_water_param_versions (
    id               uuid primary key default gen_random_uuid(),
    soil_profile_id  uuid not null references soil_profiles(id),
    effective_from   date not null,
    rew_mm           numeric(6,2) not null check (rew_mm >= 0),
    tew_mm           numeric(6,2) not null,
    notes            text,
    created_at       timestamptz not null default now(),
    unique (soil_profile_id, effective_from),
    check (tew_mm > rew_mm)
);
create trigger trg_crop_water_params_immutable before update or delete on crop_water_param_versions
    for each row execute function forbid_mutation();
create trigger trg_soil_water_params_immutable before update or delete on soil_water_param_versions
    for each row execute function forbid_mutation();

insert into crop_water_param_versions (crop_profile_id, effective_from, params, notes)
select p.id, '1970-01-01', v.params::jsonb, 'PLACEHOLDER pending agronomic review'
  from crop_profiles p
  join (values
    ('OIL_PALM',
     '{"kc_max":1.15,"interception_capacity_mm":2.0,"stages":{"mature":{"kcb":0.85,"target_fraction":0.80}}}'),
    ('CORN',
     '{"kc_max":1.20,"interception_capacity_mm":1.5,"ec_e_threshold_ds_m":1.7,"stages":{"seedling":{"kcb":0.15,"target_fraction":0.80},"growing":{"kcb":1.05,"target_fraction":0.90},"harvest_ready":{"kcb":0.50,"target_fraction":0.50}}}'),
    ('NAPIER_GRASS',
     '{"kc_max":1.15,"interception_capacity_mm":1.5,"stages":{"seedling":{"kcb":0.30,"target_fraction":0.80},"growing":{"kcb":0.95,"target_fraction":0.85},"harvest_ready":{"kcb":0.85,"target_fraction":0.70}}}')
  ) as v(code, params) on v.code = p.code;

insert into soil_water_param_versions (soil_profile_id, effective_from, rew_mm, tew_mm, notes)
select p.id, '1970-01-01', v.rew, v.tew, 'PLACEHOLDER (mid-range of FAO-56 table 19) pending agronomic review'
  from soil_profiles p
  join (values ('clay', 10, 25), ('loam', 9, 20), ('sandy', 5, 10)) as v(code, rew, tew) on v.code = p.code;

-- =====================================================================
-- 4. snapshots: which formula wrote the row, and the carried surface state (null = unknown, never 0):
--    depletion De, and f_w of the last wetting, over which the next dry days evaporate
-- =====================================================================
alter table water_balance_snapshots
    add column module_version              int not null default 1,
    add column surface_depletion_close_mm  numeric(10,3) check (surface_depletion_close_mm >= 0),
    add column surface_wetted_fraction     numeric(4,3) check (surface_wetted_fraction > 0 and surface_wetted_fraction <= 1);

-- =====================================================================
-- 5. run_input_refs: lineage of the new versioned inputs
-- =====================================================================
alter table run_input_refs drop constraint run_input_refs_ref_type_check;
alter table run_input_refs add constraint run_input_refs_ref_type_check check (ref_type in (
    'field_reading', 'irrigation_plan', 'irrigation_event', 'batch', 'storage_baseline',
    'prior_snapshot', 'soil_profile_version', 'crop_profile_version', 'calc_config_version',
    'spatial_feature_version',
    'zone_attribute_version', 'irrigation_line_attribute_version', 'crop_water_param_version',
    'soil_water_param_version'));

-- =====================================================================
-- 6. calc config: water_balance@2 from 2027-01-01. alpha_*, ks_critical and target_fraction are defaults; a crop
--    water parameter of the same name wins.
-- =====================================================================
insert into calc_config_versions (module, version, module_version, effective_from, organization_id, config, notes)
values ('water_balance', 2, 2, '2027-01-01', null,
        '{"irrigation_application_efficiency":1.0,
          "plan_deviation_fraction":0.2,
          "max_opening_gap_days":1,
          "alpha_heat":0.02,
          "alpha_exp":1.0,
          "ks_critical":0.5,
          "target_fraction":0.8,
          "q_low":0.8,
          "q_high":1.2,
          "drop_tolerance_mm":10,
          "sensor_eod_window_h":3}'::jsonb,
        'water_balance@2 cutover; PLACEHOLDER thresholds pending agronomic review');

-- =====================================================================
-- 7. RLS
-- =====================================================================
alter table irrigation_line_attribute_versions enable row level security;
alter table crop_water_param_versions          enable row level security;
alter table soil_water_param_versions          enable row level security;
create policy lattr_sel on irrigation_line_attribute_versions for select using (auth_has_farm_role(farm_id, 'field_operator'));
create policy lattr_ins on irrigation_line_attribute_versions for insert with check (auth_has_farm_role(farm_id, 'manager'));
create policy cwp_read  on crop_water_param_versions for select to authenticated using (true);
create policy swp_read  on soil_water_param_versions for select to authenticated using (true);
