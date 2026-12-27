do $$ begin
    if coalesce(current_setting('bumi.allow_demo_seed', true), '') <> 'on' then
        raise exception 'demo data refused: set bumi.allow_demo_seed = on, only on a development database';
    end if;
end $$;

-- 003_gis_dev_seed.sql: LOCAL DEV GIS seed. Repeatable (fixed UUIDs / ON CONFLICT DO NOTHING).
-- Demonstrates multi-UTM-zone Indonesia estates:
--   Farm ALPHA: West Java (EPSG:32748, UTM Zone 48S)
--   Farm BRAVO: Central Kalimantan (EPSG:32749, UTM Zone 49S)

-- 1. Farm coordinates + UTM zones (only set where null so manual edits are preserved)
update farms
   set latitude  = coalesce(latitude, -6.915000),
       longitude = coalesce(longitude, 107.606000),
       elevation_m = coalesce(elevation_m, 768.0),
       utm_srid  = coalesce(utm_srid, 32748)
 where id = 'c0000000-0000-0000-0000-000000000001';

update farms
   set latitude  = coalesce(latitude, -2.210000),
       longitude = coalesce(longitude, 113.920000),
       elevation_m = coalesce(elevation_m, 25.0),
       utm_srid  = coalesce(utm_srid, 32749)
 where id = 'c0000000-0000-0000-0000-000000000002';

-- 2. Spatial hierarchy nodes linking existing farms, blocks, and zones
insert into spatial_hierarchy_nodes (id, farm_id, parent_id, node_type, code, name, linked_table, linked_id, created_by) values
    ('94000000-0000-0000-0000-000000000001', 'c0000000-0000-0000-0000-000000000001', null, 'farm', 'ALPHA', 'Farm Alpha', 'farms', 'c0000000-0000-0000-0000-000000000001', 'b0000000-0000-0000-0000-000000000001'),
    ('94000000-0000-0000-0000-000000000002', 'c0000000-0000-0000-0000-000000000001', '94000000-0000-0000-0000-000000000001', 'block', 'B-NORTH', 'North block', 'blocks', 'd0000000-0000-0000-0000-000000000001', 'b0000000-0000-0000-0000-000000000001'),
    ('94000000-0000-0000-0000-000000000003', 'c0000000-0000-0000-0000-000000000001', '94000000-0000-0000-0000-000000000001', 'block', 'B-SOUTH', 'South block', 'blocks', 'd0000000-0000-0000-0000-000000000002', 'b0000000-0000-0000-0000-000000000001'),
    ('94000000-0000-0000-0000-000000000004', 'c0000000-0000-0000-0000-000000000001', '94000000-0000-0000-0000-000000000002', 'zone', 'Z-CORN-01', 'Corn field 1', 'zones', 'e0000000-0000-0000-0000-000000000001', 'b0000000-0000-0000-0000-000000000001'),
    ('94000000-0000-0000-0000-000000000005', 'c0000000-0000-0000-0000-000000000001', '94000000-0000-0000-0000-000000000003', 'zone', 'Z-NAPIER-01', 'Napier forage 1', 'zones', 'e0000000-0000-0000-0000-000000000002', 'b0000000-0000-0000-0000-000000000001'),
    ('94000000-0000-0000-0000-000000000006', 'c0000000-0000-0000-0000-000000000001', '94000000-0000-0000-0000-000000000003', 'zone', 'Z-CORN-02', 'Corn field 2', 'zones', 'e0000000-0000-0000-0000-000000000003', 'b0000000-0000-0000-0000-000000000001'),
    ('94000000-0000-0000-0000-000000000007', 'c0000000-0000-0000-0000-000000000002', null, 'farm', 'BRAVO', 'Farm Bravo', 'farms', 'c0000000-0000-0000-0000-000000000002', 'b0000000-0000-0000-0000-000000000001'),
    ('94000000-0000-0000-0000-000000000008', 'c0000000-0000-0000-0000-000000000002', '94000000-0000-0000-0000-000000000007', 'block', 'B-EAST', 'East block', 'blocks', 'd0000000-0000-0000-0000-000000000003', 'b0000000-0000-0000-0000-000000000001'),
    ('94000000-0000-0000-0000-000000000009', 'c0000000-0000-0000-0000-000000000002', '94000000-0000-0000-0000-000000000008', 'zone', 'Z-PALM-01', 'Oil palm block', 'zones', 'e0000000-0000-0000-0000-000000000004', 'b0000000-0000-0000-0000-000000000001')
