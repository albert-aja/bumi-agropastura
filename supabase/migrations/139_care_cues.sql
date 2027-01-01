-- Settings of the biological care cues. The cues themselves are computed on read and never stored.
-- Every value is a draft for expert review; null keeps the matching cue hidden.
insert into calc_config_versions (module, version, module_version, effective_from, config, notes, organization_id)
values
    ('care.cues', 1, 1, '1970-01-01',
     '{
       "horizon_days": 14,
       "recent_spray_hours": 24,
       "arrival_watch_days": 14,
       "post_weaning_watch_days": 14,
       "fasting_days_before": { "livestock": 1, "poultry": 1, "aqua": 1 },
       "flock": {},
       "grading_every_days": { "CATFISH": 14, "TILAPIA": 30 },
       "harvest_lookback_hours": 72,
       "harvest_target_hours": { "palm_ffb": null, "fish": null, "carcass": null, "wet_corn": null, "cocoa": null },
       "late_pregnancy_days": 60,
       "heat_check_soon_days": 3
     }'::jsonb,
     'PLACEHOLDER pending expert review',
     null)
on conflict do nothing;

-- The re-entry cues are read from crop treatments, whose 029 select policy names no specialist role.
create policy crop_treatments_spec_sel on crop_treatments
    for select using (auth_is_farm_specialist(farm_id, 'agronomist', 'crop'));

call public.apply_api_policies();
