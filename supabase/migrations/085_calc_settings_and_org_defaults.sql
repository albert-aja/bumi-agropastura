-- Wave 2, PR 6: Calculation Settings (calc_config_versions), Org Defaults & RLS Hygiene
-- Append-only: never UPDATE or DELETE existing calc_config_versions rows.

-- ---------------------------------------------------------------------
-- 1. Tighten calc_config_versions RLS (no cross-org reads)
-- ---------------------------------------------------------------------
drop policy if exists cfg_read on calc_config_versions;
create policy cfg_read on calc_config_versions
    for select to authenticated
    using (
        organization_id is null
        or auth_has_org_role(organization_id, 'field_operator')
    );

revoke insert, update, delete on calc_config_versions from authenticated;

-- ---------------------------------------------------------------------
-- 2. Seed global placeholder defaults for migrated constants
-- ---------------------------------------------------------------------
insert into calc_config_versions (module, version, module_version, effective_from, config, notes, organization_id)
values
    ('iot.sensor_limits', 1, 1, '1970-01-01',
     '{
       "limits": {
         "tank/level_pct":        { "low": true,  "warning": 30,   "critical": 15 },
         "tank/fuel_level_pct":   { "low": true,  "warning": 30,   "critical": 15 },
         "cold_room/temp_c":      { "low": false, "warning": 6,    "critical": 8 },
         "cold_room/door_open":   { "low": false, "warning": 0.5,  "critical": null },
         "herd_pen/temp_c":       { "low": false, "warning": 30,   "critical": 33 },
         "herd_pen/nh3_ppm":      { "low": false, "warning": 20,   "critical": 25 },
         "herd_pen/co2_ppm":      { "low": false, "warning": 3000, "critical": null },
         "warehouse/temp_c":      { "low": false, "warning": 35,   "critical": null },
         "warehouse/rh_pct":      { "low": false, "warning": 75,   "critical": null },
         "warehouse/fill_pct":    { "low": true,  "warning": 15,   "critical": null },
         "pump/vibration_mm_s":   { "low": false, "warning": 4.5,  "critical": 7.0 },
         "pump/motor_temp_c":     { "low": false, "warning": 75,   "critical": 90.0 }
       }
     }'::jsonb,
     'PLACEHOLDER pending expert review',
     null),
    ('iot.paddock_alarm', 1, 1, '1970-01-01',
     '{
       "consecutive_outside": 3,
       "window_minutes": 15,
       "min_margin_m": 5,
       "max_accuracy_m": 100
     }'::jsonb,
     'PLACEHOLDER pending expert review',
     null),
    ('forecast.risk', 1, 1, '1970-01-01',
     '{
       "reject_warn_pct": 10,
       "reject_crit_pct": 20,
       "z_warn": 2.5,
       "z_crit": 3.5,
       "mortality_7d_warn": 3,
       "mortality_7d_crit": 5,
       "ph_min": 4.5,
       "ph_max": 8.5,
       "ec_max": 4.0
     }'::jsonb,
     'PLACEHOLDER pending expert review',
     null),
    ('company.machine_risk', 1, 1, '1970-01-01',
     '{
       "min_logs": 3,
       "min_span_days": 30,
       "currently_down_score": 45,
       "breakdown_high_count": 3,
       "breakdown_high_score": 30,
       "breakdown_med_count": 2,
       "breakdown_med_score": 18,
       "downtime_high_hours": 48,
       "downtime_high_score": 25,
       "downtime_med_hours": 16,
       "downtime_med_score": 12,
       "overdue_high_days": 90,
       "overdue_high_score": 20,
       "overdue_med_days": 60,
       "overdue_med_score": 10,
       "usage_high_hours": 600,
       "usage_high_score": 15,
       "level_high_score": 60,
       "level_med_score": 30
     }'::jsonb,
     'PLACEHOLDER pending expert review',
     null),
    ('fire.dry_day', 1, 1, '1970-01-01',
     '{
       "wet_day_mm": 1.0,
       "watch_days": 7,
       "high_days": 14
     }'::jsonb,
     'PLACEHOLDER pending expert review',
     null),
    ('livestock.calendar', 1, 1, '1970-01-01',
     '{
       "heat_grace_days": 7,
       "due_overdue_grace_days": 60,
       "vaccine_due_soon_days": 14
     }'::jsonb,
     'PLACEHOLDER pending expert review',
     null),
    ('livestock.vaccine_drafts', 1, 1, '1970-01-01',
     '{
       "drafts": [
         { "disease": "PMK", "first_age_days": 90, "first_age_dam_days": 90,  "dose2_gap_days": 28,   "repeat_days": 180, "withdrawal_days": null },
         { "disease": "LSD", "first_age_days": 0,  "first_age_dam_days": 180, "dose2_gap_days": null, "repeat_days": 365, "withdrawal_days": 21 }
       ]
     }'::jsonb,
     'PLACEHOLDER pending expert review',
     null)
on conflict do nothing;

-- ---------------------------------------------------------------------
-- 3. Org operational defaults (replaces hardcoded buyer name)
-- ---------------------------------------------------------------------
create table if not exists org_settings (
    organization_id            uuid primary key references organizations(id) on delete cascade,
    default_handoff_buyer_name text null check (default_handoff_buyer_name is null or btrim(default_handoff_buyer_name) <> ''),
    updated_at                 timestamptz not null default now(),
    updated_by                 uuid null
);

alter table org_settings enable row level security;

drop policy if exists org_settings_read on org_settings;
create policy org_settings_read on org_settings
    for select to authenticated
    using (auth_has_org_role(organization_id, 'field_operator'));

revoke insert, update, delete on org_settings from authenticated;
