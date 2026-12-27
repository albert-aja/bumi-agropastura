do $$ begin
    if coalesce(current_setting('bumi.allow_demo_seed', true), '') <> 'on' then
        raise exception 'demo data refused: set bumi.allow_demo_seed = on, only on a development database';
    end if;
end $$;

-- =====================================================================
-- 007_h1_foundation_seed.sql
-- Repeatable LOCAL DEV seed: universal plant systems (gardens, orchards,
-- hydroponics) and growing medium profiles.
-- =====================================================================

-- Global template crop profiles (organization_id = null)
insert into crop_profiles (id, code, name, category, organization_id) values
    ('00000000-0000-0000-0009-000000000101', 'TOMATO_GARDEN', 'Garden Tomato',    'vegetable',        null),
    ('00000000-0000-0000-0009-000000000102', 'MANGO_ORCHARD', 'Orchard Mango',    'fruit_orchard',    null),
    ('00000000-0000-0000-0009-000000000103', 'LETTUCE_NFT',   'Lettuce (NFT)',    'hydroponic_leafy', null)
on conflict do nothing;

insert into crop_profile_versions (id, crop_profile_id, version, params, notes)
select '00000000-0000-0000-0009-000000000201', id, 1,
       '{"stages":{"initial":{"kc":0.60,"root_depth_m":0.30},"mid":{"kc":1.15,"root_depth_m":0.70},"late":{"kc":0.80,"root_depth_m":0.70}},"depletion_fraction":0.40}'::jsonb,
       'H1 dev seed: garden tomato'
  from crop_profiles where code = 'TOMATO_GARDEN' and organization_id is null
on conflict (crop_profile_id, version) do nothing;

insert into crop_profile_versions (id, crop_profile_id, version, params, notes)
select '00000000-0000-0000-0009-000000000202', id, 1,
       '{"stages":{"vegetative":{"kc":0.75,"root_depth_m":1.20},"flowering":{"kc":0.95,"root_depth_m":1.50},"fruiting":{"kc":1.05,"root_depth_m":1.50}},"depletion_fraction":0.50}'::jsonb,
       'H1 dev seed: orchard mango'
  from crop_profiles where code = 'MANGO_ORCHARD' and organization_id is null
on conflict (crop_profile_id, version) do nothing;

insert into crop_profile_versions (id, crop_profile_id, version, params, notes)
select '00000000-0000-0000-0009-000000000203', id, 1,
       '{"stages":{"seedling":{"ec_target_ms_cm":1.0},"vegetative":{"ec_target_ms_cm":1.4},"harvest":{"ec_target_ms_cm":1.6}},"ph_min":5.5,"ph_max":6.5,"system":"nft"}'::jsonb,
       'H1 dev seed: hydroponic leafy lettuce'
  from crop_profiles where code = 'LETTUCE_NFT' and organization_id is null
on conflict (crop_profile_id, version) do nothing;

-- Global growing medium profiles
insert into growing_medium_profiles (id, organization_id, code, name, medium_kind) values
    ('00000000-0000-0000-0009-000000000301', null, 'NFT_SOLUTION', 'NFT Nutrient Solution', 'nft_solution'),
    ('00000000-0000-0000-0009-000000000302', null, 'COCO_COIR',    'Buffered Coco Coir',    'coco_coir')
on conflict do nothing;

insert into growing_medium_profile_versions (id, growing_medium_profile_id, version, params, notes)
select '00000000-0000-0000-0009-000000000401', id, 1,
       '{"ec_target_ms_cm":1.4,"ph_min":5.5,"ph_max":6.5,"do_min_mg_l":5.0,"solution_temp_max_c":26}'::jsonb,
       'H1 dev seed: NFT solution baseline'
  from growing_medium_profiles where code = 'NFT_SOLUTION' and organization_id is null
on conflict (growing_medium_profile_id, version) do nothing;

insert into growing_medium_profile_versions (id, growing_medium_profile_id, version, params, notes)
select '00000000-0000-0000-0009-000000000402', id, 1,
       '{"ec_target_ms_cm":2.0,"ph_min":5.6,"ph_max":6.3,"water_holding_pct":65}'::jsonb,
       'H1 dev seed: buffered coco coir substrate'
  from growing_medium_profiles where code = 'COCO_COIR' and organization_id is null
on conflict (growing_medium_profile_id, version) do nothing;
