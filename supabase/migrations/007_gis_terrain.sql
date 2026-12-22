-- 007_gis_terrain.sql: Terrain & Environmental Intelligence schema.
-- Strictly separates source DEM datasets, versioned async processing runs,
-- and derived zonal terrain statistics.
-- Runoff/drainage classes are terrain heuristics distinct from advanced hydrological modeling.

-- =====================================================================
-- 1. terrain_datasets (source DEMs, COG references, or uploaded ASCII/CSV grids)
-- =====================================================================
create table terrain_datasets (
    id                uuid primary key default gen_random_uuid(),
    farm_id           uuid not null references farms(id),
    code              text not null,
    name              text not null,
    dataset_kind      text not null check (dataset_kind in (
                          'dem', 'elevation', 'slope', 'aspect', 'drainage', 'flow_accumulation')),
    source_provider   text not null check (source_provider in (
                          'copernicus_glo30', 'srtm_30m', 'demnas_id', 'drone_photogrammetry',
                          'lidar', 'geotiff_upload', 'ascii_grid_upload', 'survey_points', 'other')),
    format            text not null check (format in (
                          'geotiff', 'cog', 'ascii_grid', 'csv_grid', 'xyz_tiles', 'wms')),
    source_srid       int not null default 4326,
    vertical_datum    text not null default 'EGM2008',
    resolution_m      numeric(10,3) check (resolution_m > 0),
    min_elevation_m   numeric(10,3),
    max_elevation_m   numeric(10,3),
    source_uri        text,
    tile_url_template text,
    checksum_sha256   text,
    bbox_geom         geometry(Polygon, 4326),
    grid_payload      jsonb,
    status            text not null default 'active' check (status in ('draft', 'active', 'superseded', 'archived')),
    metadata          jsonb not null default '{}'::jsonb,
    created_by        uuid,
    created_at        timestamptz not null default now(),
    unique (farm_id, code),
    unique (id, farm_id),
    check (bbox_geom is null or ST_IsValid(bbox_geom))
);
create index ix_td_farm on terrain_datasets(farm_id);
create index ix_td_bbox on terrain_datasets using gist(bbox_geom);

-- =====================================================================
-- 2. spatial_processing_runs (versioned async processing runs, never deleted)
-- =====================================================================
create table spatial_processing_runs (
    id                uuid primary key default gen_random_uuid(),
    farm_id           uuid not null references farms(id),
    pipeline_key      text not null check (pipeline_key in (
                          'terrain_zonal_v1', 'sentinel2_indices_v1', 'hydrology_export_v1')),
    pipeline_version  text not null default '1.0.0',
    source_dataset_id uuid,
    status            text not null check (status in ('queued', 'running', 'completed', 'failed', 'cancelled')),
    attempt_count     int not null default 0 check (attempt_count >= 0),
    max_attempts      int not null default 3 check (max_attempts >= 1),
    idempotency_key   text not null,
    config_json       jsonb not null default '{}'::jsonb,
    result_summary    jsonb not null default '{}'::jsonb,
    error_detail      text,
    requested_by      uuid,
    started_at        timestamptz,
    finished_at       timestamptz,
    created_at        timestamptz not null default now(),
    unique (farm_id, idempotency_key),
    unique (id, farm_id)
);
create index ix_spr_farm_status on spatial_processing_runs(farm_id, status, created_at desc);

create function spr_forbid_delete() returns trigger language plpgsql as $$
begin
    raise exception 'spatial_processing_runs cannot be deleted' using errcode = '55000';
end $$;
create trigger trg_spr_no_delete before delete on spatial_processing_runs
    for each row execute function spr_forbid_delete();

