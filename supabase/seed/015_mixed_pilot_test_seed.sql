do $$ begin
    if coalesce(current_setting('bumi.allow_demo_seed', true), '') <> 'on' then
        raise exception 'demo data refused: set bumi.allow_demo_seed = on, only on a development database';
    end if;
end $$;

-- =====================================================================
-- 015_mixed_pilot_test_seed.sql
-- NON-PRODUCTION ONLY: Mixed Integrated Farm test data seeder for local
-- dev and scratch PostGIS databases. NEVER run in staging or production.
--
-- Repeatable & idempotent: uses deterministic UUIDs (0015 namespace) and
-- ON CONFLICT DO NOTHING (plus day-anchored timestamps for telemetry).
-- Reuses existing Bumi Demo Org, Farm ALPHA / BRAVO, demo users, blocks,
-- zones, devices (002_iot_dev_seed.sql), and FEED-DAIRY inventory items
-- (014_fauna_ration_seed.sql).
--
-- Scenarios seeded (Farm ALPHA unless noted):
--   1. Rich Today / /overview & WhatsApp briefing states (2026-03-06):
--      - Z-CORN-01: healthy telemetry, STRESS / I_rec > 0
--      - Z-NAPIER-01: adequate moisture, OK / I_rec = 0
--      - Z-CORN-02: missing rainfall & soil moisture (NULL / 'missing')
--      - Open anomaly_alerts across CRITICAL, WARNING, INFO + domains
--   2. PR B integrity coverage:
--      - block_nutrient_plans: B-NORTH ('oxide') vs B-SOUTH ('element')
--      - Farm ALPHA Halal-designated state (halal_designated=true, allow_porcine=false)
--      - telemetry_readings: >180d (retention purge candidates) & <7d rows
--        with source='simulated' (plus one explicit NULL/'missing' sample)
--   3. Traceability & hold scenarios:
--      - Healthy released lot MP-REL-01 vs held lot MP-HOLD-01 (earlier
--        expiry for FEFO exclusion check) with QA_HOLD / RETRO_PHI_HOLD
--        event in inv_lot_hold_events and linked trace_lots rows
--   4. Mobile field-test readiness:
--      - Open work orders & checklist items assigned to operator@bumi.test
--        across Z-CORN-01, Z-NAPIER-01, and Z-CORN-02
-- =====================================================================

-- ---------------------------------------------------------------------
-- 1. Rich Today / /overview & WhatsApp Briefing States (Farm ALPHA)
-- ---------------------------------------------------------------------

-- 1a. Daily field readings for 2026-03-06 (NULL => quality 'missing', never 0)
insert into field_readings (
    id, farm_id, zone_id, reading_date, revision, is_current,
    rainfall_mm, rainfall_source, rainfall_quality,
    temp_max_c, temp_max_source, temp_max_quality,
    et0_mm, et0_source, et0_quality,
    soil_moisture_mm, soil_moisture_source, soil_moisture_quality,
    recorded_by
) values
    -- Z-CORN-01: dry/hot, needs irrigation (I_rec > 0)
    ('00000000-0000-0000-0015-000000000101', 'c0000000-0000-0000-0000-000000000001',
     'e0000000-0000-0000-0000-000000000001', date '2026-03-06', 1, true,
     0.0, 'simulated', 'measured',
     34.5, 'simulated', 'measured',
     5.8, 'weather_api', 'imported',
     98.0, 'simulated', 'measured',
     'b0000000-0000-0000-0000-000000000004'),
    -- Z-NAPIER-01: recent rain, healthy/OK
    ('00000000-0000-0000-0015-000000000102', 'c0000000-0000-0000-0000-000000000001',
     'e0000000-0000-0000-0000-000000000002', date '2026-03-06', 1, true,
     18.0, 'simulated', 'measured',
     30.0, 'simulated', 'measured',
     4.2, 'weather_api', 'imported',
     128.0, 'simulated', 'measured',
     'b0000000-0000-0000-0000-000000000004'),
    -- Z-CORN-02: incomplete telemetry (missing rainfall & soil moisture -> render '—')
    ('00000000-0000-0000-0015-000000000103', 'c0000000-0000-0000-0000-000000000001',
     'e0000000-0000-0000-0000-000000000003', date '2026-03-06', 1, true,
     null, 'simulated', 'missing',
     31.0, 'simulated', 'measured',
     4.8, 'weather_api', 'imported',
     null, 'simulated', 'missing',
     'b0000000-0000-0000-0000-000000000004')
