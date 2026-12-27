do $$ begin
    if coalesce(current_setting('bumi.allow_demo_seed', true), '') <> 'on' then
        raise exception 'demo data refused: set bumi.allow_demo_seed = on, only on a development database';
    end if;
end $$;

-- 005_gis_terrain_seed.sql: Repeatable LOCAL DEV terrain seed (Copernicus GLO-30 & DEMNAS samples).
--   Farm ALPHA (West Java highland ~760-782 m, gently sloping to moderate)
--   Farm BRAVO (Central Kalimantan lowland ~22-26 m, flat to gentle)

insert into terrain_datasets (
    id, farm_id, code, name, dataset_kind, source_provider, format,
    source_srid, vertical_datum, resolution_m, min_elevation_m, max_elevation_m,
    source_uri, bbox_geom, grid_payload, status, metadata, created_by
) values
(
    '9a000000-0000-0000-0000-000000000001',
    'c0000000-0000-0000-0000-000000000001',
    'DEM-ALPHA-GLO30',
    'Alpha Highland DEM (GLO-30)',
    'dem',
    'copernicus_glo30',
    'ascii_grid',
    4326,
    'EGM2008',
    25.000,
    760.000,
    782.000,
    'seed://copernicus-glo30/alpha',
    ST_MakeEnvelope(107.6048, -6.9162, 107.6076, -6.9134, 4326),
    '{
      "ncols": 7, "nrows": 7,
      "xllCorner": 107.6048, "yllCorner": -6.9162,
      "cellSizeX": 0.0004, "cellSizeY": 0.0004,
      "srid": 4326, "noData": -9999.0,
      "values": [
        [782,780,779,777,776,775,774],
        [779,777,776,774,773,772,771],
        [776,774,773,771,770,769,768],
        [773,771,770,768,767,766,765],
        [770,768,767,765,764,763,762],
        [767,765,764,762,761,760,760],
        [764,762,761,760,760,760,760]
      ]
    }'::jsonb,
    'active',
    '{"note":"seeded synthetic West Java highland DEM"}'::jsonb,
    'b0000000-0000-0000-0000-000000000001'
),
(
    '9a000000-0000-0000-0000-000000000002',
    'c0000000-0000-0000-0000-000000000002',
    'DEM-BRAVO-DEMNAS',
    'Bravo Lowland DEM (DEMNAS)',
    'dem',
    'demnas_id',
    'ascii_grid',
    4326,
    'EGM2008',
    25.000,
    22.000,
    26.000,
    'seed://demnas/bravo',
    ST_MakeEnvelope(113.9188, -2.2116, 113.9216, -2.2088, 4326),
    '{
      "ncols": 7, "nrows": 7,
      "xllCorner": 113.9188, "yllCorner": -2.2116,
      "cellSizeX": 0.0004, "cellSizeY": 0.0004,
      "srid": 4326, "noData": -9999.0,
      "values": [
        [26,26,25,25,25,24,24],
        [25,25,25,24,24,24,23],
        [25,25,24,24,23,23,23],
        [24,24,24,23,23,23,22],
        [24,24,23,23,22,22,22],
        [23,23,23,22,22,22,22],
        [23,22,22,22,22,22,22]
      ]
    }'::jsonb,
    'active',
    '{"note":"seeded synthetic Central Kalimantan lowland DEM"}'::jsonb,
    'b0000000-0000-0000-0000-000000000001'
)
on conflict (id) do nothing;