on conflict (id) do nothing;

-- 3. Sample spatial assets on ALPHA and BRAVO
insert into spatial_assets (id, farm_id, hierarchy_node_id, asset_category, code, name, linked_table, linked_id, created_by) values
    ('95000000-0000-0000-0000-000000000001', 'c0000000-0000-0000-0000-000000000001', '94000000-0000-0000-0000-000000000001', 'water_source', 'WS-01', 'Main Reservoir Alpha', null, null, 'b0000000-0000-0000-0000-000000000001'),
    ('95000000-0000-0000-0000-000000000002', 'c0000000-0000-0000-0000-000000000001', '94000000-0000-0000-0000-000000000001', 'warehouse',    'WH-01', 'Central Warehouse Alpha', null, null, 'b0000000-0000-0000-0000-000000000001'),
    ('95000000-0000-0000-0000-000000000003', 'c0000000-0000-0000-0000-000000000001', '94000000-0000-0000-0000-000000000001', 'pump_station', 'P-1',   'Pump Station 1', 'pumps', 'f1000000-0000-0000-0000-000000000001', 'b0000000-0000-0000-0000-000000000001'),
    ('95000000-0000-0000-0000-000000000004', 'c0000000-0000-0000-0000-000000000002', '94000000-0000-0000-0000-000000000007', 'water_source', 'WS-B1', 'River Intake Bravo', null, null, 'b0000000-0000-0000-0000-000000000001')
on conflict (id) do nothing;

-- 4. Seed geometries (built in exact local UTM meters then transformed to EPSG:4326 so areas match zones.area_m2)
insert into spatial_feature_versions (
    id, farm_id, subject_type, subject_id, version, is_current, valid_during,
    geom, geom_type, source_srid, calc_srid,
    area_m2, perimeter_m, length_m, centroid_lon, centroid_lat,
    source_type, change_reason, created_by
)
select
    s.id, s.farm_id, s.subject_type, s.subject_id, 1, true, tstzrange('2026-01-01 00:00:00+07'::timestamptz, null, '[)'),
    g4326,
    replace(ST_GeometryType(g4326), 'ST_', ''),
    s.utm_srid,
    s.utm_srid,
    case when ST_Dimension(g4326) = 2 then round(ST_Area(gutm)::numeric, 2) else null end,
    case when ST_Dimension(g4326) = 2 then round(ST_Perimeter(gutm)::numeric, 2) else null end,
    case when ST_Dimension(g4326) = 1 then round(ST_Length(gutm)::numeric, 2) else null end,
    round(ST_X(ST_Centroid(g4326))::numeric, 6),
    round(ST_Y(ST_Centroid(g4326))::numeric, 6),
    'manual_draw',
    'initial dev seed boundary',
    'b0000000-0000-0000-0000-000000000001'::uuid