on conflict do nothing;

-- 1b. Calculation runs & water balance snapshots (append-only, deterministic)
insert into calculation_runs (
    id, farm_id, zone_id, calc_date, module, calc_config_version_id,
    idempotency_key, status, requested_by
)
select
    r.id::uuid,
    'c0000000-0000-0000-0000-000000000001'::uuid,
    r.zone_id::uuid,
    date '2026-03-06',
    'water_balance',
    cv.id,
    r.idem_key,
    r.status,
    'b0000000-0000-0000-0000-000000000003'::uuid
from (values
    ('00000000-0000-0000-0015-000000000201', 'e0000000-0000-0000-0000-000000000001', 'mp-seed:wb:z-corn-01:2026-03-06',   'completed'),
    ('00000000-0000-0000-0015-000000000202', 'e0000000-0000-0000-0000-000000000002', 'mp-seed:wb:z-napier-01:2026-03-06', 'completed'),
    ('00000000-0000-0000-0015-000000000203', 'e0000000-0000-0000-0000-000000000003', 'mp-seed:wb:z-corn-02:2026-03-06',   'incomplete')
) as r(id, zone_id, idem_key, status)
cross join lateral (
    select id from calc_config_versions order by version desc limit 1
) cv
on conflict do nothing;

insert into water_balance_snapshots (
    id, run_id, farm_id, zone_id, snapshot_date, acceptance_status, is_latest_accepted,
    opening_mm, closing_mm, water_status,
    planned_irrigation_mm, actual_irrigation_mm, effective_irrigation_mm,
    inputs, outputs, completeness, active_flags_json, calculation_trace_json
) values
    -- Z-CORN-01: STRESS, I_rec = 12.0 mm
    ('00000000-0000-0000-0015-000000000211',
     '00000000-0000-0000-0015-000000000201',
     'c0000000-0000-0000-0000-000000000001',
     'e0000000-0000-0000-0000-000000000001',
     date '2026-03-06', 'accepted', true,
     104.0, 98.0, 'STRESS',
     12.0, 0.0, 0.0,
     '{"rainfall_mm":0.0,"temp_max_c":34.5,"et0_mm":5.8,"soil_moisture_mm":98.0}'::jsonb,
     '{"I_rec":12.0,"recommended_irrigation_mm":12.0}'::jsonb,
     '{"complete":true,"missing_inputs":[]}'::jsonb,
     '{"needs_irrigation":true,"heat_stress":true}'::jsonb,
     '[{"step":"soil_balance","status":"ok","closing_mm":98.0},{"step":"advice","I_rec":12.0}]'::jsonb),
    -- Z-NAPIER-01: OK, I_rec = 0.0 mm
    ('00000000-0000-0000-0015-000000000212',
     '00000000-0000-0000-0015-000000000202',
     'c0000000-0000-0000-0000-000000000001',
     'e0000000-0000-0000-0000-000000000002',
     date '2026-03-06', 'accepted', true,
     114.0, 128.0, 'OK',
     0.0, 0.0, 0.0,
     '{"rainfall_mm":18.0,"temp_max_c":30.0,"et0_mm":4.2,"soil_moisture_mm":128.0}'::jsonb,
     '{"I_rec":0.0,"recommended_irrigation_mm":0.0}'::jsonb,
     '{"complete":true,"missing_inputs":[]}'::jsonb,
     '{"needs_irrigation":false}'::jsonb,
     '[{"step":"soil_balance","status":"ok","closing_mm":128.0},{"step":"advice","I_rec":0.0}]'::jsonb),
    -- Z-CORN-02: incomplete (closing_mm MUST be NULL per check constraint)
    ('00000000-0000-0000-0015-000000000213',
     '00000000-0000-0000-0015-000000000203',
     'c0000000-0000-0000-0000-000000000001',
     'e0000000-0000-0000-0000-000000000003',
     date '2026-03-06', 'incomplete', false,
     null, null, null,
     null, null, null,
     '{"rainfall_mm":null,"temp_max_c":31.0,"et0_mm":4.8,"soil_moisture_mm":null}'::jsonb,
     '{}'::jsonb,
     '{"complete":false,"missing_inputs":["rainfall_mm","soil_moisture_mm"]}'::jsonb,
     '{"missing_telemetry":true}'::jsonb,
     '[{"step":"input_check","status":"incomplete","missing":["rainfall_mm","soil_moisture_mm"]}]'::jsonb)
