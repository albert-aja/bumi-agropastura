-- =====================================================================
-- 105_tier2_biological_catalog_part2.sql
-- Domain follow-up #4A: remaining approved Tier 2 biological catalog profiles.
--   * 15 crop profiles (10 fruits/spices + 5 hydroponic leafy greens)
--   * 2 colony-tracked bee species profiles (honey + beeswax outputs)
--   * 3 aquaculture profiles (2 eel, 1 oyster) with ALL limits NULL
-- Every seeded global *_profile_versions row carries PLACEHOLDER notes.
-- Never seeds Luwak, Crocodile, field Wheat, or bioconversion substrates (#4B).
-- Never UPDATEs or DELETEs *_profile_versions rows (forbid_mutation()).
-- =====================================================================

-- ---------------------------------------------------------------------
-- 1. Constraint widenings for Bees (all existing values preserved)
-- ---------------------------------------------------------------------

-- 1a. animal_groups.species gains 'bee'
do $$
declare
    c record;
begin
    for c in
        select conname
          from pg_constraint
         where conrelid = 'animal_groups'::regclass
           and contype = 'c'
           and pg_get_constraintdef(oid) like '%species%'
           and pg_get_constraintdef(oid) like '%cattle%'
    loop
        execute format('alter table animal_groups drop constraint %I', c.conname);
    end loop;
end $$;

alter table animal_groups
    add constraint ck_animal_groups_species
    check (species in ('cattle', 'buffalo', 'goat', 'sheep', 'pig', 'poultry', 'fish', 'bee', 'other'));

-- 1b. species_profiles.species_key gains 'bee'
alter table species_profiles drop constraint if exists ck_species_profiles_species_key;
alter table species_profiles
    add constraint ck_species_profiles_species_key check (
        species_key in ('cattle', 'buffalo', 'goat', 'sheep', 'pig', 'poultry', 'fish', 'bee', 'other')
    );

-- 1c. species_profiles.purpose gains 'honey'
do $$
declare
    c record;
begin
    for c in
        select conname
          from pg_constraint
         where conrelid = 'species_profiles'::regclass
           and contype = 'c'
           and pg_get_constraintdef(oid) like '%purpose%'
    loop
        execute format('alter table species_profiles drop constraint %I', c.conname);
    end loop;
end $$;

alter table species_profiles
    add constraint ck_species_profiles_purpose
    check (purpose is null or purpose in ('meat', 'egg', 'dairy', 'breeder', 'honey'));

-- 1d. livestock_events.product gains 'honey' and 'beeswax'
do $$
declare
    c record;
begin
    for c in
        select conname
          from pg_constraint
         where conrelid = 'livestock_events'::regclass
           and contype = 'c'
           and pg_get_constraintdef(oid) like '%product%'
           and pg_get_constraintdef(oid) like '%live_animal%'
    loop
        execute format('alter table livestock_events drop constraint %I', c.conname);
    end loop;
end $$;

alter table livestock_events
    add constraint ck_livestock_events_product
    check (product in ('milk', 'egg', 'wool', 'honey', 'beeswax', 'live_animal'));

-- 1e. species_profile_versions.output_types gains 'honey' and 'beeswax'
do $$
declare
    c record;
begin
    for c in
        select conname
          from pg_constraint
         where conrelid = 'species_profile_versions'::regclass
           and contype = 'c'
           and pg_get_constraintdef(oid) like '%output_types%'
           and pg_get_constraintdef(oid) like '%live_animal%'
    loop
        execute format('alter table species_profile_versions drop constraint %I', c.conname);
    end loop;
end $$;

alter table species_profile_versions
    add constraint ck_species_v_output_types
    check (output_types is null
           or output_types <@ array['milk', 'egg', 'wool', 'honey', 'beeswax', 'live_animal']::text[]);

-- tracking_mode 'colony', tracking_unit 'colony', feed_mode 'none' and uses_feed = false
-- are already permitted by 074 (ck_species_v_no_feed_mode); no widening needed.

-- ---------------------------------------------------------------------
-- 2. Remaining Tier 2 crop_profiles + v1 crop_profile_versions
-- ---------------------------------------------------------------------
insert into crop_profiles (code, name, category) values
    ('CITRUS',       'Citrus (Jeruk)',            'fruit_orchard'),
    ('DURIAN',       'Durian',                    'fruit_orchard'),
    ('AVOCADO',      'Avocado (Alpukat)',         'fruit_orchard'),
    ('PINEAPPLE',    'Pineapple (Nanas)',         'fruit_orchard'),
    ('MANGO',        'Mango (Mangga)',            'fruit_orchard'),
    ('GINGER',       'Ginger (Jahe)',             'herb_spice'),
    ('TURMERIC',     'Turmeric (Kunyit)',         'herb_spice'),
    ('BLACK_PEPPER', 'Black Pepper (Lada Hitam)', 'herb_spice'),
    ('GRAPES',       'Grapes (Anggur)',           'berry_vine'),
    ('STRAWBERRY',   'Strawberry (Stroberi)',     'berry_vine'),
    ('LETTUCE',       'Lettuce (Selada)',         'hydroponic_leafy'),
    ('PAK_CHOI',      'Pak Choi (Pakcoy)',        'hydroponic_leafy'),
    ('KALE',          'Kale',                     'hydroponic_leafy'),
    ('SPINACH_BAYAM', 'Spinach (Bayam)',          'hydroponic_leafy'),
    ('KANGKUNG',      'Water Spinach (Kangkung)', 'hydroponic_leafy')
on conflict do nothing;

insert into crop_profile_versions (crop_profile_id, version, params, notes)
select p.id, 1, v.params::jsonb, 'PLACEHOLDER pending agronomy review'
  from crop_profiles p
  join (values
    ('CITRUS',
     '{"stages":{"mature":{"kc":0.70,"irrigation_cutoff":false}},"heat_threshold_c":38}'),
    ('DURIAN',
     '{"stages":{"mature":{"kc":0.90,"irrigation_cutoff":false}},"heat_threshold_c":37}'),
    ('AVOCADO',
     '{"stages":{"mature":{"kc":0.85,"irrigation_cutoff":false}},"heat_threshold_c":37}'),
    ('PINEAPPLE',
     '{"stages":{"seedling":{"kc":0.30,"irrigation_cutoff":false},"growing":{"kc":0.40,"irrigation_cutoff":false},"harvest_ready":{"kc":0.35,"irrigation_cutoff":true}},"lifecycle":["seedling","growing","harvest_ready"],"heat_threshold_c":38}'),
    ('MANGO',
     '{"stages":{"mature":{"kc":0.80,"irrigation_cutoff":false}},"heat_threshold_c":40}'),
    ('GINGER',
     '{"stages":{"seedling":{"kc":0.50,"irrigation_cutoff":false},"growing":{"kc":1.00,"irrigation_cutoff":false},"harvest_ready":{"kc":0.70,"irrigation_cutoff":true}},"lifecycle":["seedling","growing","harvest_ready"],"heat_threshold_c":35}'),
    ('TURMERIC',
     '{"stages":{"seedling":{"kc":0.50,"irrigation_cutoff":false},"growing":{"kc":1.00,"irrigation_cutoff":false},"harvest_ready":{"kc":0.70,"irrigation_cutoff":true}},"lifecycle":["seedling","growing","harvest_ready"],"heat_threshold_c":36}'),
    ('BLACK_PEPPER',
     '{"stages":{"mature":{"kc":0.90,"irrigation_cutoff":false}},"heat_threshold_c":36}'),
    ('GRAPES',
     '{"stages":{"mature":{"kc":0.75,"irrigation_cutoff":false}},"heat_threshold_c":38}'),
    ('STRAWBERRY',
     '{"stages":{"seedling":{"kc":0.40,"irrigation_cutoff":false},"growing":{"kc":0.85,"irrigation_cutoff":false},"harvest_ready":{"kc":0.75,"irrigation_cutoff":false}},"lifecycle":["seedling","growing","harvest_ready"],"heat_threshold_c":30}'),
    ('LETTUCE',
     '{"stages":{"seedling":{"kc":0.70,"irrigation_cutoff":false},"growing":{"kc":1.00,"irrigation_cutoff":false},"harvest_ready":{"kc":0.95,"irrigation_cutoff":false}},"lifecycle":["seedling","growing","harvest_ready"],"heat_threshold_c":28}'),
    ('PAK_CHOI',
     '{"stages":{"seedling":{"kc":0.70,"irrigation_cutoff":false},"growing":{"kc":1.00,"irrigation_cutoff":false},"harvest_ready":{"kc":0.95,"irrigation_cutoff":false}},"lifecycle":["seedling","growing","harvest_ready"],"heat_threshold_c":30}'),
    ('KALE',
     '{"stages":{"seedling":{"kc":0.70,"irrigation_cutoff":false},"growing":{"kc":1.05,"irrigation_cutoff":false},"harvest_ready":{"kc":0.95,"irrigation_cutoff":false}},"lifecycle":["seedling","growing","harvest_ready"],"heat_threshold_c":30}'),
    ('SPINACH_BAYAM',
     '{"stages":{"seedling":{"kc":0.70,"irrigation_cutoff":false},"growing":{"kc":1.00,"irrigation_cutoff":false},"harvest_ready":{"kc":0.95,"irrigation_cutoff":false}},"lifecycle":["seedling","growing","harvest_ready"],"heat_threshold_c":32}'),
    ('KANGKUNG',
     '{"stages":{"seedling":{"kc":0.70,"irrigation_cutoff":false},"growing":{"kc":1.05,"irrigation_cutoff":false},"harvest_ready":{"kc":1.00,"irrigation_cutoff":false}},"lifecycle":["seedling","growing","harvest_ready"],"heat_threshold_c":36}')
  ) as v(code, params) on v.code = p.code
 where p.code in ('CITRUS', 'DURIAN', 'AVOCADO', 'PINEAPPLE', 'MANGO', 'GINGER', 'TURMERIC',
                  'BLACK_PEPPER', 'GRAPES', 'STRAWBERRY', 'LETTUCE', 'PAK_CHOI', 'KALE',
                  'SPINACH_BAYAM', 'KANGKUNG')
on conflict (crop_profile_id, version) do nothing;

-- ---------------------------------------------------------------------
-- 3. Bee species_profiles + v1 species_profile_versions (colony, no feed)
-- ---------------------------------------------------------------------
insert into species_profiles (code, name, category, species_key, purpose) values
    ('BEE_TRIGONA', 'Stingless Bee (Lebah Kelulut / Trigona)', 'pollinator', 'bee', 'honey'),
    ('BEE_HONEY',   'Honey Bee (Lebah Madu / Apis)',           'pollinator', 'bee', 'honey')
on conflict do nothing;

insert into species_profile_versions (
    species_profile_id, version, params, notes,
    tracking_mode, tracking_unit, uses_feed, feed_mode, harvest_mode, output_types,
    gestation_days, oestrous_cycle_days
)
select p.id, 1, '{}'::jsonb, 'PLACEHOLDER pending apiculture/husbandry review',
       'colony', 'colony', false, 'none', 'recurring', array['honey', 'beeswax']::text[],
       null, null
  from species_profiles p
 where p.organization_id is null
   and p.code in ('BEE_TRIGONA', 'BEE_HONEY')
on conflict (species_profile_id, version) do nothing;

-- ---------------------------------------------------------------------
-- 4. Aquaculture profiles + v1 aqua_profile_versions (ALL limits NULL)
-- ---------------------------------------------------------------------
insert into aqua_profiles (code, name, commodity_group, uses_feed) values
    ('EEL_SIDAT', 'Eel (Sidat)',    'finfish_fresh_brackish', true),
    ('EEL_BELUT', 'Swamp eel (Belut)', 'finfish_fresh_brackish', true),
    ('OYSTER',    'Oyster (Tiram)', 'bivalve',                false)
on conflict do nothing;

-- Water-quality and stocking-density limits remain NULL until an expert confirms them.
insert into aqua_profile_versions (aqua_profile_id, version_no, effective_from, notes)
select p.id, 1, date '1970-01-01', 'PLACEHOLDER pending aquaculture review'
  from aqua_profiles p
 where p.organization_id is null
   and p.code in ('EEL_SIDAT', 'EEL_BELUT', 'OYSTER')
on conflict (aqua_profile_id, version_no) do nothing;

call public.apply_api_policies();
