-- 090_flora_agronomy_modules.sql
-- Slice 3A (F4 Part A): crop_agronomy_param_versions and config seeds for
-- flora.gdd@1, flora.vpd@1, flora.disease@1, and flora.yield@1 (strict water_balance@2 FAO-33).
-- Advisory only: flora.disease@1 reports microclimate risk index only (never diagnoses plant disease).

-- =====================================================================
-- 1. crop_agronomy_param_versions (effective-dated, append-only)
-- =====================================================================
create table crop_agronomy_param_versions (
    id              uuid primary key default gen_random_uuid(),
    crop_profile_id uuid not null references crop_profiles(id),
    effective_from  date not null,
    params          jsonb not null check (jsonb_typeof(params) = 'object'),
    notes           text,
    is_placeholder  boolean not null
        generated always as (coalesce(notes, '') ~* '(placeholder|pending)') stored,
    created_at      timestamptz not null default now(),
    unique (crop_profile_id, effective_from)
);

create trigger trg_crop_agronomy_params_immutable
    before update or delete on crop_agronomy_param_versions
    for each row execute function forbid_mutation();

alter table crop_agronomy_param_versions enable row level security;
create policy crop_agronomy_params_sel on crop_agronomy_param_versions
    for select to authenticated using (true);
revoke insert, update, delete on crop_agronomy_param_versions from authenticated;
grant select on crop_agronomy_param_versions to authenticated;

-- Placeholder seeds pending agronomic review. OIL_PALM deliberately omits 'gdd' so flora.gdd@1 skips it.
insert into crop_agronomy_param_versions (crop_profile_id, effective_from, params, notes)
select p.id, '1970-01-01', v.params::jsonb, 'PLACEHOLDER pending agronomic review'
  from crop_profiles p
  join (values
    ('CORN', '{
      "gdd": {
        "t_base_c": 10.0,
        "t_upper_c": 30.0,
        "stages": {"seedling": 150, "growing": 750, "harvest_ready": 1200},
        "harvest_window_gdd": 1150
      },
      "vpd": {
        "opt_min_kpa": 0.4,
        "opt_max_kpa": 1.6,
        "high_stress_kpa": 2.0,
        "fungal_low_kpa": 0.35,
        "fungal_rh_min_pct": 88
      },
      "diseases": [
        {
          "code": "BLIGHT",
          "t_min_c": 12.0,
          "t_opt_c": 22.0,
          "t_max_c": 30.0,
          "wet_threshold_pct": 50.0,
          "wet_min_per_hour": 30.0,
          "window_hours": 48,
          "spray_advisory_index": 12.0,
          "high_risk_index": 20.0
        }
      ],
      "yield": {
        "ym_kg_ha": 9000,
        "ky_stages": {"seedling": 0.4, "growing": 1.25, "harvest_ready": 0.5},
        "ky_season": 1.25,
        "heat_day_penalty_pct": 0.5,
        "heat_window_days": 14,
        "max_heat_penalty_pct": 25.0,
        "drop_warn_ratio": 0.85
      }
    }'),
    ('NAPIER_GRASS', '{
      "gdd": {
        "t_base_c": 10.0,
        "t_upper_c": 35.0,
        "stages": {"seedling": 120, "growing": 550, "harvest_ready": 900},
        "harvest_window_gdd": 850
      },
      "vpd": {
        "opt_min_kpa": 0.4,
        "opt_max_kpa": 1.8,
        "high_stress_kpa": 2.2,
        "fungal_low_kpa": 0.30,
        "fungal_rh_min_pct": 90
      },
      "diseases": [],
      "yield": {
        "ym_kg_ha": 45000,
        "ky_stages": {"seedling": 0.5, "growing": 1.0, "harvest_ready": 0.6},
        "ky_season": 1.0,
        "heat_day_penalty_pct": 0.3,
        "heat_window_days": 14,
        "max_heat_penalty_pct": 20.0,
        "drop_warn_ratio": 0.85
      }
    }'),
    ('OIL_PALM', '{
      "vpd": {
        "opt_min_kpa": 0.5,
        "opt_max_kpa": 1.5,
        "high_stress_kpa": 2.0,
        "fungal_low_kpa": 0.30,
        "fungal_rh_min_pct": 90
      },
      "diseases": [],
      "yield": {
        "ym_kg_ha": 22000,
        "ky_stages": {"mature": 0.9},
        "ky_season": 0.9,
        "heat_day_penalty_pct": 0.25,
        "heat_window_days": 14,
        "max_heat_penalty_pct": 15.0,
        "drop_warn_ratio": 0.85
      }
    }')
  ) as v(code, params) on v.code = p.code
on conflict do nothing;

-- =====================================================================
-- 2. Widen run_input_refs_ref_type_check (preserving 089 values)
-- =====================================================================
alter table run_input_refs drop constraint run_input_refs_ref_type_check;
alter table run_input_refs add constraint run_input_refs_ref_type_check check (ref_type in (
    'field_reading', 'irrigation_plan', 'irrigation_event', 'batch', 'storage_baseline',
    'prior_snapshot', 'soil_profile_version', 'crop_profile_version', 'calc_config_version',
    'spatial_feature_version', 'zone_attribute_version', 'irrigation_line_attribute_version',
    'crop_water_param_version', 'soil_water_param_version', 'soil_test',
    'power_supply_version', 'pump_power_version', 'truck_load', 'mill_ticket', 'bunch_weight',
    'water_quality_reading', 'aqua_cohort', 'aqua_profile_version',
    'crop_agronomy_param_version', 'telemetry_feature', 'water_balance_snapshot', 'prior_result'));

-- =====================================================================
-- 3. Seed PLACEHOLDER calc_config_versions for flora.*@1 modules
-- =====================================================================
insert into calc_config_versions (module, version, module_version, effective_from, organization_id, config, notes)
values
    ('flora.gdd',     1, 1, '1970-01-01', null, '{"method": "capped_avg"}'::jsonb,
     'PLACEHOLDER pending agronomic review'),
    ('flora.vpd',     1, 1, '1970-01-01', null, '{"formula": "fao56_eq17_eq19"}'::jsonb,
     'PLACEHOLDER pending agronomic review'),
    ('flora.disease', 1, 1, '1970-01-01', null, '{"min_hourly_completeness": 0.80}'::jsonb,
     'PLACEHOLDER pending agronomic review'),
    ('flora.yield',   1, 1, '1970-01-01', null, '{"model": "fao33_transpiration_v2_only"}'::jsonb,
     'PLACEHOLDER pending agronomic review')
on conflict do nothing;

-- Refresh bumi_api policies/grants.
call public.apply_api_policies();