on conflict do nothing;

-- 1c. Open anomaly alerts spanning CRITICAL, WARNING, INFO and domains
insert into anomaly_alerts (
    id, farm_id, zone_id, dedup_key, code, severity, status, message, details,
    first_seen_date, last_seen_date, occurrence_count, opened_by_run_id, last_run_id
) values
    ('00000000-0000-0000-0015-000000000301',
     'c0000000-0000-0000-0000-000000000001',
     'e0000000-0000-0000-0000-000000000001',
     'e0000000-0000-0000-0000-000000000001:LOW_MOISTURE_SUSPECTED_CLOG',
     'LOW_MOISTURE_SUSPECTED_CLOG', 'CRITICAL', 'OPEN',
     'Low soil moisture with zero metered flow on drip line L-A — inspect for clog.',
     '{"domain":"irrigation","line_code":"L-A","soil_moisture_mm":98.0,"recommended_irrigation_mm":12.0}'::jsonb,
     date '2026-03-05', date '2026-03-06', 2,
     '00000000-0000-0000-0015-000000000201', '00000000-0000-0000-0015-000000000201'),
    ('00000000-0000-0000-0015-000000000302',
     'c0000000-0000-0000-0000-000000000001',
     'e0000000-0000-0000-0000-000000000001',
     'e0000000-0000-0000-0000-000000000001:HEAT_STRESS_RISK',
     'HEAT_STRESS_RISK', 'WARNING', 'OPEN',
     'Canopy air temperature exceeded 34 °C advisory threshold on Corn field 1.',
     '{"domain":"weather","temp_max_c":34.5,"threshold_c":34.0}'::jsonb,
     date '2026-03-06', date '2026-03-06', 1,
     '00000000-0000-0000-0015-000000000201', '00000000-0000-0000-0015-000000000201'),
    ('00000000-0000-0000-0015-000000000303',
     'c0000000-0000-0000-0000-000000000001',
     'e0000000-0000-0000-0000-000000000002',
     'e0000000-0000-0000-0000-000000000002:AQUA_DO_AMMONIA_RISK',
     'AQUA_DO_AMMONIA_RISK', 'WARNING', 'OPEN',
     'Simulated aqua advisory: dissolved oxygen trending low with elevated NH3 risk.',
     '{"domain":"aqua","dissolved_oxygen_mg_l":4.1,"nh3_mg_l":0.08,"advisory_only":true}'::jsonb,
     date '2026-03-06', date '2026-03-06', 1,
     '00000000-0000-0000-0015-000000000202', '00000000-0000-0000-0015-000000000202'),
    ('00000000-0000-0000-0015-000000000304',
     'c0000000-0000-0000-0000-000000000001',
     'e0000000-0000-0000-0000-000000000003',
     'e0000000-0000-0000-0000-000000000003:COLD_ROOM_TEMP_EXCURSION',
     'COLD_ROOM_TEMP_EXCURSION', 'CRITICAL', 'OPEN',
     'Harvest cold room CR-2 exceeded target temperature band (> 8 °C).',
     '{"domain":"cold_storage","cold_room_code":"CR-2","temp_c":9.4,"max_target_c":8.0}'::jsonb,
     date '2026-03-06', date '2026-03-06', 1,
     '00000000-0000-0000-0015-000000000203', '00000000-0000-0000-0015-000000000203'),
    ('00000000-0000-0000-0015-000000000305',
     'c0000000-0000-0000-0000-000000000001',
     'e0000000-0000-0000-0000-000000000003',
     'e0000000-0000-0000-0000-000000000003:TELEMETRY_INCOMPLETE',
     'TELEMETRY_INCOMPLETE', 'INFO', 'OPEN',
     'Missing rainfall and soil moisture readings for Corn field 2 on 2026-03-06.',
     '{"domain":"telemetry","missing_inputs":["rainfall_mm","soil_moisture_mm"]}'::jsonb,
     date '2026-03-06', date '2026-03-06', 1,
     '00000000-0000-0000-0015-000000000203', '00000000-0000-0000-0015-000000000203')
on conflict do nothing;

