-- Wave 2, PR 5: Breeding & Palm Age Traits in Versioned Profiles
-- Never UPDATE or DELETE existing *_profile_versions rows (forbid_mutation()).
-- Adds nullable columns and appends new global version rows marked PLACEHOLDER.

-- ---------------------------------------------------------------------
-- 1. Livestock breeding traits on species_profile_versions
-- ---------------------------------------------------------------------
alter table species_profile_versions
    add column if not exists gestation_days integer
        check (gestation_days is null or gestation_days between 14 and 400),
    add column if not exists oestrous_cycle_days integer
        check (oestrous_cycle_days is null or oestrous_cycle_days between 7 and 60);

-- Append new global version rows copying existing trait columns from the latest version.
with latest as (
    select distinct on (sp.id)
           sp.id as species_profile_id,
           sp.code,
           v.version,
           v.params,
           v.tracking_mode,
           v.tracking_unit,
           v.uses_feed,
           v.feed_mode,
           v.harvest_mode,
           v.output_types,
           v.allowed_event_types,
           v.enabled_calc_modules
      from species_profiles sp
      join species_profile_versions v on v.species_profile_id = sp.id
     where sp.organization_id is null
       and sp.code in ('CATTLE', 'CATTLE_BEEF', 'CATTLE_DAIRY', 'GOAT')
     order by sp.id, v.version desc
)
insert into species_profile_versions (
    species_profile_id, version, params, notes,
    tracking_mode, tracking_unit, uses_feed, feed_mode, harvest_mode,
    output_types, allowed_event_types, enabled_calc_modules,
    gestation_days, oestrous_cycle_days
)
select species_profile_id,
       version + 1,
       params,
       'PLACEHOLDER pending veterinary/husbandry review',
       tracking_mode,
       tracking_unit,
       uses_feed,
       feed_mode,
       harvest_mode,
       output_types,
       allowed_event_types,
       enabled_calc_modules,
       case code
           when 'GOAT' then 150
           else 283
       end as gestation_days,
       21 as oestrous_cycle_days
  from latest
on conflict (species_profile_id, version) do nothing;

-- ---------------------------------------------------------------------
-- 2. Oil-palm age bands on crop_profile_versions
-- ---------------------------------------------------------------------
alter table crop_profile_versions
    add column if not exists age_band_rules jsonb
        check (
            age_band_rules is null
            or (
                jsonb_typeof(age_band_rules) = 'object'
                and (age_band_rules ?& array['immature_max_years', 'young_mature_max_years', 'prime_max_years', 'old_max_years'])
                and jsonb_typeof(age_band_rules -> 'immature_max_years') = 'number'
                and jsonb_typeof(age_band_rules -> 'young_mature_max_years') = 'number'
                and jsonb_typeof(age_band_rules -> 'prime_max_years') = 'number'
                and jsonb_typeof(age_band_rules -> 'old_max_years') = 'number'
                and (age_band_rules ->> 'immature_max_years')::numeric > 0
                and trunc((age_band_rules ->> 'immature_max_years')::numeric) = (age_band_rules ->> 'immature_max_years')::numeric
                and trunc((age_band_rules ->> 'young_mature_max_years')::numeric) = (age_band_rules ->> 'young_mature_max_years')::numeric
                and trunc((age_band_rules ->> 'prime_max_years')::numeric) = (age_band_rules ->> 'prime_max_years')::numeric
                and trunc((age_band_rules ->> 'old_max_years')::numeric) = (age_band_rules ->> 'old_max_years')::numeric
                and (age_band_rules ->> 'immature_max_years')::int < (age_band_rules ->> 'young_mature_max_years')::int
                and (age_band_rules ->> 'young_mature_max_years')::int < (age_band_rules ->> 'prime_max_years')::int
                and (age_band_rules ->> 'prime_max_years')::int < (age_band_rules ->> 'old_max_years')::int
            )
        );

with latest_palm as (
    select cp.id as crop_profile_id,
           v.version,
           v.params
      from crop_profiles cp
      join crop_profile_versions v on v.crop_profile_id = cp.id
     where cp.organization_id is null
       and cp.code = 'OIL_PALM'
     order by v.version desc
     limit 1
)
insert into crop_profile_versions (
    crop_profile_id, version, params, notes, age_band_rules
)
select crop_profile_id,
       version + 1,
       params,
       'PLACEHOLDER pending agronomy review',
       '{"immature_max_years":3,"young_mature_max_years":7,"prime_max_years":18,"old_max_years":24}'::jsonb
  from latest_palm
on conflict (crop_profile_id, version) do nothing;
