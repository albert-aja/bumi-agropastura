-- 094_circular_compost_calc.sql
-- Slice 5A (F7 Part A): circular.compost@1 reusing existing fertilizer_batches,
-- fertilizer_bom_lines, manure_lots, and fertilizer_qa_logs.
-- Boundary rule: advisory compost nutrient & curing balance only; NEVER posts a second
-- nutrient credit to blocks/zones (avoiding double-counting in flora.npk@1).

-- =====================================================================
-- 1. Optional feedstock / C:N / moisture columns on fertilizer_bom_lines
--    (NULL stays NULL — never silently coerced to 0.)
-- =====================================================================
alter table fertilizer_bom_lines
    add column if not exists feedstock_type text check (feedstock_type is null or length(btrim(feedstock_type)) > 0),
    add column if not exists cn_ratio       numeric(6,2) check (cn_ratio is null or cn_ratio > 0),
    add column if not exists moisture_pct   numeric(5,2) check (moisture_pct is null or moisture_pct between 0 and 100);

-- =====================================================================
-- 2. Widen subject_type and run_input_refs checks (preserving 091 & 093)
-- =====================================================================
alter table calculation_runs drop constraint calculation_runs_subject_type_check;
alter table calculation_runs add constraint calculation_runs_subject_type_check check (subject_type in (
    'zone', 'batch', 'herd', 'lot', 'cold_room', 'device', 'irrigation_line', 'pump',
    'farm', 'herd_pen', 'truck_load', 'aqua_cohort', 'water_unit', 'hort_cycle',
    'fertilizer_batch'));

alter table calculation_results drop constraint ck_results_subject_type;
alter table calculation_results add constraint ck_results_subject_type check (subject_type in (
    'zone', 'batch', 'herd', 'lot', 'cold_room', 'device', 'irrigation_line', 'pump',
    'farm', 'herd_pen', 'truck_load', 'aqua_cohort', 'water_unit', 'hort_cycle',
    'fertilizer_batch'));

alter table calc_jobs drop constraint ck_calc_jobs_subject_type;
alter table calc_jobs add constraint ck_calc_jobs_subject_type check (subject_type in (
    'zone', 'batch', 'herd', 'lot', 'cold_room', 'device', 'irrigation_line', 'pump',
    'farm', 'herd_pen', 'truck_load', 'aqua_cohort', 'water_unit', 'hort_cycle',
    'fertilizer_batch'));

alter table run_input_refs drop constraint run_input_refs_ref_type_check;
alter table run_input_refs add constraint run_input_refs_ref_type_check check (ref_type in (
    'field_reading', 'irrigation_plan', 'irrigation_event', 'batch', 'storage_baseline',
    'prior_snapshot', 'soil_profile_version', 'crop_profile_version', 'calc_config_version',
    'spatial_feature_version', 'zone_attribute_version', 'irrigation_line_attribute_version',
    'crop_water_param_version', 'soil_water_param_version', 'soil_test',
    'power_supply_version', 'pump_power_version', 'truck_load', 'mill_ticket', 'bunch_weight',
    'water_quality_reading', 'aqua_cohort', 'aqua_profile_version',
    'crop_agronomy_param_version', 'telemetry_feature', 'water_balance_snapshot', 'prior_result',
    'hort_cycle', 'hort_nutrient_reading', 'growing_medium_profile_version',
    'product_profile_version', 'cold_chain_lot', 'cold_lot_movement',
    'cold_room_spec_version', 'cold_room_rate_version', 'cold_room_energy_log',
    'fertilizer_batch', 'manure_lot', 'fertilizer_qa_log'));

-- =====================================================================
-- 3. Seed PLACEHOLDER calc_config_versions for circular.compost@1
-- =====================================================================
insert into calc_config_versions (module, version, module_version, effective_from, organization_id, config, notes)
values (
    'circular.compost',
    1,
    1,
    '1970-01-01',
    null,
    '{
      "volatilization_n_loss_fraction": 0.25,
      "thermophilic_min_temp_c": 55.0,
      "thermophilic_min_days": 3,
      "cn_target_min": 15.0,
      "cn_target_max": 35.0,
      "moisture_min_pct": 40.0,
      "moisture_max_pct": 65.0,
      "n_field_volatilization_loss": 0.15,
      "feedstock_defaults": {
        "cattle_manure":  {"n_pct": 0.55, "p_pct": 0.15, "k_pct": 0.45, "cn_ratio": 20.0},
        "goat_manure":    {"n_pct": 0.85, "p_pct": 0.25, "k_pct": 0.65, "cn_ratio": 18.0},
        "poultry_manure": {"n_pct": 1.60, "p_pct": 0.80, "k_pct": 0.90, "cn_ratio": 10.0},
        "crop_residue":   {"n_pct": 0.60, "p_pct": 0.10, "k_pct": 0.80, "cn_ratio": 60.0},
        "green_waste":    {"n_pct": 1.00, "p_pct": 0.15, "k_pct": 0.50, "cn_ratio": 30.0}
      }
    }'::jsonb,
    'PLACEHOLDER pending agronomic and composting review'
)
on conflict do nothing;

-- Refresh bumi_api policies/grants.
call public.apply_api_policies();
