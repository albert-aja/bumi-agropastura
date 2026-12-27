do $$ begin
    if coalesce(current_setting('bumi.allow_demo_seed', true), '') <> 'on' then
        raise exception 'demo data refused: set bumi.allow_demo_seed = on, only on a development database';
    end if;
end $$;

-- 006_gis_satellite_seed.sql: Repeatable LOCAL DEV Copernicus Sentinel-2 L2A seed.
-- Demonstrates historical comparison AND cloud-masked missingness (cloudy != stressed).
--   Farm ALPHA: 2026-02-15 (clear), 2026-02-25 (heavy cloud -> NULL indices on 2 zones), 2026-03-01 (clear growth)
--   Farm BRAVO: 2026-02-20 (clear), 2026-03-02 (partial cloud)

-- 1. Satellite observations (scenes)
insert into satellite_observations (
    id, farm_id, scene_id, satellite, product_level, observation_date, acquired_at,
    cloud_cover_pct, resolution_m, stac_item_url, source_uri, footprint_geom,
    band_samples_json, processing_status, metadata, created_by
) values
(
    '9d000000-0000-0000-0000-000000000001', 'c0000000-0000-0000-0000-000000000001',
    'S2A_MSIL2A_20260215_T48MYT_ALPHA', 'sentinel_2a', 'L2A', '2026-02-15', '2026-02-15 03:10:00+00',
    8.2, 10.0, 'seed://stac/S2A_20260215_ALPHA', 'seed://sentinel2/alpha/2026-02-15',
    ST_MakeEnvelope(107.600, -6.920, 107.612, -6.910, 4326),
    '{"Z-CORN-01":[{"b02":0.04,"b03":0.07,"b04":0.08,"b08":0.30,"scl":4},{"b02":0.04,"b03":0.07,"b04":0.07,"b08":0.31,"scl":4}],
      "Z-NAPIER-01":[{"b02":0.03,"b03":0.08,"b04":0.05,"b08":0.38,"scl":4}],
      "Z-CORN-02":[{"b02":0.04,"b03":0.06,"b04":0.06,"b08":0.34,"scl":4}]}'::jsonb,
    'processed', '{"tile":"T48MYT","sensor":"MSI"}'::jsonb, 'b0000000-0000-0000-0000-000000000001'
),
(
    '9d000000-0000-0000-0000-000000000002', 'c0000000-0000-0000-0000-000000000001',
    'S2B_MSIL2A_20260225_T48MYT_ALPHA', 'sentinel_2b', 'L2A', '2026-02-25', '2026-02-25 03:10:00+00',
    78.5, 10.0, 'seed://stac/S2B_20260225_ALPHA', 'seed://sentinel2/alpha/2026-02-25',
    ST_MakeEnvelope(107.600, -6.920, 107.612, -6.910, 4326),
    '{"Z-CORN-01":[{"b02":0.04,"b03":0.07,"b04":0.06,"b08":0.35,"scl":4},{"b02":0.50,"b03":0.52,"b04":0.55,"b08":0.58,"scl":9}],
      "Z-NAPIER-01":[{"b02":0.60,"b03":0.62,"b04":0.61,"b08":0.63,"scl":9}],
      "Z-CORN-02":[{"b02":0.55,"b03":0.56,"b04":0.57,"b08":0.58,"scl":8}]}'::jsonb,
    'processed', '{"tile":"T48MYT","sensor":"MSI","note":"monsoon cloud pass"}'::jsonb, 'b0000000-0000-0000-0000-000000000001'
),
(
    '9d000000-0000-0000-0000-000000000003', 'c0000000-0000-0000-0000-000000000001',
    'S2A_MSIL2A_20260301_T48MYT_ALPHA', 'sentinel_2a', 'L2A', '2026-03-01', '2026-03-01 03:10:00+00',
    11.0, 10.0, 'seed://stac/S2A_20260301_ALPHA', 'seed://sentinel2/alpha/2026-03-01',
    ST_MakeEnvelope(107.600, -6.920, 107.612, -6.910, 4326),
    '{"Z-CORN-01":[{"b02":0.03,"b03":0.07,"b04":0.05,"b08":0.40,"scl":4},{"b02":0.03,"b03":0.08,"b04":0.05,"b08":0.42,"scl":4}],
      "Z-NAPIER-01":[{"b02":0.03,"b03":0.08,"b04":0.04,"b08":0.44,"scl":4}],
      "Z-CORN-02":[{"b02":0.05,"b03":0.08,"b04":0.07,"b08":0.28,"scl":4}]}'::jsonb,
    'processed', '{"tile":"T48MYT","sensor":"MSI"}'::jsonb, 'b0000000-0000-0000-0000-000000000001'
),
(
    '9d000000-0000-0000-0000-000000000004', 'c0000000-0000-0000-0000-000000000002',
    'S2A_MSIL2A_20260220_T49MHT_BRAVO', 'sentinel_2a', 'L2A', '2026-02-20', '2026-02-20 02:45:00+00',
    14.0, 10.0, 'seed://stac/S2A_20260220_BRAVO', 'seed://sentinel2/bravo/2026-02-20',
    ST_MakeEnvelope(113.914, -2.216, 113.926, -2.204, 4326),
    '{"Z-PALM-01":[{"b02":0.03,"b03":0.06,"b04":0.04,"b08":0.42,"scl":4}]}'::jsonb,
    'processed', '{"tile":"T49MHT","sensor":"MSI"}'::jsonb, 'b0000000-0000-0000-0000-000000000001'
),
(
    '9d000000-0000-0000-0000-000000000005', 'c0000000-0000-0000-0000-000000000002',
    'S2B_MSIL2A_20260302_T49MHT_BRAVO', 'sentinel_2b', 'L2A', '2026-03-02', '2026-03-02 02:45:00+00',
    42.0, 10.0, 'seed://stac/S2B_20260302_BRAVO', 'seed://sentinel2/bravo/2026-03-02',
    ST_MakeEnvelope(113.914, -2.216, 113.926, -2.204, 4326),
    '{"Z-PALM-01":[{"b02":0.03,"b03":0.06,"b04":0.04,"b08":0.44,"scl":4},{"b02":0.50,"b03":0.52,"b04":0.55,"b08":0.57,"scl":9}]}'::jsonb,
    'processed', '{"tile":"T49MHT","sensor":"MSI"}'::jsonb, 'b0000000-0000-0000-0000-000000000001'
)
on conflict (id) do nothing;