-- =====================================================================
-- 3. zone_terrain_stats (derived per-zone terrain metrics, append-only history)
-- =====================================================================
create table zone_terrain_stats (
    id                         uuid primary key default gen_random_uuid(),
    farm_id                    uuid not null references farms(id),
    run_id                     uuid not null,
    terrain_dataset_id         uuid not null,
    zone_id                    uuid not null,
    spatial_feature_version_id uuid references spatial_feature_versions(id),
    is_current                 boolean not null default true,
    elevation_min_m            numeric(10,3),
    elevation_max_m            numeric(10,3),
    elevation_mean_m           numeric(10,3),
    elevation_relief_m         numeric(10,3),
    slope_mean_deg             numeric(6,3),
    slope_max_deg              numeric(6,3),
    slope_mean_pct             numeric(8,3),
    slope_class                text check (slope_class in ('flat', 'gentle', 'moderate', 'steep', 'very_steep')),
    aspect_mean_deg            numeric(6,2),
    aspect_cardinal            text check (aspect_cardinal in ('flat', 'N', 'NE', 'E', 'SE', 'S', 'SW', 'W', 'NW')),
    twi_mean                   numeric(8,3),
    twi_max                    numeric(8,3),
    flow_accumulation_max      numeric(14,2),
    drainage_class             text check (drainage_class in (
                                   'well_drained', 'moderately_drained', 'imperfectly_drained', 'waterlogging_prone')),
    runoff_risk_class          text check (runoff_risk_class in ('low', 'moderate', 'high', 'very_high')),
    sample_count               int not null default 0 check (sample_count >= 0),
    sampling_method            text not null check (sampling_method in (
                                   'zonal_cells', 'centroid_bilinear', 'external_worker')),
    created_at                 timestamptz not null default now(),
    unique (run_id, zone_id),
    foreign key (run_id, farm_id) references spatial_processing_runs(id, farm_id),
    foreign key (terrain_dataset_id, farm_id) references terrain_datasets(id, farm_id),
    foreign key (zone_id, farm_id) references zones(id, farm_id)
);
create unique index ux_zts_current on zone_terrain_stats(farm_id, zone_id) where is_current;
create index ix_zts_farm_zone on zone_terrain_stats(farm_id, zone_id, created_at desc);

create function zts_guard_update() returns trigger language plpgsql as $$
begin
    if tg_op = 'DELETE' then
        raise exception 'zone_terrain_stats cannot be deleted' using errcode = '55000';
    end if;
    if (to_jsonb(new) - 'is_current') is distinct from (to_jsonb(old) - 'is_current')
       or (new.is_current and not old.is_current) then
        raise exception 'zone_terrain_stats are immutable except demotion of is_current' using errcode = '55000';
    end if;
    return new;
end $$;
create trigger trg_zts_guard before update or delete on zone_terrain_stats
    for each row execute function zts_guard_update();

-- =====================================================================
-- 4. RLS policies
-- =====================================================================
alter table terrain_datasets        enable row level security;
alter table spatial_processing_runs enable row level security;
alter table zone_terrain_stats      enable row level security;

create policy terrain_datasets_sel on terrain_datasets for select using (auth_has_farm_role(farm_id, 'field_operator'));
create policy terrain_datasets_ins on terrain_datasets for insert with check (auth_has_farm_role(farm_id, 'manager'));
create policy terrain_datasets_upd on terrain_datasets for update using (auth_has_farm_role(farm_id, 'manager')) with check (auth_has_farm_role(farm_id, 'manager'));
create policy terrain_datasets_del on terrain_datasets for delete using (auth_has_farm_role(farm_id, 'manager'));

-- processing runs & derived stats: read-only via RLS (backend worker is sole writer)
create policy spr_sel on spatial_processing_runs for select using (auth_has_farm_role(farm_id, 'field_operator'));
create policy zts_sel on zone_terrain_stats      for select using (auth_has_farm_role(farm_id, 'field_operator'));

-- =====================================================================
-- 5. Default spatial layers: add terrain (geojson) -> 7 layers per farm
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
        (new.id, 'terrain',     'gis.layer.terrain',     'terrain',    'geojson',    '{"fillOpacity":0.55}'::jsonb, 33, false),
        (new.id, 'irrigation',  'gis.layer.irrigation',  'irrigation', 'mvt_vector', '{"lineColor":"#0288d1","lineWidth":2.5,"circleColor":"#0277bd","circleRadius":6}'::jsonb, 35, true),
        (new.id, 'assets',      'gis.layer.assets',      'asset',      'mvt_vector', '{"circleColor":"#0277bd","circleRadius":6}'::jsonb, 40, true)
    on conflict (farm_id, code) do nothing;
    return new;
end $$;

insert into spatial_layers (farm_id, code, name_key, layer_group, source_kind, style_json, z_order, default_visible)
select f.id, 'terrain', 'gis.layer.terrain', 'terrain', 'geojson', '{"fillOpacity":0.55}'::jsonb, 33, false
  from farms f
on conflict (farm_id, code) do nothing;
