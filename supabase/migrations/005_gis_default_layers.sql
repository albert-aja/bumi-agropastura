-- 005_gis_default_layers.sql: Auto-seed default spatial_layers when any new farm is created,
-- and backfill existing farms missing those layers.

create or replace function seed_default_spatial_layers()
returns trigger language plpgsql security definer set search_path = public as $$
begin
    insert into spatial_layers (farm_id, code, name_key, layer_group, source_kind, style_json, z_order, default_visible)
    values
        (new.id, 'farms',  'gis.layer.farms',  'boundary', 'mvt_vector', '{"lineColor":"#1b5e20","lineWidth":2.5,"fillOpacity":0.05}'::jsonb, 10, true),
        (new.id, 'blocks', 'gis.layer.blocks', 'boundary', 'mvt_vector', '{"lineColor":"#33691e","lineWidth":1.5,"fillOpacity":0.08}'::jsonb, 20, true),
        (new.id, 'zones',  'gis.layer.zones',  'agronomy', 'mvt_vector', '{"lineColor":"#2e7d32","lineWidth":1.5,"fillColor":"#66bb6a","fillOpacity":0.35}'::jsonb, 30, true),
        (new.id, 'assets', 'gis.layer.assets', 'asset',    'mvt_vector', '{"circleColor":"#0277bd","circleRadius":6}'::jsonb, 40, true)
    on conflict (farm_id, code) do nothing;
    return new;
end $$;

drop trigger if exists trg_farms_default_spatial_layers on farms;
create trigger trg_farms_default_spatial_layers
    after insert on farms
    for each row execute function seed_default_spatial_layers();

-- Backfill existing farms missing any default layer
insert into spatial_layers (farm_id, code, name_key, layer_group, source_kind, style_json, z_order, default_visible)
select f.id, l.code, l.name_key, l.layer_group, 'mvt_vector', l.style::jsonb, l.z_order, true
  from farms f
  cross join (values
    ('farms',  'gis.layer.farms',  'boundary', '{"lineColor":"#1b5e20","lineWidth":2.5,"fillOpacity":0.05}', 10),
    ('blocks', 'gis.layer.blocks', 'boundary', '{"lineColor":"#33691e","lineWidth":1.5,"fillOpacity":0.08}', 20),
    ('zones',  'gis.layer.zones',  'agronomy', '{"lineColor":"#2e7d32","lineWidth":1.5,"fillColor":"#66bb6a","fillOpacity":0.35}', 30),
    ('assets', 'gis.layer.assets', 'asset',    '{"circleColor":"#0277bd","circleRadius":6}', 40)
  ) as l(code, name_key, layer_group, style, z_order)
on conflict (farm_id, code) do nothing;
