do $$ begin
    if coalesce(current_setting('bumi.allow_demo_seed', true), '') <> 'on' then
        raise exception 'demo data refused: set bumi.allow_demo_seed = on, only on a development database';
    end if;
end $$;

-- Bumi Agropastura F1 - LOCAL DEV seed: simulated IoT devices. Repeatable: fixed UUIDs + ON CONFLICT DO NOTHING.
-- Run AFTER 001_v1_dev_seed.sql and migrations/003_iot.sql (device types are seeded there).
-- Never run this against production: the device keys below are public dev keys.
--
-- Devices on Farm ALPHA (all is_simulated = true), attached from 2026-03-01 00:00 Asia/Jakarta, open-ended:
--   SIM-WS-01       WEATHER_STATION -> zone Z-CORN-01            key bk_dev_sim_ws_01
--   SIM-SP-CORN-01  SOIL_PROBE      -> zone Z-CORN-01            key bk_dev_sim_sp_corn_01
--   SIM-FM-LA-01    FLOW_METER      -> irrigation line L-A       key bk_dev_sim_fm_la_01 (line_meter)
-- Keys are stored as lowercase hex SHA-256 (same as DeviceKeys.hash). The simulator scenarios in
-- backend/src/main/resources/sim/scenarios use exactly these serials and keys.

insert into devices (id, farm_id, device_type_version_id, serial, name, status, is_simulated, key_hash)
select x.id::uuid, 'c0000000-0000-0000-0000-000000000001'::uuid, v.id, x.serial, x.name, 'active', true,
       encode(sha256(convert_to(x.dev_key, 'UTF8')), 'hex')
from (values
    ('f4000000-0000-0000-0000-000000000001', 'SIM-WS-01',      'Simulated weather station',    'WEATHER_STATION', 'bk_dev_sim_ws_01'),
    ('f4000000-0000-0000-0000-000000000002', 'SIM-SP-CORN-01', 'Simulated soil probe corn 1',  'SOIL_PROBE',      'bk_dev_sim_sp_corn_01'),
    ('f4000000-0000-0000-0000-000000000003', 'SIM-FM-LA-01',   'Simulated flow meter line A',  'FLOW_METER',      'bk_dev_sim_fm_la_01')
) as x(id, serial, name, type_code, dev_key)
join device_types t on t.code = x.type_code
join device_type_versions v on v.device_type_id = t.id and v.version = 1
on conflict do nothing;

insert into device_attachments (id, farm_id, device_id, target_type, target_id, meter_role, valid_during) values
    ('f5000000-0000-0000-0000-000000000001', 'c0000000-0000-0000-0000-000000000001', 'f4000000-0000-0000-0000-000000000001',
     'zone', 'e0000000-0000-0000-0000-000000000001', null, tstzrange('2026-03-01 00:00+07', null)),
    ('f5000000-0000-0000-0000-000000000002', 'c0000000-0000-0000-0000-000000000001', 'f4000000-0000-0000-0000-000000000002',
     'zone', 'e0000000-0000-0000-0000-000000000001', null, tstzrange('2026-03-01 00:00+07', null)),
    ('f5000000-0000-0000-0000-000000000003', 'c0000000-0000-0000-0000-000000000001', 'f4000000-0000-0000-0000-000000000003',
     'irrigation_line', 'f3000000-0000-0000-0000-00000000000a', 'line_meter', tstzrange('2026-03-01 00:00+07', null))
on conflict do nothing;
