-- =====================================================================
-- 107_harvest_round_planner_config.sql
-- PR E: Harvest Round Planner (deterministic math only, read-only).
-- Seeds global PLACEHOLDER defaults in calc_config_versions for
-- plantation.harvest_planner@1. Zero new tables or mutations to
-- historical blocks, harvest entries, or plantation_palm_counts.
-- =====================================================================

insert into calc_config_versions (module, version, module_version, effective_from, organization_id, config, notes)
values (
    'plantation.harvest_planner',
    1,
    1,
    '1970-01-01',
    null,
    '{
      "target_rotation_days": 10,
      "kg_per_harvester_day": 1500,
      "truck_capacity_kg": 8000
    }'::jsonb,
    'PLACEHOLDER pending estate ops review'
)
on conflict do nothing;
