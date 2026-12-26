-- Bumi Agropastura F3 - telemetry analytics: telemetry.health@1, telemetry.dewpoint@1, telemetry.residual@1.
-- Results go to the generic calculation_results table (002). Thresholds are versioned calc configs; the values below
-- are placeholder defaults pending agronomic / hardware review. Advisory only.

-- =====================================================================
-- 1. calc configs (global templates: organization_id null)
-- =====================================================================
insert into calc_config_versions (module, version, module_version, effective_from, organization_id, config, notes)
values
    ('telemetry.health', 1, 1, '1970-01-01', null,
     '{"battery_window_days":7,"battery_min_points":24,"battery_service_days":14}'::jsonb,
     'placeholder defaults pending review. stale_after_min and battery v_min come from the device type version'),
    ('telemetry.dewpoint', 1, 1, '1970-01-01', null,
     '{"magnus_b":17.62,"magnus_c":243.12,"condensation_margin_c":1.0,"min_valid_hours":1}'::jsonb,
     'placeholder defaults pending review. min air temperature is the surface-temperature proxy (no surface sensor)'),
    ('telemetry.residual', 1, 1, '1970-01-01', null,
     '{"window_days":7,"min_days":5,"bias_mm":15,"persistence_k":3}'::jsonb,
     'placeholder defaults pending review');

-- =====================================================================
-- 2. calc_jobs: the 15-minute telemetry scheduler enqueues with reason 'scheduled'
-- =====================================================================
alter table calc_jobs drop constraint calc_jobs_reason_check;
alter table calc_jobs add constraint calc_jobs_reason_check
    check (reason in ('nightly','late_data','cascade','dependency','manual','scheduled'));
