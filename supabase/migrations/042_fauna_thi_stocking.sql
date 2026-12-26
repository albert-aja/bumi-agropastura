-- =====================================================================
-- 042_fauna_thi_stocking.sql
-- Pen heat stress (fauna.thi@1) and stocking density (fauna.stocking@1). 041 belongs to feat/iot-gps.
-- =====================================================================

-- Pens are calculation subjects now. 'herd' stays for animal groups. The three subject lists move together (038).
alter table calculation_runs drop constraint calculation_runs_subject_type_check;
alter table calculation_runs add constraint calculation_runs_subject_type_check check (subject_type in (
    'zone','batch','herd','lot','cold_room','device','irrigation_line','pump','farm','herd_pen'));

alter table calculation_results drop constraint ck_results_subject_type;
alter table calculation_results add constraint ck_results_subject_type check (subject_type in (
    'zone','batch','herd','lot','cold_room','device','irrigation_line','pump','farm','herd_pen'));
alter table calc_jobs drop constraint ck_calc_jobs_subject_type;
alter table calc_jobs add constraint ck_calc_jobs_subject_type check (subject_type in (
    'zone','batch','herd','lot','cold_room','device','irrigation_line','pump','farm','herd_pen'));

-- Unknown area stays null: the stocking run of such a pen is incomplete, never a division by a guess.
alter table livestock_pens add column if not exists area_m2 numeric check (area_m2 > 0);

-- =====================================================================
-- PLACEHOLDER DEFAULTS PENDING VETERINARY / HUSBANDRY REVIEW
-- Every THI and density threshold below is a placeholder, not advice. Organisations override them with their own
-- config versions. 'fish' and 'other' are deliberately absent: pens holding them are reported incomplete.
-- =====================================================================
insert into calc_config_versions (module, version, module_version, effective_from, organization_id, config, notes)
values
('fauna.thi', 1, 1, '1970-01-01', null, '{
  "min_valid_hours_raise": 1,
  "min_valid_hours_resolve": 12,
  "species": {
    "cattle":  {"mild_thi": 72, "critical_thi": 80},
    "buffalo": {"mild_thi": 74, "critical_thi": 82},
    "goat":    {"mild_thi": 75, "critical_thi": 83},
    "sheep":   {"mild_thi": 74, "critical_thi": 82},
    "pig":     {"mild_thi": 74, "critical_thi": 82},
    "poultry": {"mild_thi": 72, "critical_thi": 78}
  }
}'::jsonb, 'PLACEHOLDER THI thresholds pending veterinary/husbandry review'),
('fauna.stocking', 1, 1, '1970-01-01', null, '{
  "warn_utilization": 0.90,
  "split_utilization": 1.05,
  "species": {
    "cattle":  {"unit": "head_per_m2", "max_density": 0.25},
    "buffalo": {"unit": "head_per_m2", "max_density": 0.20},
    "goat":    {"unit": "head_per_m2", "max_density": 0.67},
    "sheep":   {"unit": "head_per_m2", "max_density": 0.67},
    "pig":     {"unit": "head_per_m2", "max_density": 1.0},
    "poultry": {"unit": "kg_per_m2",   "max_density": 30.0}
  }
}'::jsonb, 'PLACEHOLDER stocking densities pending veterinary/husbandry review');