insert into alert_transitions (id, alert_id, from_status, to_status, actor_type, run_id, reason)
select t.id::uuid, t.alert_id::uuid, null, 'OPEN', 'system', t.run_id::uuid, t.reason
from (values
    ('00000000-0000-0000-0015-000000000311', '00000000-0000-0000-0015-000000000301', '00000000-0000-0000-0015-000000000201', 'Seeded mixed pilot alert: low moisture / suspected clog'),
    ('00000000-0000-0000-0015-000000000312', '00000000-0000-0000-0015-000000000302', '00000000-0000-0000-0015-000000000201', 'Seeded mixed pilot alert: heat stress risk'),
    ('00000000-0000-0000-0015-000000000313', '00000000-0000-0000-0015-000000000303', '00000000-0000-0000-0015-000000000202', 'Seeded mixed pilot alert: aqua DO/NH3 risk'),
    ('00000000-0000-0000-0015-000000000314', '00000000-0000-0000-0015-000000000304', '00000000-0000-0000-0015-000000000203', 'Seeded mixed pilot alert: cold-room temp excursion'),
    ('00000000-0000-0000-0015-000000000315', '00000000-0000-0000-0015-000000000305', '00000000-0000-0000-0015-000000000203', 'Seeded mixed pilot alert: missing telemetry')
) as t(id, alert_id, run_id, reason)
where exists (select 1 from anomaly_alerts a where a.id = t.alert_id::uuid)
  and not exists (select 1 from alert_transitions existing where existing.id = t.id::uuid)
on conflict (id) do nothing;

-- ---------------------------------------------------------------------
-- 2. PR B Integrity Coverage (pk_unit, Halal guard, retention telemetry)
-- ---------------------------------------------------------------------

-- 2a. Explicit pk_unit on separate blocks/plans (never mixed on one plan)
insert into block_nutrient_plans (
    id, farm_id, block_id, season, starts_on, ends_on,
    n_kg, p_kg, k_kg, pk_unit, status, created_by
) values
    ('00000000-0000-0000-0015-000000000401',
     'c0000000-0000-0000-0000-000000000001',
     'd0000000-0000-0000-0000-000000000001',
     '2026-MP-OXIDE', date '2026-03-01', date '2026-06-30',
     120.0, 60.0, 80.0, 'oxide', 'active',
     'b0000000-0000-0000-0000-000000000003'),
    ('00000000-0000-0000-0015-000000000402',
     'c0000000-0000-0000-0000-000000000001',
     'd0000000-0000-0000-0000-000000000002',
     '2026-MP-ELEMENT', date '2026-03-01', date '2026-06-30',
     95.0, 22.0, 58.0, 'element', 'active',
     'b0000000-0000-0000-0000-000000000003')
on conflict do nothing;

-- 2b. Halal-designated farm state on Farm ALPHA (no porcine allowed)
update farms
   set halal_designated = true,
       allow_porcine = false
 where id = 'c0000000-0000-0000-0000-000000000001'
   and (halal_designated is distinct from true or allow_porcine is distinct from false);

do $$ begin
    if exists (
        select 1 from animal_groups
         where farm_id = 'c0000000-0000-0000-0000-000000000001'
           and upper(coalesce(species, '')) in ('PIG', 'PORCINE', 'SWINE')
    ) then
        raise exception 'halal integrity check failed: porcine group present on Farm ALPHA';
    end if;
end $$;

-- 2c. Synthetic telemetry_readings (>180d for TelemetryRetentionWorker + <7d recent)
--     Uses only devices from 002_iot_dev_seed.sql so it works with or without BUMI_SIM_FARM=1.
--     Day-anchored UTC timestamps guarantee idempotency across repeated runs.
insert into telemetry_readings (
    farm_id, device_id, channel, ts, seq, value, raw_value, unit, source, quality
)
select
    'c0000000-0000-0000-0000-000000000001'::uuid,
    t.device_id::uuid,
    t.channel,
    ((current_date - t.days_ago) + t.tod) at time zone 'UTC',
    0,
    t.val,
    t.val,
    t.unit,
    'simulated',
    case when t.val is null then 'missing' else 'measured' end
