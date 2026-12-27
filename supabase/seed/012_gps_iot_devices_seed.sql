do $$ begin
    if coalesce(current_setting('bumi.allow_demo_seed', true), '') <> 'on' then
        raise exception 'demo data refused: set bumi.allow_demo_seed = on, only on a development database';
    end if;
end $$;

-- IoT simulator part 3 - LOCAL DEV seed: a pasture paddock, 5 cows grazing it, their GPS collars and a tractor tracker.
-- Never run this against production: the device keys are public dev keys. Repeatable: fixed UUIDs + ON CONFLICT DO NOTHING.
insert into blocks (id, farm_id, code, name, area_m2) values
    ('d0000000-0000-0000-0000-000000000011', 'c0000000-0000-0000-0000-000000000001', 'PADDOCK-1', 'Pasture paddock', 10000)
on conflict do nothing;
insert into spatial_hierarchy_nodes (id, farm_id, parent_id, node_type, code, name, linked_table, linked_id, created_by) values
    ('94000000-0000-0000-0000-000000000011', 'c0000000-0000-0000-0000-000000000001', '94000000-0000-0000-0000-000000000001', 'block', 'PADDOCK-1',
     'Pasture paddock', 'blocks', 'd0000000-0000-0000-0000-000000000011', 'b0000000-0000-0000-0000-000000000001')
on conflict do nothing;
insert into spatial_feature_versions (
    id, farm_id, subject_type, subject_id, version, is_current, valid_during, geom, geom_type, source_srid, calc_srid,
    area_m2, perimeter_m, centroid_lon, centroid_lat, source_type, change_reason, created_by)
select '96000000-0000-0000-0000-000000000041', 'c0000000-0000-0000-0000-000000000001', 'block',
       'd0000000-0000-0000-0000-000000000011', 1, true, tstzrange('2026-01-01 00:00:00+07'::timestamptz, null, '[)'),
       g4326, 'Polygon', 32748, 32748, round(ST_Area(gutm)::numeric, 2), round(ST_Perimeter(gutm)::numeric, 2),
       round(ST_X(ST_Centroid(g4326))::numeric, 6), round(ST_Y(ST_Centroid(g4326))::numeric, 6),
       'manual_draw', 'initial dev seed boundary', 'b0000000-0000-0000-0000-000000000001'
from (select ST_MakeEnvelope(788100, 9234980, 788200, 9235080, 32748) as gutm) s
cross join lateral (select ST_Transform(s.gutm, 4326) as g4326) t
on conflict do nothing;

insert into lvs_animals (id, organization_id, farm_id, group_id, tag, sex, created_by)
select ('fc000000-0000-0000-0000-00000000000' || n)::uuid, f.organization_id, f.id,
       '00000000-0000-0000-0012-000000000101', 'COW-0' || n, 'female', 'f9000000-0000-0000-0000-000000000001'
from farms f, generate_series(1, 5) n where f.id = 'c0000000-0000-0000-0000-000000000001'
on conflict do nothing;

insert into lvs_grazing (id, farm_id, group_id, block_id, entered_on, recorded_by) values
    ('fd000000-0000-0000-0000-000000000001', 'c0000000-0000-0000-0000-000000000001',
     '00000000-0000-0000-0012-000000000101', 'd0000000-0000-0000-0000-000000000011', current_date,
     'f9000000-0000-0000-0000-000000000001')
on conflict do nothing;

insert into devices (id, farm_id, device_type_version_id, serial, name, is_simulated, key_hash)
select x.id::uuid, 'c0000000-0000-0000-0000-000000000001', v.id, x.serial, x.name, true,
       encode(sha256(convert_to(x.dev_key, 'UTF8')), 'hex')
from (values
    ('fa000000-0000-0000-0000-000000000041', 'SIM-COL-01', 'Simulated collar COW-01', 'ANIMAL_COLLAR', 'bk_dev_sim_col_01'),
    ('fa000000-0000-0000-0000-000000000042', 'SIM-COL-02', 'Simulated collar COW-02', 'ANIMAL_COLLAR', 'bk_dev_sim_col_02'),
    ('fa000000-0000-0000-0000-000000000043', 'SIM-COL-03', 'Simulated collar COW-03', 'ANIMAL_COLLAR', 'bk_dev_sim_col_03'),
    ('fa000000-0000-0000-0000-000000000044', 'SIM-COL-04', 'Simulated collar COW-04', 'ANIMAL_COLLAR', 'bk_dev_sim_col_04'),
    ('fa000000-0000-0000-0000-000000000045', 'SIM-COL-05', 'Simulated collar COW-05', 'ANIMAL_COLLAR', 'bk_dev_sim_col_05'),
    ('fa000000-0000-0000-0000-000000000046', 'SIM-TRK-TR01', 'Simulated tracker Tractor 1', 'TRACTOR_TRACKER', 'bk_dev_sim_trk_tr01')
) as x(id, serial, name, type_code, dev_key)
join device_types t on t.code = x.type_code
join device_type_versions v on v.device_type_id = t.id and v.version = 1
on conflict do nothing;

insert into device_attachments (id, farm_id, device_id, target_type, target_id, valid_during)
select x.id::uuid, 'c0000000-0000-0000-0000-000000000001', x.device_id::uuid, x.target_type, x.target_id::uuid,
       tstzrange(now() - interval '30 days', null)
from (values
    ('fb000000-0000-0000-0000-000000000041', 'fa000000-0000-0000-0000-000000000041', 'animal', 'fc000000-0000-0000-0000-000000000001'),
    ('fb000000-0000-0000-0000-000000000042', 'fa000000-0000-0000-0000-000000000042', 'animal', 'fc000000-0000-0000-0000-000000000002'),
    ('fb000000-0000-0000-0000-000000000043', 'fa000000-0000-0000-0000-000000000043', 'animal', 'fc000000-0000-0000-0000-000000000003'),
    ('fb000000-0000-0000-0000-000000000044', 'fa000000-0000-0000-0000-000000000044', 'animal', 'fc000000-0000-0000-0000-000000000004'),
    ('fb000000-0000-0000-0000-000000000045', 'fa000000-0000-0000-0000-000000000045', 'animal', 'fc000000-0000-0000-0000-000000000005'),
    ('fb000000-0000-0000-0000-000000000046', 'fa000000-0000-0000-0000-000000000046', 'equipment', '00000000-0000-0000-0020-000000000001')
) as x(id, device_id, target_type, target_id)
where not exists (select 1 from device_attachments a where a.id = x.id::uuid)
on conflict do nothing;
