-- Aquaculture biomass estimate and daily feed advice (aqua.growth@1).
-- Widens subject_type check constraints on calculation_runs, calculation_results and calc_jobs
-- to include 'aqua_cohort' (preserving all existing values from 041_harvest_reconciliation.sql).
-- Seeds PLACEHOLDER weight-band feeding and daily growth tables for CATFISH, BANDENG and VANNAMEI.
-- KERAPU, KAKAP and LOBSTER are deliberately omitted so no_config is exercised cleanly.

alter table calculation_runs drop constraint calculation_runs_subject_type_check;
alter table calculation_runs add constraint calculation_runs_subject_type_check check (subject_type in (
    'zone', 'batch', 'herd', 'lot', 'cold_room', 'device', 'irrigation_line', 'pump',
    'farm', 'herd_pen', 'truck_load', 'aqua_cohort'));

alter table calculation_results drop constraint ck_results_subject_type;
alter table calculation_results add constraint ck_results_subject_type check (subject_type in (
    'zone', 'batch', 'herd', 'lot', 'cold_room', 'device', 'irrigation_line', 'pump',
    'farm', 'herd_pen', 'truck_load', 'aqua_cohort'));

alter table calc_jobs drop constraint ck_calc_jobs_subject_type;
alter table calc_jobs add constraint ck_calc_jobs_subject_type check (subject_type in (
    'zone', 'batch', 'herd', 'lot', 'cold_room', 'device', 'irrigation_line', 'pump',
    'farm', 'herd_pen', 'truck_load', 'aqua_cohort'));

-- PLACEHOLDER DEFAULT WEIGHT-BAND TABLES PENDING AQUACULTURE TECHNICIAN REVIEW
insert into calc_config_versions (module, version, module_version, effective_from, organization_id, config, notes)
values (
    'aqua.growth',
    1,
    1,
    '1970-01-01',
    null,
    '{
      "max_sample_age_days": 30,
      "profiles": {
        "CATFISH": [
          {"min_g": 1,   "max_g": 5,    "feed_pct_bw_day": 8.0, "daily_growth_pct": 5.0},
          {"min_g": 5,   "max_g": 20,   "feed_pct_bw_day": 6.0, "daily_growth_pct": 3.5},
          {"min_g": 20,  "max_g": 50,   "feed_pct_bw_day": 4.0, "daily_growth_pct": 2.5},
          {"min_g": 50,  "max_g": 100,  "feed_pct_bw_day": 3.0, "daily_growth_pct": 1.8},
          {"min_g": 100, "max_g": null, "feed_pct_bw_day": 2.5, "daily_growth_pct": 1.2}
        ],
        "BANDENG": [
          {"min_g": 1,   "max_g": 10,   "feed_pct_bw_day": 7.0, "daily_growth_pct": 4.0},
          {"min_g": 10,  "max_g": 50,   "feed_pct_bw_day": 5.0, "daily_growth_pct": 2.8},
          {"min_g": 50,  "max_g": 150,  "feed_pct_bw_day": 3.5, "daily_growth_pct": 1.8},
          {"min_g": 150, "max_g": null, "feed_pct_bw_day": 2.5, "daily_growth_pct": 1.0}
        ],
        "VANNAMEI": [
          {"min_g": 1,  "max_g": 3,    "feed_pct_bw_day": 7.0, "daily_growth_pct": 5.0},
          {"min_g": 3,  "max_g": 7,    "feed_pct_bw_day": 5.0, "daily_growth_pct": 3.5},
          {"min_g": 7,  "max_g": 12,   "feed_pct_bw_day": 4.0, "daily_growth_pct": 2.5},
          {"min_g": 12, "max_g": 20,   "feed_pct_bw_day": 3.0, "daily_growth_pct": 1.8},
          {"min_g": 20, "max_g": null, "feed_pct_bw_day": 2.2, "daily_growth_pct": 1.2}
        ]
      }
    }'::jsonb,
    'PLACEHOLDER pending aquaculture technician review'
);
