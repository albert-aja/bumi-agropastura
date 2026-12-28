-- 095_costing_batch_calc.sql
-- Slice 5B (F7 Part B): costing.batch@1 pure calculation module config and input references.
-- Reuses existing finance (064), inventory, crews, equipment, internal transfers (060), and cold.unit_cost@1 (093).
-- Zero banking/payment disbursement; strictly MANAGER+ visibility.

-- =====================================================================
-- 1. Widen run_input_refs_ref_type_check (preserving all 094 values)
-- =====================================================================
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
    'fertilizer_batch', 'manure_lot', 'fertilizer_qa_log',
    'farm_expense', 'farm_income', 'internal_transfer', 'inv_ledger', 'finance_allocation_policy'));

-- =====================================================================
-- 2. Seed PLACEHOLDER calc_config_versions for costing.batch@1
-- =====================================================================
insert into calc_config_versions (module, version, module_version, effective_from, organization_id, config, notes)
values (
    'costing.batch',
    1,
    1,
    '1970-01-01',
    null,
    '{
      "currency": "IDR",
      "default_target_margin_pct": 0.0
    }'::jsonb,
    'PLACEHOLDER pending finance and pricing review'
)
on conflict do nothing;

-- Refresh bumi_api policies/grants.
call public.apply_api_policies();
