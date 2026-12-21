-- 006_gis_hydraulics.sql: Explicit hydraulic network topology decoupled from geometric proximity,
-- water source registry, and default irrigation/flora spatial layers.
-- Advisory/read-analytics only: zero actuator/equipment control tables.

-- =====================================================================
-- 1. water_sources (farm-scoped physical water sources)
-- =====================================================================
create table water_sources (
    id                  uuid primary key default gen_random_uuid(),
    farm_id             uuid not null references farms(id),
    code                text not null,
    name                text not null,
    source_type         text not null check (source_type in (
                            'river_intake', 'reservoir', 'borehole', 'well', 'pond',
                            'canal_intake', 'rainwater_tank', 'municipal', 'other')),
    capacity_m3         numeric(14,2) check (capacity_m3 >= 0),
    reliable_flow_l_min numeric(10,2) check (reliable_flow_l_min >= 0),
    status              text not null default 'active' check (status in (
                            'planned', 'active', 'seasonal', 'inactive', 'retired')),
    spatial_asset_id    uuid,
    metadata            jsonb not null default '{}'::jsonb,
    created_by          uuid,
    created_at          timestamptz not null default now(),
    unique (farm_id, code),
    unique (id, farm_id),
    foreign key (spatial_asset_id, farm_id) references spatial_assets(id, farm_id)
);
create index ix_ws_farm on water_sources(farm_id);

-- =====================================================================
-- 2. hydraulic_nodes (explicit graph vertices: sources, pumps, manifolds, zone intakes)
-- =====================================================================
create table hydraulic_nodes (
    id               uuid primary key default gen_random_uuid(),
    farm_id          uuid not null references farms(id),
    node_kind        text not null check (node_kind in (
                         'water_source', 'reservoir', 'storage', 'pump', 'manifold',
                         'junction', 'outlet', 'zone_intake', 'drainage_outfall')),
    code             text not null,
    name             text not null,
    linked_table     text check (linked_table in (
                         'water_sources', 'pumps', 'manifolds', 'irrigation_lines', 'zones', 'spatial_assets')),
    linked_id        uuid,
    spatial_asset_id uuid,
    elevation_m      numeric(8,2),
    status           text not null default 'active' check (status in ('planned', 'active', 'inactive', 'retired')),
    metadata         jsonb not null default '{}'::jsonb,
    created_by       uuid,
    created_at       timestamptz not null default now(),
    unique (farm_id, code),
    unique (id, farm_id),
    foreign key (spatial_asset_id, farm_id) references spatial_assets(id, farm_id),
    check ((linked_table is null) = (linked_id is null))
);
create index ix_hn_farm_kind on hydraulic_nodes(farm_id, node_kind);

-- =====================================================================
-- 3. hydraulic_edges (explicit directed hydraulic connectivity — never inferred by proximity)
-- =====================================================================
create table hydraulic_edges (
    id                         uuid primary key default gen_random_uuid(),
    farm_id                    uuid not null references farms(id),
    code                       text not null,
    name                       text not null,
    edge_kind                  text not null check (edge_kind in (
                                   'intake_pipe', 'main_line', 'sub_main', 'canal',
                                   'lateral_line', 'distribution', 'drainage_channel', 'gravity_feed')),
    from_node_id               uuid not null,
    to_node_id                 uuid not null,
    linked_irrigation_line_id  uuid,
    spatial_asset_id           uuid,
    diameter_mm                numeric(8,2) check (diameter_mm > 0),
    rated_flow_l_min           numeric(10,2) check (rated_flow_l_min > 0),
    allocation_fraction        numeric(5,4) check (allocation_fraction > 0 and allocation_fraction <= 1),
    status                     text not null default 'active' check (status in ('planned', 'active', 'inactive', 'retired')),
    metadata                   jsonb not null default '{}'::jsonb,
    created_by                 uuid,
    created_at                 timestamptz not null default now(),
    unique (farm_id, code),
    unique (id, farm_id),
    check (from_node_id <> to_node_id),
    foreign key (from_node_id, farm_id) references hydraulic_nodes(id, farm_id),
    foreign key (to_node_id, farm_id) references hydraulic_nodes(id, farm_id),
    foreign key (linked_irrigation_line_id, farm_id) references irrigation_lines(id, farm_id),
    foreign key (spatial_asset_id, farm_id) references spatial_assets(id, farm_id)
);
create index ix_he_farm_from on hydraulic_edges(farm_id, from_node_id);
create index ix_he_farm_to on hydraulic_edges(farm_id, to_node_id);