from (values
    -- Older than 180 days (eligible for retention purge on scratch DB)
    ('f4000000-0000-0000-0000-000000000002', 'soil_moisture_mm', 210, time '06:00', 112.4, 'mm'),
    ('f4000000-0000-0000-0000-000000000002', 'soil_moisture_mm', 200, time '06:00', 108.9, 'mm'),
    ('f4000000-0000-0000-0000-000000000001', 'temp_c',           195, time '12:00',  32.1, '°C'),
    ('f4000000-0000-0000-0000-000000000003', 'flow_l_min',       190, time '07:00',  94.5, 'L/min'),
    -- Recent (<7 days, retained)
    ('f4000000-0000-0000-0000-000000000002', 'soil_moisture_mm',   5, time '06:00', 101.2, 'mm'),
    ('f4000000-0000-0000-0000-000000000002', 'soil_moisture_mm',   3, time '06:00',  99.0, 'mm'),
    ('f4000000-0000-0000-0000-000000000002', 'soil_moisture_mm',   1, time '06:00',  null, 'mm'), -- missing sample
    ('f4000000-0000-0000-0000-000000000001', 'temp_c',             3, time '12:00',  34.2, '°C'),
    ('f4000000-0000-0000-0000-000000000001', 'temp_c',             1, time '12:00',  34.5, '°C'),
    ('f4000000-0000-0000-0000-000000000003', 'flow_l_min',         1, time '07:00',  88.0, 'L/min')
) as t(device_id, channel, days_ago, tod, val, unit)
on conflict (device_id, channel, ts, seq) do nothing;

-- ---------------------------------------------------------------------
-- 3. Traceability & Hold Scenarios (FEFO exclusion + lot lineage)
-- ---------------------------------------------------------------------

-- Reuse existing WH-FEED bin F1 and item FEED-DAIRY from 014_fauna_ration_seed.sql.
-- MP-HOLD-01 expires SOONER than MP-REL-01 so FEFO exclusion is immediately visible.
insert into inv_lots (id, organization_id, farm_id, item_id, lot_code, expires_on, created_by)
select
    l.id::uuid,
    f.organization_id,
    f.id,
    '00000000-0000-0000-0013-000000000003'::uuid,
    l.lot_code,
    current_date + l.expires_in_days,
    'b0000000-0000-0000-0000-000000000003'::uuid
from farms f
cross join (values
    ('00000000-0000-0000-0015-000000000501', 'MP-HOLD-01', 15),
    ('00000000-0000-0000-0015-000000000502', 'MP-REL-01',  45)
) as l(id, lot_code, expires_in_days)
where f.id = 'c0000000-0000-0000-0000-000000000001'
on conflict do nothing;

insert into inv_ledger (id, farm_id, item_id, lot_id, bin_id, movement_type, quantity, recorded_by) values
    ('00000000-0000-0000-0015-000000000511', 'c0000000-0000-0000-0000-000000000001',
     '00000000-0000-0000-0013-000000000003', '00000000-0000-0000-0015-000000000501',
     '00000000-0000-0000-0013-000000000002', 'receipt', 250, 'b0000000-0000-0000-0000-000000000003'),
    ('00000000-0000-0000-0015-000000000512', 'c0000000-0000-0000-0000-000000000001',
     '00000000-0000-0000-0013-000000000003', '00000000-0000-0000-0015-000000000502',
     '00000000-0000-0000-0013-000000000002', 'receipt', 500, 'b0000000-0000-0000-0000-000000000003')
on conflict (id) do nothing;

-- Active QA_HOLD / RETRO_PHI_HOLD event on MP-HOLD-01
insert into inv_lot_hold_events (id, farm_id, lot_id, action, reason, recorded_by) values
    ('00000000-0000-0000-0015-000000000521',
     'c0000000-0000-0000-0000-000000000001',
     '00000000-0000-0000-0015-000000000501',
     'hold',
     'QA_HOLD: moisture clumping detected; RETRO_PHI_HOLD check pending lab clearance.',
     'b0000000-0000-0000-0000-000000000003')
on conflict (id) do nothing;

-- Corresponding trace_lots & inv_lot_trace_links for lot-lineage UI
insert into trace_lots (
    id, organization_id, farm_id, lot_code, lot_kind, origin_domain,
    origin_entity_id, quantity, uom_code, container_type, status, metadata, created_by
)
select
    tl.id::uuid,
    f.organization_id,
    f.id,
    tl.lot_code,
    'input_batch',
    'inventory',
    tl.inv_lot_id::uuid,
    tl.qty,
    'kg',
    'sack',
    tl.status,
    tl.meta::jsonb,
    'b0000000-0000-0000-0000-000000000003'::uuid
