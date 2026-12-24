-- IoT simulator part 1 - LOCAL DEV seed: tanks, cold rooms, a warehouse and one simulated device per type and target
-- on Farm ALPHA (40 devices, plus the 3 of 002_iot_dev_seed.sql). Repeatable: fixed UUIDs + ON CONFLICT DO NOTHING.
-- Never run this against production: the device keys are public dev keys (bk_dev_ + serial, lower case, '-' as '_').
-- Used by sim/scenarios/full_farm.yaml. Devices are attached from 30 days before the seed is applied: a longer window
-- makes the aggregation job write months of empty features for every target.

insert into tanks (id, farm_id, code, name, contents, capacity_l) values
    ('f6000000-0000-0000-0000-000000000001', 'c0000000-0000-0000-0000-000000000001', 'WT-1', 'Water tank 1', 'water', 20000),
    ('f6000000-0000-0000-0000-000000000002', 'c0000000-0000-0000-0000-000000000001', 'WT-2', 'Water tank 2', 'water', 10000),
    ('f6000000-0000-0000-0000-000000000003', 'c0000000-0000-0000-0000-000000000001', 'FT-1', 'Diesel tank', 'fuel', 2000)
on conflict do nothing;

insert into cold_rooms (id, farm_id, code, name) values
    ('f7000000-0000-0000-0000-000000000001', 'c0000000-0000-0000-0000-000000000001', 'CR-1', 'Milk cold room'),
    ('f7000000-0000-0000-0000-000000000002', 'c0000000-0000-0000-0000-000000000001', 'CR-2', 'Harvest cold room')
on conflict do nothing;

insert into inv_warehouses (id, organization_id, farm_id, code, name, created_by)
select 'f8000000-0000-0000-0000-000000000001', organization_id, id, 'WH-SIM', 'Feed and grain store', 'f9000000-0000-0000-0000-000000000001'
from farms where id = 'c0000000-0000-0000-0000-000000000001'
on conflict do nothing;

insert into devices (id, farm_id, device_type_version_id, serial, name, status, is_simulated, key_hash)
select x.id::uuid, 'c0000000-0000-0000-0000-000000000001'::uuid, v.id, x.serial, x.name, 'active', true,
       encode(sha256(convert_to(x.dev_key, 'UTF8')), 'hex')
