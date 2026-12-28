-- 089_aqua_water_quality_calc.sql
-- Slice 2 (F5): aqua.water_quality@1 (Emerson unionized ammonia on N-basis: mg/L TAN -> mg/L NH3-N).
-- Advisory only: zero pump, aerator, or feeder control.

-- =====================================================================
-- 1. water_quality_readings: add Total Ammonia Nitrogen (mg/L TAN, N-basis)
-- =====================================================================
alter table water_quality_readings
    add column tan_mg_l numeric check (tan_mg_l between 0 and 1000);

alter table water_quality_readings drop constraint ck_wqr_missing;
alter table water_quality_readings add constraint ck_wqr_missing check (
    (quality = 'missing') = (num_nonnulls(temp_c, do_mg_l, ph, salinity_psu, nh3_mg_l, tan_mg_l) = 0));

comment on column water_quality_readings.tan_mg_l is 'Total Ammonia Nitrogen in mg/L TAN (N-basis)';
comment on column water_quality_readings.nh3_mg_l is 'Unionized ammonia in mg/L NH3-N (N-basis)';
comment on column aqua_profile_versions.nh3_max_mg_l is 'Maximum unionized ammonia limit in mg/L NH3-N (N-basis)';

-- =====================================================================
-- 2. aqua_profile_versions: ensure notes & is_placeholder generated column
-- =====================================================================
alter table aqua_profile_versions
    add column if not exists notes text;

alter table aqua_profile_versions
    add column if not exists is_placeholder boolean not null
        generated always as (coalesce(notes, '') ~* '(placeholder|pending)') stored;

-- =====================================================================
-- 3. Widen subject_type and run_input_refs checks (preserving 041/080 values)
-- =====================================================================
alter table calculation_runs drop constraint calculation_runs_subject_type_check;
alter table calculation_runs add constraint calculation_runs_subject_type_check check (subject_type in (
    'zone', 'batch', 'herd', 'lot', 'cold_room', 'device', 'irrigation_line', 'pump',
    'farm', 'herd_pen', 'truck_load', 'aqua_cohort', 'water_unit'));

alter table calculation_results drop constraint ck_results_subject_type;
alter table calculation_results add constraint ck_results_subject_type check (subject_type in (
    'zone', 'batch', 'herd', 'lot', 'cold_room', 'device', 'irrigation_line', 'pump',
    'farm', 'herd_pen', 'truck_load', 'aqua_cohort', 'water_unit'));

alter table calc_jobs drop constraint ck_calc_jobs_subject_type;
alter table calc_jobs add constraint ck_calc_jobs_subject_type check (subject_type in (
    'zone', 'batch', 'herd', 'lot', 'cold_room', 'device', 'irrigation_line', 'pump',
    'farm', 'herd_pen', 'truck_load', 'aqua_cohort', 'water_unit'));

alter table run_input_refs drop constraint run_input_refs_ref_type_check;
alter table run_input_refs add constraint run_input_refs_ref_type_check check (ref_type in (
    'field_reading', 'irrigation_plan', 'irrigation_event', 'batch', 'storage_baseline',
    'prior_snapshot', 'soil_profile_version', 'crop_profile_version', 'calc_config_version',
    'spatial_feature_version', 'zone_attribute_version', 'irrigation_line_attribute_version',
    'crop_water_param_version', 'soil_water_param_version', 'soil_test',
    'power_supply_version', 'pump_power_version', 'truck_load', 'mill_ticket', 'bunch_weight',
    'water_quality_reading', 'aqua_cohort', 'aqua_profile_version'));

-- =====================================================================
-- 4. Seed PLACEHOLDER calc_config_versions for aqua.water_quality@1
-- =====================================================================
insert into calc_config_versions (module, version, module_version, effective_from, organization_id, config, notes)
values (
    'aqua.water_quality',
    1,
    1,
    '1970-01-01',
    null,
    '{"freshness_window_hours": 24, "overcrowding_warn_ratio": 0.90, "nh3_basis": "NH3-N"}'::jsonb,
    'PLACEHOLDER pending aquaculture veterinary review'
)
on conflict do nothing;

-- Refresh bumi_api policies/grants.
call public.apply_api_policies();