from farms f
cross join (values
    ('00000000-0000-0000-0015-000000000531', 'MP-TR-HOLD-01', '00000000-0000-0000-0015-000000000501', 250, 'quarantined', '{"hold_type":"QA_HOLD","retro_phi_hold":true}'),
    ('00000000-0000-0000-0015-000000000532', 'MP-TR-REL-01',  '00000000-0000-0000-0015-000000000502', 500, 'active',      '{"hold_type":null,"released":true}')
) as tl(id, lot_code, inv_lot_id, qty, status, meta)
where f.id = 'c0000000-0000-0000-0000-000000000001'
on conflict do nothing;

insert into inv_lot_trace_links (inv_lot_id, trace_lot_id, farm_id) values
    ('00000000-0000-0000-0015-000000000501', '00000000-0000-0000-0015-000000000531', 'c0000000-0000-0000-0000-000000000001'),
    ('00000000-0000-0000-0015-000000000502', '00000000-0000-0000-0015-000000000532', 'c0000000-0000-0000-0000-000000000001')
on conflict (inv_lot_id, trace_lot_id) do nothing;

-- ---------------------------------------------------------------------
-- 4. Mobile Field-Test Readiness (open work orders across demo zones)
-- ---------------------------------------------------------------------

insert into work_orders (
    id, farm_id, zone_id, title, description, status, priority, assigned_to, due_date, created_by
) values
    ('00000000-0000-0000-0015-000000000601',
     'c0000000-0000-0000-0000-000000000001',
     'e0000000-0000-0000-0000-000000000001',
     'Inspect drip line L-A for clog',
     'Soil moisture low with zero metered flow; verify manifold pressure and emitters.',
     'assigned', 'high', 'b0000000-0000-0000-0000-000000000004',
     current_date, 'b0000000-0000-0000-0000-000000000003'),
    ('00000000-0000-0000-0015-000000000602',
     'c0000000-0000-0000-0000-000000000001',
     'e0000000-0000-0000-0000-000000000003',
     'Log missing rainfall and moisture',
     'Field reading incomplete for Corn field 2; record rain gauge and soil probe check.',
     'assigned', 'high', 'b0000000-0000-0000-0000-000000000004',
     current_date, 'b0000000-0000-0000-0000-000000000003'),
    ('00000000-0000-0000-0015-000000000603',
     'c0000000-0000-0000-0000-000000000001',
     'e0000000-0000-0000-0000-000000000002',
     'Verify water-advice target after rain',
     'Confirm Napier forage 1 stays in OK band; skip irrigation if soil remains saturated.',
     'assigned', 'normal', 'b0000000-0000-0000-0000-000000000004',
     current_date, 'b0000000-0000-0000-0000-000000000003')
on conflict (id) do nothing;

insert into work_order_checklist_items (id, work_order_id, farm_id, position, label, required) values
    ('00000000-0000-0000-0015-000000000611', '00000000-0000-0000-0015-000000000601', 'c0000000-0000-0000-0000-000000000001', 1, 'Check manifold M-1 pressure', true),
    ('00000000-0000-0000-0015-000000000612', '00000000-0000-0000-0015-000000000601', 'c0000000-0000-0000-0000-000000000001', 2, 'Walk drip line L-A for blocked emitters', true),
    ('00000000-0000-0000-0015-000000000613', '00000000-0000-0000-0015-000000000601', 'c0000000-0000-0000-0000-000000000001', 3, 'Photo any damaged lateral', false),
    ('00000000-0000-0000-0015-000000000621', '00000000-0000-0000-0015-000000000602', 'c0000000-0000-0000-0000-000000000001', 1, 'Read manual rain gauge on Z-CORN-02', true),
    ('00000000-0000-0000-0015-000000000622', '00000000-0000-0000-0015-000000000602', 'c0000000-0000-0000-0000-000000000001', 2, 'Check soil probe cable and battery', true),
    ('00000000-0000-0000-0015-000000000631', '00000000-0000-0000-0015-000000000603', 'c0000000-0000-0000-0000-000000000001', 1, 'Inspect soil surface moisture', true),
    ('00000000-0000-0000-0015-000000000632', '00000000-0000-0000-0015-000000000603', 'c0000000-0000-0000-0000-000000000001', 2, 'Confirm no unplanned irrigation started', false)
on conflict (id) do nothing;
