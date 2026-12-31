-- =====================================================================
-- 128_milestone_date_traits.sql
-- Harvest & milestone date estimates:
--   - Poultry lifecycle traits on species_profile_versions (append-only,
--     PLACEHOLDER pending veterinary/husbandry review)
--   - Optional placed_on and hatch_set_on on animal_groups (stay NULL;
--     never backfilled from created_at)
--   - Optional target_harvest_weight_g on aqua_profile_versions
--     (append-only, PLACEHOLDER pending aquaculture technician review;
--     seeded only for CATFISH, BANDENG, VANNAMEI which have growth bands)
-- Advisory only: zero actuator control, zero mutations of old versions.
-- =====================================================================

-- ---------------------------------------------------------------------
-- 1. Poultry milestone day traits on species_profile_versions
-- ---------------------------------------------------------------------
alter table species_profile_versions
    add column if not exists point_of_lay_days integer
        check (point_of_lay_days is null or point_of_lay_days between 21 and 365),
    add column if not exists peak_lay_days integer
        check (peak_lay_days is null or peak_lay_days between 28 and 500),
    add column if not exists culling_days integer
        check (culling_days is null or culling_days between 21 and 1500),
    add column if not exists incubation_days integer
        check (incubation_days is null or incubation_days between 10 and 60);

alter table species_profile_versions
    drop constraint if exists ck_species_v_lay_order,
    add constraint ck_species_v_lay_order
        check (point_of_lay_days is null or peak_lay_days is null or peak_lay_days > point_of_lay_days),
    drop constraint if exists ck_species_v_peak_cull_order,
    add constraint ck_species_v_peak_cull_order
        check (peak_lay_days is null or culling_days is null or culling_days > peak_lay_days),
    drop constraint if exists ck_species_v_lay_cull_order,
    add constraint ck_species_v_lay_cull_order
        check (point_of_lay_days is null or culling_days is null or culling_days > point_of_lay_days);

-- Append new global version rows for poultry profiles only; non-poultry remain NULL.
with latest_poultry as (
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
           v.enabled_calc_modules,
           v.gestation_days,
           v.oestrous_cycle_days
      from species_profiles sp
      join species_profile_versions v on v.species_profile_id = sp.id
     where sp.organization_id is null
       and sp.code in ('POULTRY_LAYER', 'POULTRY_BROILER', 'POULTRY_KAMPUNG', 'DUCK', 'QUAIL')
     order by sp.id, v.version desc
)
insert into species_profile_versions (
    species_profile_id, version, params, notes,
    tracking_mode, tracking_unit, uses_feed, feed_mode, harvest_mode,
    output_types, allowed_event_types, enabled_calc_modules,
    gestation_days, oestrous_cycle_days,
    point_of_lay_days, peak_lay_days, culling_days, incubation_days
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
       gestation_days,
       oestrous_cycle_days,
       case code
           when 'POULTRY_LAYER'   then 126
           when 'POULTRY_BROILER' then null
           when 'POULTRY_KAMPUNG' then 150
           when 'DUCK'            then 150
           when 'QUAIL'           then 42
       end as point_of_lay_days,
       case code
           when 'POULTRY_LAYER'   then 182
           when 'POULTRY_BROILER' then null
           when 'POULTRY_KAMPUNG' then 210
           when 'DUCK'            then 210
           when 'QUAIL'           then 70
       end as peak_lay_days,
       case code
           when 'POULTRY_LAYER'   then 560
           when 'POULTRY_BROILER' then 35
           when 'POULTRY_KAMPUNG' then 540
           when 'DUCK'            then 540
           when 'QUAIL'           then 365
       end as culling_days,
       case code
           when 'POULTRY_LAYER'   then 21
           when 'POULTRY_BROILER' then 21
           when 'POULTRY_KAMPUNG' then 21
           when 'DUCK'            then 28
           when 'QUAIL'           then 17
       end as incubation_days
  from latest_poultry
on conflict (species_profile_id, version) do nothing;

-- ---------------------------------------------------------------------
-- 2. Optional flock placement and hatch-set dates on animal_groups
-- ---------------------------------------------------------------------
alter table animal_groups
    add column if not exists placed_on date,
    add column if not exists hatch_set_on date;

-- ---------------------------------------------------------------------
-- 3. Optional target harvest weight (g) on aqua_profile_versions
-- ---------------------------------------------------------------------
alter table aqua_profile_versions
    add column if not exists target_harvest_weight_g numeric
        check (target_harvest_weight_g is null or target_harvest_weight_g > 0);

-- Append new global version rows ONLY for profiles with seeded aqua.growth bands (080).
-- KERAPU, KAKAP, LOBSTER, Tier 2 finfish, bivalves, and macroalgae stay NULL.
with latest_aqua as (
    select distinct on (ap.id)
           ap.id as aqua_profile_id,
           ap.code,
           v.version_no,
           v.temp_min_c,
           v.temp_max_c,
           v.do_min_mg_l,
           v.ph_min,
           v.ph_max,
           v.salinity_min_psu,
           v.salinity_max_psu,
           v.nh3_max_mg_l,
           v.stocking_unit,
           v.max_stocking_density,
           v.target_fcr,
           v.expected_moisture_loss_pct
      from aqua_profiles ap
      join aqua_profile_versions v on v.aqua_profile_id = ap.id
     where ap.organization_id is null
       and ap.code in ('CATFISH', 'BANDENG', 'VANNAMEI')
     order by ap.id, v.version_no desc
)
insert into aqua_profile_versions (
    aqua_profile_id, version_no, effective_from,
    temp_min_c, temp_max_c, do_min_mg_l, ph_min, ph_max,
    salinity_min_psu, salinity_max_psu, nh3_max_mg_l,
    stocking_unit, max_stocking_density, target_fcr, expected_moisture_loss_pct,
    target_harvest_weight_g, notes
)
select aqua_profile_id,
       version_no + 1,
       date '2020-01-02',
       temp_min_c,
       temp_max_c,
       do_min_mg_l,
       ph_min,
       ph_max,
       salinity_min_psu,
       salinity_max_psu,
       nh3_max_mg_l,
       stocking_unit,
       max_stocking_density,
       target_fcr,
       expected_moisture_loss_pct,
       case code
           when 'CATFISH'  then 125
           when 'BANDENG'  then 250
           when 'VANNAMEI' then 20
       end as target_harvest_weight_g,
       'PLACEHOLDER pending aquaculture technician review'
  from latest_aqua
on conflict (aqua_profile_id, version_no) do nothing;

-- Refresh bumi_api policies/grants.
call public.apply_api_policies();