-- 2. Completed processing runs
insert into spatial_processing_runs (
    id, farm_id, pipeline_key, pipeline_version, source_dataset_id, status,
    attempt_count, max_attempts, idempotency_key, config_json, result_summary,
    requested_by, started_at, finished_at
) values
    ('9e000000-0000-0000-0000-000000000001', 'c0000000-0000-0000-0000-000000000001', 'sentinel2_indices_v1', '1.0.0', '9d000000-0000-0000-0000-000000000001', 'completed', 1, 3, 'seed-sat-alpha-20260215', '{"sceneId":"S2A_MSIL2A_20260215_T48MYT_ALPHA"}'::jsonb, '{"zonesProcessed":3,"validZones":3,"cloudyZones":0}'::jsonb, 'b0000000-0000-0000-0000-000000000001', '2026-02-15 04:00:00+00', '2026-02-15 04:00:02+00'),
    ('9e000000-0000-0000-0000-000000000002', 'c0000000-0000-0000-0000-000000000001', 'sentinel2_indices_v1', '1.0.0', '9d000000-0000-0000-0000-000000000002', 'completed', 1, 3, 'seed-sat-alpha-20260225', '{"sceneId":"S2B_MSIL2A_20260225_T48MYT_ALPHA"}'::jsonb, '{"zonesProcessed":3,"validZones":1,"cloudyZones":2}'::jsonb, 'b0000000-0000-0000-0000-000000000001', '2026-02-25 04:00:00+00', '2026-02-25 04:00:02+00'),
    ('9e000000-0000-0000-0000-000000000003', 'c0000000-0000-0000-0000-000000000001', 'sentinel2_indices_v1', '1.0.0', '9d000000-0000-0000-0000-000000000003', 'completed', 1, 3, 'seed-sat-alpha-20260301', '{"sceneId":"S2A_MSIL2A_20260301_T48MYT_ALPHA"}'::jsonb, '{"zonesProcessed":3,"validZones":3,"cloudyZones":0}'::jsonb, 'b0000000-0000-0000-0000-000000000001', '2026-03-01 04:00:00+00', '2026-03-01 04:00:02+00'),
    ('9e000000-0000-0000-0000-000000000004', 'c0000000-0000-0000-0000-000000000002', 'sentinel2_indices_v1', '1.0.0', '9d000000-0000-0000-0000-000000000004', 'completed', 1, 3, 'seed-sat-bravo-20260220', '{"sceneId":"S2A_MSIL2A_20260220_T49MHT_BRAVO"}'::jsonb, '{"zonesProcessed":1,"validZones":1,"cloudyZones":0}'::jsonb, 'b0000000-0000-0000-0000-000000000001', '2026-02-20 04:00:00+00', '2026-02-20 04:00:02+00'),
    ('9e000000-0000-0000-0000-000000000005', 'c0000000-0000-0000-0000-000000000002', 'sentinel2_indices_v1', '1.0.0', '9d000000-0000-0000-0000-000000000005', 'completed', 1, 3, 'seed-sat-bravo-20260302', '{"sceneId":"S2B_MSIL2A_20260302_T49MHT_BRAVO"}'::jsonb, '{"zonesProcessed":1,"validZones":1,"cloudyZones":0}'::jsonb, 'b0000000-0000-0000-0000-000000000001', '2026-03-02 04:00:00+00', '2026-03-02 04:00:02+00')
