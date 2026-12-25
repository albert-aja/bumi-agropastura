-- 038_phase1_hardening.sql: constraints and an index that the code already relies on.
-- 036 and 037 are reserved by other branches; nothing here depends on them.
-- No row is rewritten. Every constraint is added validated, so the migration fails as a whole if an old row breaks one.
-- To find such rows first:
--   select module, organization_id, effective_from, count(*) from calc_config_versions group by 1, 2, 3 having count(*) > 1;
--   select id, run_id from calc_jobs j where run_id is not null and not exists (select 1 from calculation_runs r where r.id = j.run_id);
--   select distinct subject_type from calculation_results union select distinct subject_type from calc_jobs;
--   select count(*) from telemetry_features where quality = 'missing'
--     and num_nonnulls(min_value, max_value, mean_value, sum_value, time_above_min) > 0;

-- 1. One config per module, scope (global or one organization) and start date: ConfigResolver picks by effective_from.
create unique index ux_calc_config_scope_effective on calc_config_versions
    (module, coalesce(organization_id, '00000000-0000-0000-0000-000000000000'::uuid), effective_from);

-- 2. A job points at a real run.
alter table calc_jobs
    add constraint fk_calc_jobs_run foreign key (run_id) references calculation_runs(id);

-- 3. Same subject list as calculation_runs.subject_type (002). Extend all three together.
alter table calculation_results
    add constraint ck_results_subject_type check (subject_type in (
        'zone','batch','herd','lot','cold_room','device','irrigation_line','pump','farm'));
alter table calc_jobs
    add constraint ck_calc_jobs_subject_type check (subject_type in (
        'zone','batch','herd','lot','cold_room','device','irrigation_line','pump','farm'));

-- 4. A missing feature carries no value (sample_count and completeness may still say how much arrived).
alter table telemetry_features
    add constraint ck_features_missing_has_no_values check (
        quality <> 'missing' or num_nonnulls(min_value, max_value, mean_value, sum_value, time_above_min) = 0);

-- 5. Late-data slice walk: keyset order (received_at, id) in AggregationService.
-- Builds under a lock that blocks ingest writes until it is done; run it in a quiet moment on a large table.
create index idx_telemetry_readings_received_id on telemetry_readings (received_at, id);
