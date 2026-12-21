-- 004_gis_foundation.sql: Geospatial Intelligence Phase 1A (PostGIS foundation, configurable hierarchy,
-- spatial assets, versioned geometries, map layers, import audit, Flora spatial provenance, RLS).
-- Advisory only: nothing here commands pumps, valves or actuators.

-- =====================================================================
-- 0. PostGIS extension (compatible with local postgis/postgis and Supabase Cloud)
-- =====================================================================
create schema if not exists extensions;
create extension if not exists postgis;

-- =====================================================================
-- 1. farms: per-farm UTM SRID (Indonesia spans 32646..32654 N and 32746..32754 S)
--    + configurable non-overlapping zone boundary enforcement
-- =====================================================================
alter table farms
    add column utm_srid int check (utm_srid between 32601 and 32760),
    add column enforce_non_overlapping_zones boolean not null default true;

create or replace function utm_srid_for_point(p_lon double precision, p_lat double precision)
returns int language sql immutable as $$
    select (case when p_lat >= 0 then 32600 else 32700 end)
           + greatest(1, least(60, floor((p_lon + 180.0) / 6.0)::int + 1))
$$;

-- =====================================================================
-- 2. run_input_refs: allow spatial provenance reference for Flora runs
-- =====================================================================
alter table run_input_refs drop constraint if exists run_input_refs_ref_type_check;
alter table run_input_refs add constraint run_input_refs_ref_type_check check (ref_type in (
    'field_reading', 'irrigation_plan', 'irrigation_event', 'batch', 'storage_baseline',
    'prior_snapshot', 'soil_profile_version', 'crop_profile_version', 'calc_config_version',
    'spatial_feature_version'));

-- =====================================================================
-- 3. spatial_hierarchy_nodes (configurable farm -> estate -> sub_estate -> division -> block -> plot/zone)
-- =====================================================================
create table spatial_hierarchy_nodes (
    id           uuid primary key default gen_random_uuid(),
    farm_id      uuid not null references farms(id),
    parent_id    uuid,
    node_type    text not null check (node_type in (
                     'farm', 'estate', 'sub_estate', 'division', 'block', 'plot', 'zone', 'agricultural_zone')),
    code         text not null,
    name         text not null,
    linked_table text check (linked_table in ('farms', 'blocks', 'zones')),
    linked_id    uuid,
    metadata     jsonb not null default '{}'::jsonb,
    is_active    boolean not null default true,
    created_by   uuid,
    created_at   timestamptz not null default now(),
    unique (farm_id, node_type, code),
    unique (id, farm_id),
    foreign key (parent_id, farm_id) references spatial_hierarchy_nodes(id, farm_id),
    check ((linked_table is null) = (linked_id is null))
);
create unique index ux_shn_linked on spatial_hierarchy_nodes(farm_id, linked_table, linked_id)
    where linked_table is not null;
create index ix_shn_farm_parent on spatial_hierarchy_nodes(farm_id, parent_id);

-- =====================================================================
-- 4. spatial_assets (warehouses, water sources, canals, roads, drainage, outlets, etc.)
-- =====================================================================
create table spatial_assets (
    id                uuid primary key default gen_random_uuid(),
    farm_id           uuid not null references farms(id),
    hierarchy_node_id uuid,
    asset_category    text not null check (asset_category in (
                          'warehouse', 'water_source', 'reservoir', 'water_storage', 'irrigation_canal',
                          'pipeline', 'pump_station', 'manifold_node', 'irrigation_line', 'irrigation_outlet',
                          'irrigation_zone', 'drainage_channel', 'road', 'sensor_station', 'custom')),
    code              text not null,
    name              text not null,
    linked_table      text check (linked_table in ('pumps', 'manifolds', 'irrigation_lines', 'devices', 'zones')),
    linked_id         uuid,
    attributes        jsonb not null default '{}'::jsonb,
    status            text not null default 'active' check (status in ('planned', 'active', 'inactive', 'retired')),
    created_by        uuid,
    created_at        timestamptz not null default now(),
    unique (farm_id, code),
    unique (id, farm_id),
    foreign key (hierarchy_node_id, farm_id) references spatial_hierarchy_nodes(id, farm_id),
    check ((linked_table is null) = (linked_id is null))
);
create index ix_spatial_assets_farm_cat on spatial_assets(farm_id, asset_category);

-- =====================================================================
-- 5. spatial_imports (staged import preview, validation report, idempotent commit, revert audit)
-- =====================================================================
create table spatial_imports (
    id                uuid primary key default gen_random_uuid(),
    farm_id           uuid not null references farms(id),
    file_name         text not null,
    format            text not null check (format in ('geojson', 'geopackage', 'csv', 'kml', 'shapefile', 'geotiff')),
    detected_srid     int,
    target_type       text not null check (target_type in ('farm', 'block', 'zone', 'hierarchy_node', 'spatial_asset')),
    field_mapping     jsonb not null default '{}'::jsonb,
    staged_features   jsonb not null default '[]'::jsonb,
    status            text not null check (status in ('uploaded', 'validated', 'committed', 'failed', 'rolled_back')),
    idempotency_key   text,
    feature_count     int not null default 0,
    valid_count       int not null default 0,
    error_count       int not null default 0,
    validation_report jsonb not null default '[]'::jsonb,
    uploaded_by       uuid not null,
    committed_by      uuid,
    committed_at      timestamptz,
    reverted_by       uuid,
    reverted_at       timestamptz,
    created_at        timestamptz not null default now(),
    unique (id, farm_id)
);
create unique index ux_spatial_imports_idem on spatial_imports(farm_id, idempotency_key)
    where idempotency_key is not null;