on conflict (id) do nothing;

-- 3. Derived vegetation index results (NDVI/NDWI/EVI; cloudy_masked rows have NULL indices)
insert into vegetation_index_results (
    id, farm_id, observation_id, run_id, zone_id, spatial_feature_version_id, observation_date, is_latest,
    observation_quality, valid_pixel_ratio, cloud_masked_pct,
    ndvi_mean, ndvi_min, ndvi_max, ndvi_std,
    ndwi_mean, ndwi_min, ndwi_max,
    evi_mean, evi_min, evi_max,
    suggested_f_cover, advisory_note, sample_count
) values
    -- ALPHA 2026-02-15 (clear)
    ('9f000000-0000-0000-0000-000000000001', 'c0000000-0000-0000-0000-000000000001', '9d000000-0000-0000-0000-000000000001', '9e000000-0000-0000-0000-000000000001', 'e0000000-0000-0000-0000-000000000001', '96000000-0000-0000-0000-000000000004', '2026-02-15', true, 'valid', 1.0000, 0.00, 0.6053, 0.5789, 0.6316, 0.0263, -0.6267, -0.6316, -0.6216, 0.3885, 0.3716, 0.4054, 0.6504, 'Advisory canopy reflectance only; not a crop-health diagnosis.', 2),
    ('9f000000-0000-0000-0000-000000000002', 'c0000000-0000-0000-0000-000000000001', '9d000000-0000-0000-0000-000000000001', '9e000000-0000-0000-0000-000000000001', 'e0000000-0000-0000-0000-000000000002', '96000000-0000-0000-0000-000000000005', '2026-02-15', true, 'valid', 1.0000, 0.00, 0.7674, 0.7674, 0.7674, 0.0000, -0.6522, -0.6522, -0.6522, 0.5669, 0.5669, 0.5669, 0.8820, 'Advisory canopy reflectance only; not a crop-health diagnosis.', 1),
    ('9f000000-0000-0000-0000-000000000003', 'c0000000-0000-0000-0000-000000000001', '9d000000-0000-0000-0000-000000000001', '9e000000-0000-0000-0000-000000000001', 'e0000000-0000-0000-0000-000000000003', '96000000-0000-0000-0000-000000000006', '2026-02-15', true, 'valid', 1.0000, 0.00, 0.7000, 0.7000, 0.7000, 0.0000, -0.7000, -0.7000, -0.7000, 0.5000, 0.5000, 0.5000, 0.7857, 'Advisory canopy reflectance only; not a crop-health diagnosis.', 1),
    -- ALPHA 2026-02-25 (heavy cloud: Z-CORN-01 partial, Z-NAPIER-01 & Z-CORN-02 cloudy_masked w/ NULLs!)
    ('9f000000-0000-0000-0000-000000000004', 'c0000000-0000-0000-0000-000000000001', '9d000000-0000-0000-0000-000000000002', '9e000000-0000-0000-0000-000000000002', 'e0000000-0000-0000-0000-000000000001', '96000000-0000-0000-0000-000000000004', '2026-02-25', true, 'partial_cloud', 0.5000, 50.00, 0.7073, 0.7073, 0.7073, 0.0000, -0.6667, -0.6667, -0.6667, 0.5142, 0.5142, 0.5142, 0.7961, 'Partial cloud cover masked; interpret cautiously.', 1),
    ('9f000000-0000-0000-0000-000000000005', 'c0000000-0000-0000-0000-000000000001', '9d000000-0000-0000-0000-000000000002', '9e000000-0000-0000-0000-000000000002', 'e0000000-0000-0000-0000-000000000002', '96000000-0000-0000-0000-000000000005', '2026-02-25', true, 'cloudy_masked', 0.0000, 100.00, null, null, null, null, null, null, null, null, null, null, null, 'Observation unavailable due to cloud cover (SCL mask).', 0),
    ('9f000000-0000-0000-0000-000000000006', 'c0000000-0000-0000-0000-000000000001', '9d000000-0000-0000-0000-000000000002', '9e000000-0000-0000-0000-000000000002', 'e0000000-0000-0000-0000-000000000003', '96000000-0000-0000-0000-000000000006', '2026-02-25', true, 'cloudy_masked', 0.0000, 100.00, null, null, null, null, null, null, null, null, null, null, null, 'Observation unavailable due to cloud cover (SCL mask).', 0),
    -- ALPHA 2026-03-01 (clear growth on Z-CORN-01 & Z-NAPIER-01; decline on harvest_ready Z-CORN-02)
    ('9f000000-0000-0000-0000-000000000007', 'c0000000-0000-0000-0000-000000000001', '9d000000-0000-0000-0000-000000000003', '9e000000-0000-0000-0000-000000000003', 'e0000000-0000-0000-0000-000000000001', '96000000-0000-0000-0000-000000000004', '2026-03-01', true, 'valid', 1.0000, 0.00, 0.7824, 0.7778, 0.7872, 0.0047, -0.6929, -0.7021, -0.6800, 0.6061, 0.5932, 0.6189, 0.9034, 'Advisory canopy reflectance only; not a crop-health diagnosis.', 2),
    ('9f000000-0000-0000-0000-000000000008', 'c0000000-0000-0000-0000-000000000001', '9d000000-0000-0000-0000-000000000003', '9e000000-0000-0000-0000-000000000003', 'e0000000-0000-0000-0000-000000000002', '96000000-0000-0000-0000-000000000005', '2026-03-01', true, 'valid', 1.0000, 0.00, 0.8333, 0.8333, 0.8333, 0.0000, -0.6923, -0.6923, -0.6923, 0.6873, 0.6873, 0.6873, 0.9761, 'Advisory canopy reflectance only; not a crop-health diagnosis.', 1),
    ('9f000000-0000-0000-0000-000000000009', 'c0000000-0000-0000-0000-000000000001', '9d000000-0000-0000-0000-000000000003', '9e000000-0000-0000-0000-000000000003', 'e0000000-0000-0000-0000-000000000003', '96000000-0000-0000-0000-000000000006', '2026-03-01', true, 'valid', 1.0000, 0.00, 0.6000, 0.6000, 0.6000, 0.0000, -0.5556, -0.5556, -0.5556, 0.3962, 0.3962, 0.3962, 0.6429, 'Advisory canopy reflectance only; not a crop-health diagnosis.', 1),
    -- BRAVO 2026-02-20 & 2026-03-02
    ('9f000000-0000-0000-0000-000000000010', 'c0000000-0000-0000-0000-000000000002', '9d000000-0000-0000-0000-000000000004', '9e000000-0000-0000-0000-000000000004', 'e0000000-0000-0000-0000-000000000004', '96000000-0000-0000-0000-000000000012', '2026-02-20', true, 'valid', 1.0000, 0.00, 0.8261, 0.8261, 0.8261, 0.0000, -0.7500, -0.7500, -0.7500, 0.6620, 0.6620, 0.6620, 0.9659, 'Advisory canopy reflectance only; not a crop-health diagnosis.', 1),
    ('9f000000-0000-0000-0000-000000000011', 'c0000000-0000-0000-0000-000000000002', '9d000000-0000-0000-0000-000000000005', '9e000000-0000-0000-0000-000000000005', 'e0000000-0000-0000-0000-000000000004', '96000000-0000-0000-0000-000000000012', '2026-03-02', true, 'partial_cloud', 0.5000, 50.00, 0.8333, 0.8333, 0.8333, 0.0000, -0.7600, -0.7600, -0.7600, 0.6873, 0.6873, 0.6873, 0.9761, 'Partial cloud cover masked; interpret cautiously.', 1)
on conflict (id) do nothing;