-- =====================================================================
-- 4. RLS policies (farm members read, manager writes)
-- =====================================================================
alter table water_sources   enable row level security;
alter table hydraulic_nodes enable row level security;
alter table hydraulic_edges enable row level security;

do $$
declare
    t text;
begin
    foreach t in array array['water_sources', 'hydraulic_nodes', 'hydraulic_edges']
    loop
        execute format('create policy %I on %I for select using (auth_has_farm_role(farm_id, ''field_operator''))',
                       t || '_sel', t);
        execute format('create policy %I on %I for insert with check (auth_has_farm_role(farm_id, ''manager''))',
                       t || '_ins', t);
        execute format('create policy %I on %I for update using (auth_has_farm_role(farm_id, ''manager'')) with check (auth_has_farm_role(farm_id, ''manager''))',
                       t || '_upd', t);
        execute format('create policy %I on %I for delete using (auth_has_farm_role(farm_id, ''manager''))',
                       t || '_del', t);
    end loop;
end $$;

-- =====================================================================
-- 5. Default spatial layers: add flora_water (geojson) and irrigation (mvt_vector)
-- =====================================================================
create or replace function seed_default_spatial_layers()
returns trigger language plpgsql security definer set search_path = public as $$
begin
    insert into spatial_layers (farm_id, code, name_key, layer_group, source_kind, style_json, z_order, default_visible)
    values
        (new.id, 'farms',       'gis.layer.farms',       'boundary',   'mvt_vector', '{"lineColor":"#1b5e20","lineWidth":2.5,"fillOpacity":0.05}'::jsonb, 10, true),
        (new.id, 'blocks',      'gis.layer.blocks',      'boundary',   'mvt_vector', '{"lineColor":"#33691e","lineWidth":1.5,"fillOpacity":0.08}'::jsonb, 20, true),
        (new.id, 'zones',       'gis.layer.zones',       'agronomy',   'mvt_vector', '{"lineColor":"#2e7d32","lineWidth":1.5,"fillColor":"#66bb6a","fillOpacity":0.35}'::jsonb, 30, true),
        (new.id, 'flora_water', 'gis.layer.flora_water', 'flora',      'geojson',    '{"fillOpacity":0.55}'::jsonb, 32, false),
        (new.id, 'irrigation',  'gis.layer.irrigation',  'irrigation', 'mvt_vector', '{"lineColor":"#0288d1","lineWidth":2.5,"circleColor":"#0277bd","circleRadius":6}'::jsonb, 35, true),
        (new.id, 'assets',      'gis.layer.assets',      'asset',      'mvt_vector', '{"circleColor":"#0277bd","circleRadius":6}'::jsonb, 40, true)
    on conflict (farm_id, code) do nothing;
    return new;
end $$;

insert into spatial_layers (farm_id, code, name_key, layer_group, source_kind, style_json, z_order, default_visible)
select f.id, l.code, l.name_key, l.layer_group, l.source_kind, l.style::jsonb, l.z_order, l.vis
  from farms f
  cross join (values
    ('flora_water', 'gis.layer.flora_water', 'flora',      'geojson',    '{"fillOpacity":0.55}', 32, false),
    ('irrigation',  'gis.layer.irrigation',  'irrigation', 'mvt_vector', '{"lineColor":"#0288d1","lineWidth":2.5,"circleColor":"#0277bd","circleRadius":6}', 35, true)
  ) as l(code, name_key, layer_group, source_kind, style, z_order, vis)
on conflict (farm_id, code) do nothing;