from (values
    ('fa000000-0000-0000-0000-000000000003', 'SIM-RG-Z-CORN-01', 'Simulated rain gauge Z-CORN-01', 'RAIN_GAUGE', 'bk_dev_sim_rg_z_corn_01'),
    ('fa000000-0000-0000-0000-000000000004', 'SIM-WIND-Z-CORN-01', 'Simulated wind sensor Z-CORN-01', 'WIND_SENSOR', 'bk_dev_sim_wind_z_corn_01'),
    ('fa000000-0000-0000-0000-000000000005', 'SIM-SUN-Z-CORN-01', 'Simulated sunlight sensor Z-CORN-01', 'SUNLIGHT_SENSOR', 'bk_dev_sim_sun_z_corn_01'),
    ('fa000000-0000-0000-0000-000000000006', 'SIM-WS-Z-NAPIER-01', 'Simulated weather station Z-NAPIER-01', 'WEATHER_STATION', 'bk_dev_sim_ws_z_napier_01'),
    ('fa000000-0000-0000-0000-000000000007', 'SIM-SP-Z-NAPIER-01', 'Simulated soil probe Z-NAPIER-01', 'SOIL_PROBE', 'bk_dev_sim_sp_z_napier_01'),
    ('fa000000-0000-0000-0000-000000000008', 'SIM-RG-Z-NAPIER-01', 'Simulated rain gauge Z-NAPIER-01', 'RAIN_GAUGE', 'bk_dev_sim_rg_z_napier_01'),
    ('fa000000-0000-0000-0000-000000000009', 'SIM-WIND-Z-NAPIER-01', 'Simulated wind sensor Z-NAPIER-01', 'WIND_SENSOR', 'bk_dev_sim_wind_z_napier_01'),
    ('fa000000-0000-0000-0000-000000000010', 'SIM-SUN-Z-NAPIER-01', 'Simulated sunlight sensor Z-NAPIER-01', 'SUNLIGHT_SENSOR', 'bk_dev_sim_sun_z_napier_01'),
    ('fa000000-0000-0000-0000-000000000011', 'SIM-WS-Z-CORN-02', 'Simulated weather station Z-CORN-02', 'WEATHER_STATION', 'bk_dev_sim_ws_z_corn_02'),
    ('fa000000-0000-0000-0000-000000000012', 'SIM-SP-Z-CORN-02', 'Simulated soil probe Z-CORN-02', 'SOIL_PROBE', 'bk_dev_sim_sp_z_corn_02'),
    ('fa000000-0000-0000-0000-000000000013', 'SIM-RG-Z-CORN-02', 'Simulated rain gauge Z-CORN-02', 'RAIN_GAUGE', 'bk_dev_sim_rg_z_corn_02'),
    ('fa000000-0000-0000-0000-000000000014', 'SIM-WIND-Z-CORN-02', 'Simulated wind sensor Z-CORN-02', 'WIND_SENSOR', 'bk_dev_sim_wind_z_corn_02'),
    ('fa000000-0000-0000-0000-000000000015', 'SIM-SUN-Z-CORN-02', 'Simulated sunlight sensor Z-CORN-02', 'SUNLIGHT_SENSOR', 'bk_dev_sim_sun_z_corn_02'),
    ('fa000000-0000-0000-0000-000000000017', 'SIM-WQ-L-A', 'Simulated water quality L-A', 'WATER_QUALITY', 'bk_dev_sim_wq_l_a'),
    ('fa000000-0000-0000-0000-000000000018', 'SIM-FM-L-B', 'Simulated flow meter L-B', 'FLOW_METER', 'bk_dev_sim_fm_l_b'),
    ('fa000000-0000-0000-0000-000000000019', 'SIM-WQ-L-B', 'Simulated water quality L-B', 'WATER_QUALITY', 'bk_dev_sim_wq_l_b'),
    ('fa000000-0000-0000-0000-000000000020', 'SIM-FM-L-C', 'Simulated flow meter L-C', 'FLOW_METER', 'bk_dev_sim_fm_l_c'),
    ('fa000000-0000-0000-0000-000000000021', 'SIM-WQ-L-C', 'Simulated water quality L-C', 'WATER_QUALITY', 'bk_dev_sim_wq_l_c'),
    ('fa000000-0000-0000-0000-000000000022', 'SIM-PM-P-1', 'Simulated pump monitor P-1', 'PUMP_MONITOR', 'bk_dev_sim_pm_p_1'),
    ('fa000000-0000-0000-0000-000000000023', 'SIM-PM-P-2', 'Simulated pump monitor P-2', 'PUMP_MONITOR', 'bk_dev_sim_pm_p_2'),
    ('fa000000-0000-0000-0000-000000000024', 'SIM-TL-WT-1', 'Simulated tank level WT-1', 'TANK_LEVEL', 'bk_dev_sim_tl_wt_1'),
    ('fa000000-0000-0000-0000-000000000025', 'SIM-WQ-WT-1', 'Simulated water quality WT-1', 'WATER_QUALITY', 'bk_dev_sim_wq_wt_1'),
    ('fa000000-0000-0000-0000-000000000026', 'SIM-TL-WT-2', 'Simulated tank level WT-2', 'TANK_LEVEL', 'bk_dev_sim_tl_wt_2'),
    ('fa000000-0000-0000-0000-000000000027', 'SIM-WQ-WT-2', 'Simulated water quality WT-2', 'WATER_QUALITY', 'bk_dev_sim_wq_wt_2'),
    ('fa000000-0000-0000-0000-000000000028', 'SIM-FUEL-FT-1', 'Simulated fuel tank FT-1', 'FUEL_TANK', 'bk_dev_sim_fuel_ft_1'),
    ('fa000000-0000-0000-0000-000000000029', 'SIM-CRS-CR-1', 'Simulated cold room sensor CR-1', 'COLD_ROOM_SENSOR', 'bk_dev_sim_crs_cr_1'),
    ('fa000000-0000-0000-0000-000000000030', 'SIM-CRS-CR-2', 'Simulated cold room sensor CR-2', 'COLD_ROOM_SENSOR', 'bk_dev_sim_crs_cr_2'),
    ('fa000000-0000-0000-0000-000000000031', 'SIM-SILO-WH-SIM', 'Simulated silo sensor WH-SIM', 'SILO_SENSOR', 'bk_dev_sim_silo_wh_sim'),
    ('fa000000-0000-0000-0000-000000000032', 'SIM-WM-P1', 'Simulated water meter P1', 'WATER_METER', 'bk_dev_sim_wm_p1'),
    ('fa000000-0000-0000-0000-000000000033', 'SIM-PC-P1', 'Simulated pen climate P1', 'PEN_CLIMATE', 'bk_dev_sim_pc_p1'),
    ('fa000000-0000-0000-0000-000000000034', 'SIM-AS-P1', 'Simulated animal scale P1', 'ANIMAL_SCALE', 'bk_dev_sim_as_p1'),
    ('fa000000-0000-0000-0000-000000000035', 'SIM-EGG-P1', 'Simulated egg counter P1', 'EGG_COUNTER', 'bk_dev_sim_egg_p1'),
    ('fa000000-0000-0000-0000-000000000036', 'SIM-WM-Q1', 'Simulated water meter Q1', 'WATER_METER', 'bk_dev_sim_wm_q1'),
    ('fa000000-0000-0000-0000-000000000037', 'SIM-PC-Q1', 'Simulated pen climate Q1', 'PEN_CLIMATE', 'bk_dev_sim_pc_q1'),
    ('fa000000-0000-0000-0000-000000000038', 'SIM-AS-Q1', 'Simulated animal scale Q1', 'ANIMAL_SCALE', 'bk_dev_sim_as_q1'),
    ('fa000000-0000-0000-0000-000000000039', 'SIM-EGG-Q1', 'Simulated egg counter Q1', 'EGG_COUNTER', 'bk_dev_sim_egg_q1'),
    ('fa000000-0000-0000-0000-000000000040', 'SIM-WM-P2', 'Simulated water meter P2', 'WATER_METER', 'bk_dev_sim_wm_p2'),
    ('fa000000-0000-0000-0000-000000000041', 'SIM-PC-P2', 'Simulated pen climate P2', 'PEN_CLIMATE', 'bk_dev_sim_pc_p2'),
    ('fa000000-0000-0000-0000-000000000042', 'SIM-AS-P2', 'Simulated animal scale P2', 'ANIMAL_SCALE', 'bk_dev_sim_as_p2'),
    ('fa000000-0000-0000-0000-000000000043', 'SIM-EGG-P2', 'Simulated egg counter P2', 'EGG_COUNTER', 'bk_dev_sim_egg_p2')
) as x(id, serial, name, type_code, dev_key)
join device_types t on t.code = x.type_code
join device_type_versions v on v.device_type_id = t.id and v.version = 1
on conflict do nothing;