-- =====================================================================
-- 6. spatial_feature_versions (canonical EPSG:4326, append-only except demoting current + closing upper bound)
-- =====================================================================
create table spatial_feature_versions (
    id            uuid primary key default gen_random_uuid(),
    farm_id       uuid not null references farms(id),
    subject_type  text not null check (subject_type in ('farm', 'block', 'zone', 'hierarchy_node', 'spatial_asset')),
    subject_id    uuid not null,
    version       int not null check (version > 0),
    is_current    boolean not null default true,
    valid_during  tstzrange not null default tstzrange(now(), null, '[)'),
    geom          geometry(Geometry, 4326) not null,
    geom_type     text not null,
    source_srid   int not null default 4326,
    calc_srid     int,
    area_m2       numeric(16,2),
    perimeter_m   numeric(14,2),
    length_m      numeric(14,2),
    centroid_lon  numeric(9,6),
    centroid_lat  numeric(9,6),
    source_type   text not null check (source_type in (
                      'manual_draw', 'import_geojson', 'import_gpkg', 'import_shp',
                      'import_kml', 'import_csv', 'qgis_sync', 'gps_survey', 'revert')),
    import_id     uuid,
    change_reason text,
    created_by    uuid,
    created_at    timestamptz not null default now(),
    unique (farm_id, subject_type, subject_id, version),
    foreign key (import_id, farm_id) references spatial_imports(id, farm_id),
    check (ST_IsValid(geom)),
    check (not ST_IsEmpty(geom)),
    check (not isempty(valid_during)),
    exclude using gist (farm_id with =, subject_type with =, subject_id with =, valid_during with &&)
);
create unique index ux_sfv_current
    on spatial_feature_versions(farm_id, subject_type, subject_id) where is_current;
create index ix_sfv_geom_current
    on spatial_feature_versions using gist (geom) where is_current;
create index ix_sfv_farm_subject
    on spatial_feature_versions(farm_id, subject_type, subject_id, version desc);
create index ix_sfv_import
    on spatial_feature_versions(import_id) where import_id is not null;

create function sfv_guard_update() returns trigger language plpgsql as $$
begin
    if tg_op = 'DELETE' then
        raise exception 'spatial_feature_versions rows cannot be deleted' using errcode = '55000';
    end if;
    if (to_jsonb(new) - 'is_current' - 'valid_during') is distinct from (to_jsonb(old) - 'is_current' - 'valid_during')
       or (new.is_current and not old.is_current)
       or (not old.is_current and new.valid_during is distinct from old.valid_during)
       or lower(new.valid_during) is distinct from lower(old.valid_during)
       or upper(old.valid_during) is not null then
        raise exception 'spatial_feature_versions are immutable except demoting is_current and closing valid_during'
            using errcode = '55000';
    end if;
    return new;
end $$;
create trigger trg_sfv_guard before update or delete on spatial_feature_versions
    for each row execute function sfv_guard_update();

-- =====================================================================
-- 7. spatial_layers (per-farm layer definitions and styles)
-- =====================================================================
create table spatial_layers (
    id              uuid primary key default gen_random_uuid(),
    farm_id         uuid not null references farms(id),
    code            text not null,
    name_key        text not null,
    layer_group     text not null check (layer_group in ('boundary', 'agronomy', 'irrigation', 'terrain', 'satellite', 'asset', 'flora')),
    source_kind     text not null check (source_kind in ('mvt_vector', 'geojson', 'raster_xyz', 'cog_tile', 'wms')),
    style_json      jsonb not null default '{}'::jsonb,
    z_order         int not null default 0,
    default_visible boolean not null default true,
    min_zoom        int not null default 0 check (min_zoom between 0 and 22),
    max_zoom        int not null default 22 check (max_zoom between 0 and 22 and max_zoom >= min_zoom),
    created_at      timestamptz not null default now(),
    unique (farm_id, code)
);

-- =====================================================================
-- 8. RLS policies + security hardening
-- =====================================================================
alter table spatial_hierarchy_nodes  enable row level security;
alter table spatial_assets           enable row level security;
alter table spatial_feature_versions enable row level security;
alter table spatial_layers           enable row level security;
alter table spatial_imports          enable row level security;

-- hierarchy / assets / layers: farm members read, manager writes
do $$
declare
    t text;
begin
    foreach t in array array['spatial_hierarchy_nodes', 'spatial_assets', 'spatial_layers']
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

-- versioned geometries and imports: read-only via RLS (backend is sole writer)
create policy sfv_sel     on spatial_feature_versions for select using (auth_has_farm_role(farm_id, 'field_operator'));
create policy imports_sel on spatial_imports          for select using (auth_has_farm_role(farm_id, 'supervisor'));

-- F1 hardening: prevent PostgREST authenticated role from reading hashed device API keys directly
revoke select (key_hash) on devices from authenticated;
