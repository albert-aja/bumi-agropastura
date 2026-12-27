-- =====================================================================
-- 074_species_traits.sql
-- PR 4: Close cross-org RLS read leak on profile versions, add species
-- traits (Tier 1 seeds only, placeholder pending vet/husbandry review),
-- and keep all old v1 rows untouched.
-- =====================================================================

-- 1. Close cross-organization read leak on *_profile_versions
drop policy if exists crop_v_read on crop_profile_versions;
drop policy if exists soil_v_read on soil_profile_versions;
drop policy if exists spec_v_read on species_profile_versions;

create policy crop_v_read on crop_profile_versions for select to authenticated
    using (exists (
        select 1 from crop_profiles p
         where p.id = crop_profile_id
           and (p.organization_id is null or auth_has_org_role(p.organization_id, 'field_operator'))
    ));

create policy soil_v_read on soil_profile_versions for select to authenticated
    using (exists (
        select 1 from soil_profiles p
         where p.id = soil_profile_id
           and (p.organization_id is null or auth_has_org_role(p.organization_id, 'field_operator'))
    ));

create policy spec_v_read on species_profile_versions for select to authenticated
    using (exists (
        select 1 from species_profiles p
         where p.id = species_profile_id
           and (p.organization_id is null or auth_has_org_role(p.organization_id, 'field_operator'))
    ));

grant select on crop_profiles, crop_profile_versions,
                soil_profiles, soil_profile_versions,
                species_profiles, species_profile_versions to authenticated;

-- 2. Species identity & purpose on species_profiles
alter table species_profiles
    add column species_key text,
    add column purpose text check (purpose is null or purpose in ('meat', 'egg', 'dairy', 'breeder'));

update species_profiles set species_key = 'cattle' where code = 'CATTLE' and species_key is null;
update species_profiles set species_key = 'goat'   where code = 'GOAT'   and species_key is null;

alter table species_profiles
    alter column species_key set not null,
    add constraint ck_species_profiles_species_key check (
        species_key in ('cattle', 'buffalo', 'goat', 'sheep', 'pig', 'poultry', 'fish', 'other')
    );

-- 3. Optional trait columns on species_profile_versions (v1 rows stay null)
-- output_types is locked to ck_livestock_events_product values until future outputs (e.g. honey) land.
alter table species_profile_versions
    add column tracking_mode text check (tracking_mode is null or tracking_mode in ('individual', 'batch_flock', 'colony', 'area_mass')),
    add column tracking_unit text check (tracking_unit is null or tracking_unit in ('head', 'kg', 'colony', 'tray', 'bag', 'line_m', 'unit')),
    add column uses_feed boolean,
    add column feed_mode text check (feed_mode is null or feed_mode in ('dmi_ration', 'fcr_batch', 'substrate_waste', 'none')),
    add column harvest_mode text check (harvest_mode is null or harvest_mode in ('terminal', 'recurring', 'mixed')),
    add column output_types text[] check (output_types is null or output_types <@ array['milk', 'egg', 'wool', 'live_animal']::text[]),
    add column allowed_event_types text[],
    add column enabled_calc_modules text[] check (enabled_calc_modules is null or array_to_string(enabled_calc_modules, ',') not like '%@%'),
    add constraint ck_species_v_no_feed_mode check (uses_feed is distinct from false or feed_mode is null or feed_mode = 'none');

-- 4. Tier 1 global seeds (placeholder pending veterinary/husbandry review)
insert into species_profile_versions (
    species_profile_id, version, params, notes,
    tracking_mode, tracking_unit, uses_feed, feed_mode, harvest_mode, output_types
)
select id, 2, '{"types":["beef","dairy"]}'::jsonb, 'PLACEHOLDER pending veterinary/husbandry review',
       'individual', 'head', true, 'dmi_ration', 'mixed', array['live_animal', 'milk']::text[]
  from species_profiles
 where code = 'CATTLE' and organization_id is null
on conflict (species_profile_id, version) do nothing;

insert into species_profile_versions (
    species_profile_id, version, params, notes,
    tracking_mode, tracking_unit, uses_feed, feed_mode, harvest_mode, output_types
)
select id, 2, '{}'::jsonb, 'PLACEHOLDER pending veterinary/husbandry review',
       'individual', 'head', true, 'dmi_ration', 'mixed', array['live_animal', 'milk']::text[]
  from species_profiles
 where code = 'GOAT' and organization_id is null
on conflict (species_profile_id, version) do nothing;

insert into species_profiles (code, name, category, species_key, purpose) values
    ('CATTLE_BEEF',     'Beef Cattle',     'ruminant', 'cattle',  'meat'),
    ('CATTLE_DAIRY',    'Dairy Cattle',    'ruminant', 'cattle',  'dairy'),
    ('POULTRY_BROILER', 'Broiler Poultry', 'poultry',  'poultry', 'meat'),
    ('POULTRY_LAYER',   'Layer Poultry',   'poultry',  'poultry', 'egg')
on conflict do nothing;

insert into species_profile_versions (
    species_profile_id, version, params, notes,
    tracking_mode, tracking_unit, uses_feed, feed_mode, harvest_mode, output_types
)
select p.id, 1, '{}'::jsonb, 'PLACEHOLDER pending veterinary/husbandry review',
       v.tracking_mode, 'head', true, v.feed_mode, v.harvest_mode, v.output_types
  from (values
      ('CATTLE_BEEF',     'individual',  'dmi_ration', 'terminal',  array['live_animal']::text[]),
      ('CATTLE_DAIRY',    'individual',  'dmi_ration', 'recurring', array['milk']::text[]),
      ('POULTRY_BROILER', 'batch_flock', 'fcr_batch',  'terminal',  array['live_animal']::text[]),
      ('POULTRY_LAYER',   'batch_flock', 'fcr_batch',  'recurring', array['egg']::text[])
  ) as v(code, tracking_mode, feed_mode, harvest_mode, output_types)
  join species_profiles p on p.code = v.code and p.organization_id is null
on conflict (species_profile_id, version) do nothing;