from (values
    -- Farm ALPHA (EPSG:32748, West Java)
    ('96000000-0000-0000-0000-000000000001'::uuid, 'c0000000-0000-0000-0000-000000000001'::uuid, 'farm',  'c0000000-0000-0000-0000-000000000001'::uuid, 32748,
     ST_MakeEnvelope(787980, 9234970, 788120, 9235100, 32748)),
    ('96000000-0000-0000-0000-000000000002'::uuid, 'c0000000-0000-0000-0000-000000000001'::uuid, 'block', 'd0000000-0000-0000-0000-000000000001'::uuid, 32748,
     ST_MakeEnvelope(788000, 9235035, 788060, 9235085, 32748)),
    ('96000000-0000-0000-0000-000000000003'::uuid, 'c0000000-0000-0000-0000-000000000001'::uuid, 'block', 'd0000000-0000-0000-0000-000000000002'::uuid, 32748,
     ST_MakeEnvelope(788000, 9234980, 788080, 9235030, 32748)),
    -- ALPHA zones: Z-CORN-01 (50x20=1000), Z-NAPIER-01 (50x50=2500), Z-CORN-02 (20x40=800, touches Z-NAPIER-01)
    ('96000000-0000-0000-0000-000000000004'::uuid, 'c0000000-0000-0000-0000-000000000001'::uuid, 'zone',  'e0000000-0000-0000-0000-000000000001'::uuid, 32748,
     ST_MakeEnvelope(788000, 9235045, 788050, 9235065, 32748)),
    ('96000000-0000-0000-0000-000000000005'::uuid, 'c0000000-0000-0000-0000-000000000001'::uuid, 'zone',  'e0000000-0000-0000-0000-000000000002'::uuid, 32748,
     ST_MakeEnvelope(788000, 9234980, 788050, 9235030, 32748)),
    ('96000000-0000-0000-0000-000000000006'::uuid, 'c0000000-0000-0000-0000-000000000001'::uuid, 'zone',  'e0000000-0000-0000-0000-000000000003'::uuid, 32748,
     ST_MakeEnvelope(788050, 9234990, 788070, 9235030, 32748)),
    -- ALPHA assets
    ('96000000-0000-0000-0000-000000000007'::uuid, 'c0000000-0000-0000-0000-000000000001'::uuid, 'spatial_asset', '95000000-0000-0000-0000-000000000001'::uuid, 32748,
     ST_SetSRID(ST_MakePoint(788095, 9235060), 32748)),
    ('96000000-0000-0000-0000-000000000008'::uuid, 'c0000000-0000-0000-0000-000000000001'::uuid, 'spatial_asset', '95000000-0000-0000-0000-000000000002'::uuid, 32748,
     ST_SetSRID(ST_MakePoint(788105, 9235000), 32748)),
    ('96000000-0000-0000-0000-000000000009'::uuid, 'c0000000-0000-0000-0000-000000000001'::uuid, 'spatial_asset', '95000000-0000-0000-0000-000000000003'::uuid, 32748,
     ST_SetSRID(ST_MakePoint(788090, 9235045), 32748)),
    -- Farm BRAVO (EPSG:32749, Central Kalimantan)
    ('96000000-0000-0000-0000-000000000010'::uuid, 'c0000000-0000-0000-0000-000000000002'::uuid, 'farm',  'c0000000-0000-0000-0000-000000000002'::uuid, 32749,
     ST_MakeEnvelope(824980, 9754980, 825140, 9755100, 32749)),
    ('96000000-0000-0000-0000-000000000011'::uuid, 'c0000000-0000-0000-0000-000000000002'::uuid, 'block', 'd0000000-0000-0000-0000-000000000003'::uuid, 32749,
     ST_MakeEnvelope(825000, 9755000, 825120, 9755050, 32749)),
    ('96000000-0000-0000-0000-000000000012'::uuid, 'c0000000-0000-0000-0000-000000000002'::uuid, 'zone',  'e0000000-0000-0000-0000-000000000004'::uuid, 32749,
     ST_MakeEnvelope(825000, 9755000, 825100, 9755050, 32749)),
    ('96000000-0000-0000-0000-000000000013'::uuid, 'c0000000-0000-0000-0000-000000000002'::uuid, 'spatial_asset', '95000000-0000-0000-0000-000000000004'::uuid, 32749,
     ST_SetSRID(ST_MakePoint(825125, 9755025), 32749))
) as s(id, farm_id, subject_type, subject_id, utm_srid, gutm)
cross join lateral (select ST_Transform(s.gutm, 4326) as g4326) t
on conflict (id) do nothing;

-- 5. Default spatial layers per farm
insert into spatial_layers (farm_id, code, name_key, layer_group, source_kind, style_json, z_order, default_visible)
select f.id, l.code, l.name_key, l.layer_group, 'mvt_vector', l.style::jsonb, l.z_order, l.vis
  from farms f
  cross join (values
    ('farms',  'gis.layer.farms',  'boundary', '{"lineColor":"#1b5e20","lineWidth":2.5,"fillOpacity":0.05}', 10, true),
    ('blocks', 'gis.layer.blocks', 'boundary', '{"lineColor":"#33691e","lineWidth":1.5,"fillOpacity":0.08}', 20, true),
    ('zones',  'gis.layer.zones',  'agronomy', '{"lineColor":"#2e7d32","lineWidth":1.5,"fillColor":"#66bb6a","fillOpacity":0.35}', 30, true),
    ('assets', 'gis.layer.assets', 'asset',    '{"circleColor":"#0277bd","circleRadius":6}', 40, true)
  ) as l(code, name_key, layer_group, style, z_order, vis)
 where f.id in ('c0000000-0000-0000-0000-000000000001', 'c0000000-0000-0000-0000-000000000002')
on conflict (farm_id, code) do nothing;