insert into device_attachments (id, farm_id, device_id, target_type, target_id, meter_role, valid_during)
select x.id::uuid, 'c0000000-0000-0000-0000-000000000001'::uuid, x.device_id::uuid, x.target_type, x.target_id::uuid, x.meter_role,
       tstzrange(date_trunc('day', now()) - interval '30 days', null)
from (values
    ('fb000000-0000-0000-0000-000000000003', 'fa000000-0000-0000-0000-000000000003', 'zone', 'e0000000-0000-0000-0000-000000000001', null::text),
    ('fb000000-0000-0000-0000-000000000004', 'fa000000-0000-0000-0000-000000000004', 'zone', 'e0000000-0000-0000-0000-000000000001', null::text),
    ('fb000000-0000-0000-0000-000000000005', 'fa000000-0000-0000-0000-000000000005', 'zone', 'e0000000-0000-0000-0000-000000000001', null::text),
    ('fb000000-0000-0000-0000-000000000006', 'fa000000-0000-0000-0000-000000000006', 'zone', 'e0000000-0000-0000-0000-000000000002', null::text),
    ('fb000000-0000-0000-0000-000000000007', 'fa000000-0000-0000-0000-000000000007', 'zone', 'e0000000-0000-0000-0000-000000000002', null::text),
    ('fb000000-0000-0000-0000-000000000008', 'fa000000-0000-0000-0000-000000000008', 'zone', 'e0000000-0000-0000-0000-000000000002', null::text),
    ('fb000000-0000-0000-0000-000000000009', 'fa000000-0000-0000-0000-000000000009', 'zone', 'e0000000-0000-0000-0000-000000000002', null::text),
    ('fb000000-0000-0000-0000-000000000010', 'fa000000-0000-0000-0000-000000000010', 'zone', 'e0000000-0000-0000-0000-000000000002', null::text),
    ('fb000000-0000-0000-0000-000000000011', 'fa000000-0000-0000-0000-000000000011', 'zone', 'e0000000-0000-0000-0000-000000000003', null::text),
    ('fb000000-0000-0000-0000-000000000012', 'fa000000-0000-0000-0000-000000000012', 'zone', 'e0000000-0000-0000-0000-000000000003', null::text),
    ('fb000000-0000-0000-0000-000000000013', 'fa000000-0000-0000-0000-000000000013', 'zone', 'e0000000-0000-0000-0000-000000000003', null::text),
    ('fb000000-0000-0000-0000-000000000014', 'fa000000-0000-0000-0000-000000000014', 'zone', 'e0000000-0000-0000-0000-000000000003', null::text),
    ('fb000000-0000-0000-0000-000000000015', 'fa000000-0000-0000-0000-000000000015', 'zone', 'e0000000-0000-0000-0000-000000000003', null::text),
    ('fb000000-0000-0000-0000-000000000017', 'fa000000-0000-0000-0000-000000000017', 'irrigation_line', 'f3000000-0000-0000-0000-00000000000a', null::text),
    ('fb000000-0000-0000-0000-000000000018', 'fa000000-0000-0000-0000-000000000018', 'irrigation_line', 'f3000000-0000-0000-0000-00000000000b', 'line_meter'),
    ('fb000000-0000-0000-0000-000000000019', 'fa000000-0000-0000-0000-000000000019', 'irrigation_line', 'f3000000-0000-0000-0000-00000000000b', null::text),
    ('fb000000-0000-0000-0000-000000000020', 'fa000000-0000-0000-0000-000000000020', 'irrigation_line', 'f3000000-0000-0000-0000-00000000000c', 'line_meter'),
    ('fb000000-0000-0000-0000-000000000021', 'fa000000-0000-0000-0000-000000000021', 'irrigation_line', 'f3000000-0000-0000-0000-00000000000c', null::text),
    ('fb000000-0000-0000-0000-000000000022', 'fa000000-0000-0000-0000-000000000022', 'pump', 'f1000000-0000-0000-0000-000000000001', null::text),
    ('fb000000-0000-0000-0000-000000000023', 'fa000000-0000-0000-0000-000000000023', 'pump', 'f1000000-0000-0000-0000-000000000002', null::text),
    ('fb000000-0000-0000-0000-000000000024', 'fa000000-0000-0000-0000-000000000024', 'tank', 'f6000000-0000-0000-0000-000000000001', null::text),
    ('fb000000-0000-0000-0000-000000000025', 'fa000000-0000-0000-0000-000000000025', 'tank', 'f6000000-0000-0000-0000-000000000001', null::text),
    ('fb000000-0000-0000-0000-000000000026', 'fa000000-0000-0000-0000-000000000026', 'tank', 'f6000000-0000-0000-0000-000000000002', null::text),
    ('fb000000-0000-0000-0000-000000000027', 'fa000000-0000-0000-0000-000000000027', 'tank', 'f6000000-0000-0000-0000-000000000002', null::text),
    ('fb000000-0000-0000-0000-000000000028', 'fa000000-0000-0000-0000-000000000028', 'tank', 'f6000000-0000-0000-0000-000000000003', null::text),
    ('fb000000-0000-0000-0000-000000000029', 'fa000000-0000-0000-0000-000000000029', 'cold_room', 'f7000000-0000-0000-0000-000000000001', null::text),
    ('fb000000-0000-0000-0000-000000000030', 'fa000000-0000-0000-0000-000000000030', 'cold_room', 'f7000000-0000-0000-0000-000000000002', null::text),
    ('fb000000-0000-0000-0000-000000000031', 'fa000000-0000-0000-0000-000000000031', 'warehouse', 'f8000000-0000-0000-0000-000000000001', null::text),
    ('fb000000-0000-0000-0000-000000000032', 'fa000000-0000-0000-0000-000000000032', 'herd_pen', '00000000-0000-0000-0012-000000000001', null::text),
    ('fb000000-0000-0000-0000-000000000033', 'fa000000-0000-0000-0000-000000000033', 'herd_pen', '00000000-0000-0000-0012-000000000001', null::text),
    ('fb000000-0000-0000-0000-000000000034', 'fa000000-0000-0000-0000-000000000034', 'herd_pen', '00000000-0000-0000-0012-000000000001', null::text),
    ('fb000000-0000-0000-0000-000000000035', 'fa000000-0000-0000-0000-000000000035', 'herd_pen', '00000000-0000-0000-0012-000000000001', null::text),
    ('fb000000-0000-0000-0000-000000000036', 'fa000000-0000-0000-0000-000000000036', 'herd_pen', '00000000-0000-0000-0012-000000000002', null::text),
    ('fb000000-0000-0000-0000-000000000037', 'fa000000-0000-0000-0000-000000000037', 'herd_pen', '00000000-0000-0000-0012-000000000002', null::text),
    ('fb000000-0000-0000-0000-000000000038', 'fa000000-0000-0000-0000-000000000038', 'herd_pen', '00000000-0000-0000-0012-000000000002', null::text),
    ('fb000000-0000-0000-0000-000000000039', 'fa000000-0000-0000-0000-000000000039', 'herd_pen', '00000000-0000-0000-0012-000000000002', null::text),
    ('fb000000-0000-0000-0000-000000000040', 'fa000000-0000-0000-0000-000000000040', 'herd_pen', '00000000-0000-0000-0012-000000000003', null::text),
    ('fb000000-0000-0000-0000-000000000041', 'fa000000-0000-0000-0000-000000000041', 'herd_pen', '00000000-0000-0000-0012-000000000003', null::text),
    ('fb000000-0000-0000-0000-000000000042', 'fa000000-0000-0000-0000-000000000042', 'herd_pen', '00000000-0000-0000-0012-000000000003', null::text),
    ('fb000000-0000-0000-0000-000000000043', 'fa000000-0000-0000-0000-000000000043', 'herd_pen', '00000000-0000-0000-0012-000000000003', null::text)
) as x(id, device_id, target_type, target_id, meter_role)
where not exists (select 1 from device_attachments a where a.id = x.id::uuid)
on conflict do nothing;
