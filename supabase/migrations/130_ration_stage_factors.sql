-- 130_ration_stage_factors.sql
-- fauna.ration@3: the @2 settings plus two optional feed factors for late-pregnant and lactating dams.
-- Both ship switched off (null): a manager may already have raised the ration for these animals.
insert into calc_config_versions (module, version, module_version, effective_from, organization_id, config, notes)
values
('fauna.ration', 3, 3, '1970-01-03', null, '{
  "dmi_deficit_warn_pct": 10,
  "cp_deficit_warn_pct": 10,
  "energy_deficit_warn_pct": 10,
  "late_pregnancy_factor": null,
  "lactation_factor": null
}'::jsonb, 'PLACEHOLDER pending veterinary/nutritionist review');

call public.apply_api_policies();
