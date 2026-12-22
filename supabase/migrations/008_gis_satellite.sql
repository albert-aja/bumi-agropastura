-- 008_gis_satellite.sql: Satellite & Remote Sensing Intelligence schema (Copernicus Sentinel-2 L2A).
-- Strictly separates source scenes, async versioned processing runs, and derived index observations.
-- Cloudy/missing observations MUST store NULL indices (never conflated with healthy or stressed crops).

-- =====================================================================
-- 1. satellite_observations (scene metadata, cloud cover, band samples / STAC refs)
-- =====================================================================
create table satellite_observations (
    id                uuid primary key default gen_random_uuid(),
    farm_id           uuid not null references farms(id),
    scene_id          text not null,
    satellite         text not null check (satellite in (
                          'sentinel_2a', 'sentinel_2b', 'sentinel_2c',
                          'landsat_8', 'landsat_9', 'planet_scope', 'drone_multispectral', 'other')),
    product_level     text not null default 'L2A' check (product_level in ('L1C', 'L2A', 'SR', 'ortho', 'other')),
    observation_date  date not null,
    acquired_at       timestamptz,
    cloud_cover_pct   numeric(5,2) check (cloud_cover_pct between 0 and 100),
    resolution_m      numeric(6,2) not null default 10.0 check (resolution_m > 0),
    stac_item_url     text,
    source_uri        text,
    tile_url_template text,
    footprint_geom    geometry(Polygon, 4326),
    band_samples_json jsonb,
    processing_status text not null default 'registered' check (processing_status in (
                          'registered', 'queued', 'processed', 'cloudy_skipped', 'failed')),
    metadata          jsonb not null default '{}'::jsonb,
    created_by        uuid,
    created_at        timestamptz not null default now(),
    unique (farm_id, scene_id),
    unique (id, farm_id),
    check (footprint_geom is null or ST_IsValid(footprint_geom))
);
create index ix_sat_obs_farm_date on satellite_observations(farm_id, observation_date desc);
create index ix_sat_obs_footprint on satellite_observations using gist(footprint_geom);

-- =====================================================================
-- 2. vegetation_index_results (append-only NDVI/NDWI/EVI zonal stats)
-- =====================================================================
create table vegetation_index_results (
    id                         uuid primary key default gen_random_uuid(),
    farm_id                    uuid not null references farms(id),
    observation_id             uuid not null,
    run_id                     uuid not null,
    zone_id                    uuid not null,
    spatial_feature_version_id uuid references spatial_feature_versions(id),
    observation_date           date not null,
    is_latest                  boolean not null default true,
    observation_quality        text not null check (observation_quality in (
                                   'valid', 'partial_cloud', 'cloudy_masked', 'missing', 'out_of_footprint')),
    valid_pixel_ratio          numeric(5,4) check (valid_pixel_ratio between 0 and 1),
    cloud_masked_pct           numeric(5,2) check (cloud_masked_pct between 0 and 100),
    ndvi_mean                  numeric(6,4) check (ndvi_mean between -1 and 1),
    ndvi_min                   numeric(6,4) check (ndvi_min between -1 and 1),
    ndvi_max                   numeric(6,4) check (ndvi_max between -1 and 1),
    ndvi_std                   numeric(6,4) check (ndvi_std >= 0),
    ndwi_mean                  numeric(6,4) check (ndwi_mean between -1 and 1),
    ndwi_min                   numeric(6,4) check (ndwi_min between -1 and 1),
    ndwi_max                   numeric(6,4) check (ndwi_max between -1 and 1),
    evi_mean                   numeric(6,4) check (evi_mean between -1 and 1),
    evi_min                    numeric(6,4) check (evi_min between -1 and 1),
    evi_max                    numeric(6,4) check (evi_max between -1 and 1),
    suggested_f_cover          numeric(5,4) check (suggested_f_cover between 0 and 1),
    advisory_note              text,
    sample_count               int not null default 0 check (sample_count >= 0),
    created_at                 timestamptz not null default now(),
    unique (run_id, zone_id),
    foreign key (observation_id, farm_id) references satellite_observations(id, farm_id),
    foreign key (run_id, farm_id) references spatial_processing_runs(id, farm_id),
    foreign key (zone_id, farm_id) references zones(id, farm_id),
    -- Unavailable/cloudy observations MUST NOT carry index values (never confused with crop stress)
    check (
        (observation_quality in ('cloudy_masked', 'missing', 'out_of_footprint'))
        = (ndvi_mean is null and ndwi_mean is null and evi_mean is null)
    )
);
create unique index ux_vir_latest on vegetation_index_results(farm_id, zone_id, observation_date) where is_latest;
create index ix_vir_farm_date on vegetation_index_results(farm_id, observation_date desc);

create function vir_guard_update() returns trigger language plpgsql as $$
begin
    if tg_op = 'DELETE' then
        raise exception 'vegetation_index_results cannot be deleted' using errcode = '55000';
    end if;
    if (to_jsonb(new) - 'is_latest') is distinct from (to_jsonb(old) - 'is_latest')
       or (new.is_latest and not old.is_latest) then
        raise exception 'vegetation_index_results are immutable except demotion of is_latest' using errcode = '55000';
    end if;
    return new;
end $$;
create trigger trg_vir_guard before update or delete on vegetation_index_results
    for each row execute function vir_guard_update();

-- =====================================================================
-- 3. RLS policies
-- =====================================================================
alter table satellite_observations   enable row level security;
alter table vegetation_index_results enable row level security;

create policy sat_obs_sel on satellite_observations for select using (auth_has_farm_role(farm_id, 'field_operator'));
create policy sat_obs_ins on satellite_observations for insert with check (auth_has_farm_role(farm_id, 'manager'));
create policy sat_obs_upd on satellite_observations for update using (auth_has_farm_role(farm_id, 'manager')) with check (auth_has_farm_role(farm_id, 'manager'));
create policy sat_obs_del on satellite_observations for delete using (auth_has_farm_role(farm_id, 'manager'));

-- derived indices: read-only via RLS (backend worker is sole writer)
create policy vir_sel on vegetation_index_results for select using (auth_has_farm_role(farm_id, 'field_operator'));

-- =====================================================================
-- 4. Default spatial layers: add vegetation (geojson) -> 8 layers per farm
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
        (new.id, 'vegetation',  'gis.layer.vegetation',  'satellite',  'geojson',    '{"fillOpacity":0.55}'::jsonb, 34, false),
        (new.id, 'irrigation',  'gis.layer.irrigation',  'irrigation', 'mvt_vector', '{"lineColor":"#0288d1","lineWidth":2.5,"circleColor":"#0277bd","circleRadius":6}'::jsonb, 35, true),
        (new.id, 'assets',      'gis.layer.assets',      'asset',      'mvt_vector', '{"circleColor":"#0277bd","circleRadius":6}'::jsonb, 40, true)
    on conflict (farm_id, code) do nothing;
    return new;
end $$;

insert into spatial_layers (farm_id, code, name_key, layer_group, source_kind, style_json, z_order, default_visible)
select f.id, 'vegetation', 'gis.layer.vegetation', 'satellite', 'geojson', '{"fillOpacity":0.55}'::jsonb, 34, false
  from farms f
on conflict (farm_id, code) do nothing;