-- Completed baseline processing runs
insert into spatial_processing_runs (
    id, farm_id, pipeline_key, pipeline_version, source_dataset_id, status,
    attempt_count, max_attempts, idempotency_key, config_json, result_summary,
    requested_by, started_at, finished_at
) values
(
    '9b000000-0000-0000-0000-000000000001',
    'c0000000-0000-0000-0000-000000000001',
    'terrain_zonal_v1', '1.0.0', '9a000000-0000-0000-0000-000000000001', 'completed',
    1, 3, 'seed-terrain-alpha-v1',
    '{"datasetCode":"DEM-ALPHA-GLO30"}'::jsonb,
    '{"zonesAnalyzed":3,"datasetCode":"DEM-ALPHA-GLO30"}'::jsonb,
    'b0000000-0000-0000-0000-000000000001',
    '2026-01-02 00:00:00+07', '2026-01-02 00:00:02+07'
),
(
    '9b000000-0000-0000-0000-000000000002',
    'c0000000-0000-0000-0000-000000000002',
    'terrain_zonal_v1', '1.0.0', '9a000000-0000-0000-0000-000000000002', 'completed',
    1, 3, 'seed-terrain-bravo-v1',
    '{"datasetCode":"DEM-BRAVO-DEMNAS"}'::jsonb,
    '{"zonesAnalyzed":1,"datasetCode":"DEM-BRAVO-DEMNAS"}'::jsonb,
    'b0000000-0000-0000-0000-000000000001',
    '2026-01-02 00:00:00+07', '2026-01-02 00:00:02+07'
)
on conflict (id) do nothing;

-- Baseline zonal terrain stats linked to current zone spatial_feature_versions
insert into zone_terrain_stats (
    id, farm_id, run_id, terrain_dataset_id, zone_id, spatial_feature_version_id, is_current,
    elevation_min_m, elevation_max_m, elevation_mean_m, elevation_relief_m,
    slope_mean_deg, slope_max_deg, slope_mean_pct, slope_class,
    aspect_mean_deg, aspect_cardinal, twi_mean, twi_max, flow_accumulation_max,
    drainage_class, runoff_risk_class, sample_count, sampling_method
) values
    ('9c000000-0000-0000-0000-000000000001', 'c0000000-0000-0000-0000-000000000001', '9b000000-0000-0000-0000-000000000001', '9a000000-0000-0000-0000-000000000001', 'e0000000-0000-0000-0000-000000000001', '96000000-0000-0000-0000-000000000004', true, 769.2, 771.8, 770.5, 2.6, 3.8, 4.4, 6.6, 'gentle',   148.0, 'SE', 7.1, 7.6, 3920.0, 'moderately_drained', 'moderate', 2, 'zonal_cells'),
    ('9c000000-0000-0000-0000-000000000002', 'c0000000-0000-0000-0000-000000000001', '9b000000-0000-0000-0000-000000000001', '9a000000-0000-0000-0000-000000000001', 'e0000000-0000-0000-0000-000000000002', '96000000-0000-0000-0000-000000000005', true, 765.4, 768.6, 767.0, 3.2, 4.2, 4.9, 7.3, 'gentle',   145.0, 'SE', 8.4, 9.1, 7840.0, 'moderately_drained', 'moderate', 3, 'zonal_cells'),
    ('9c000000-0000-0000-0000-000000000003', 'c0000000-0000-0000-0000-000000000001', '9b000000-0000-0000-0000-000000000001', '9a000000-0000-0000-0000-000000000001', 'e0000000-0000-0000-0000-000000000003', '96000000-0000-0000-0000-000000000006', true, 764.1, 766.2, 765.1, 2.1, 3.5, 4.0, 6.1, 'gentle',   150.0, 'SE', 8.9, 9.5, 9800.0, 'imperfectly_drained','moderate', 1, 'centroid_bilinear'),
    ('9c000000-0000-0000-0000-000000000004', 'c0000000-0000-0000-0000-000000000002', '9b000000-0000-0000-0000-000000000002', '9a000000-0000-0000-0000-000000000002', 'e0000000-0000-0000-0000-000000000004', '96000000-0000-0000-0000-000000000012', true,  22.2,  24.1,  23.1, 1.9, 1.2, 1.7, 2.1, 'flat',     135.0, 'SE',10.6,11.2,13720.0, 'waterlogging_prone', 'moderate', 3, 'zonal_cells')
on conflict (id) do nothing;
