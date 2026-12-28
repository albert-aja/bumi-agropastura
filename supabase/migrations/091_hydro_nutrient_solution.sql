-- 091_hydro_nutrient_solution.sql
-- Slice 3B (F4 Part B): flora.hydro_solution@1 extending existing 063 hort_cycles / hort_nutrient_readings.
-- Advisory only: zero dosing-pump, valve, or chiller control.

-- =====================================================================
-- 1. Optional reservoir & source-water parameters on hort_cycles
--    (NULL stays NULL — never assumed 0.)
-- =====================================================================
alter table hort_cycles
    add column if not exists reservoir_capacity_l  numeric(10,2) check (reservoir_capacity_l is null or reservoir_capacity_l > 0),
    add column if not exists source_water_ec_ms_cm numeric(6,3)  check (source_water_ec_ms_cm is null or source_water_ec_ms_cm >= 0),
    add column if not exists flush_interval_days   int           check (flush_interval_days is null or flush_interval_days between 1 and 90);

-- =====================================================================
-- 2. Widen subject_type and run_input_refs checks (preserving 089/090 values)
-- =====================================================================
alter table calculation_runs drop constraint calculation_runs_subject_type_check;
alter table calculation_runs add constraint calculation_runs_subject_type_check check (subject_type in (
    'zone', 'batch', 'herd', 'lot', 'cold_room', 'device', 'irrigation_line', 'pump',
    'farm', 'herd_pen', 'truck_load', 'aqua_cohort', 'water_unit', 'hort_cycle'));

alter table calculation_results drop constraint ck_results_subject_type;
alter table calculation_results add constraint ck_results_subject_type check (subject_type in (
    'zone', 'batch', 'herd', 'lot', 'cold_room', 'device', 'irrigation_line', 'pump',
    'farm', 'herd_pen', 'truck_load', 'aqua_cohort', 'water_unit', 'hort_cycle'));

alter table calc_jobs drop constraint ck_calc_jobs_subject_type;
alter table calc_jobs add constraint ck_calc_jobs_subject_type check (subject_type in (
    'zone', 'batch', 'herd', 'lot', 'cold_room', 'device', 'irrigation_line', 'pump',
    'farm', 'herd_pen', 'truck_load', 'aqua_cohort', 'water_unit', 'hort_cycle'));

alter table run_input_refs drop constraint run_input_refs_ref_type_check;
alter table run_input_refs add constraint run_input_refs_ref_type_check check (ref_type in (
    'field_reading', 'irrigation_plan', 'irrigation_event', 'batch', 'storage_baseline',
    'prior_snapshot', 'soil_profile_version', 'crop_profile_version', 'calc_config_version',
    'spatial_feature_version', 'zone_attribute_version', 'irrigation_line_attribute_version',
    'crop_water_param_version', 'soil_water_param_version', 'soil_test',
    'power_supply_version', 'pump_power_version', 'truck_load', 'mill_ticket', 'bunch_weight',
    'water_quality_reading', 'aqua_cohort', 'aqua_profile_version',
    'crop_agronomy_param_version', 'telemetry_feature', 'water_balance_snapshot', 'prior_result',
    'hort_cycle', 'hort_nutrient_reading', 'growing_medium_profile_version'));

-- =====================================================================
-- 3. Seed PLACEHOLDER calc_config_versions for flora.hydro_solution@1
-- =====================================================================
insert into calc_config_versions (module, version, module_version, effective_from, organization_id, config, notes)
values (
    'flora.hydro_solution',
    1,
    1,
    '1970-01-01',
    null,
    '{
      "ab_ml_per_l_per_ms_cm": 5.0,
      "temp_comp_alpha_per_c": 0.02,
      "do_min_mg_l": 5.0,
      "temp_max_c": 26.0,
      "max_ec_drift_before_flush_pct": 25.0,
      "ec_already_compensated": true
    }'::jsonb,
    'PLACEHOLDER pending hydroponic agronomic review'
)
on conflict do nothing;

-- Refresh bumi_api policies/grants.
call public.apply_api_policies();
