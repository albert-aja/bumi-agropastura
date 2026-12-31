-- Pregnancy checks on recorded matings, and the mother-care traits of a species profile.
-- A check is a fact: a wrong one is followed by a newer one. The latest checked_on, then created_at, wins.
alter table lvs_matings
    add constraint uq_lvs_matings_id_farm unique (id, farm_id);

create table lvs_pregnancy_checks (
    id          uuid primary key default gen_random_uuid(),
    farm_id     uuid not null references farms(id),
    mating_id   uuid not null,
    checked_on  date not null,
    result      text not null check (result in ('pregnant', 'not_pregnant', 'unsure')),
    method      text not null check (method in ('palpation', 'ultrasound', 'observation', 'other')),
    note        text check (length(note) <= 300),
    recorded_by uuid not null,
    created_at  timestamptz not null default clock_timestamp(),
    foreign key (mating_id, farm_id) references lvs_matings(id, farm_id)
);
create index ix_lvs_pregnancy_checks_mating
    on lvs_pregnancy_checks (farm_id, mating_id, checked_on desc, created_at desc);

create trigger trg_lvs_pregnancy_checks_append_only
    before update or delete on lvs_pregnancy_checks
    for each row execute function forbid_mutation();

alter table lvs_pregnancy_checks enable row level security;
create policy lvs_pregnancy_checks_sel on lvs_pregnancy_checks
    for select using (auth_has_farm_role_or_specialist(farm_id, 'field_operator', array['vet'], 'livestock'));
-- Only supervisors and vets record a check; field operators read them.
create policy lvs_pregnancy_checks_api_ins on lvs_pregnancy_checks
    for insert to bumi_api
    with check (auth_has_farm_role_or_specialist(farm_id, 'supervisor', array['vet'], 'livestock'));
grant select on lvs_pregnancy_checks to authenticated;

-- A vet reads the matings a check belongs to.
create policy lvs_matings_spec_sel on lvs_matings
    for select using (auth_is_farm_specialist(farm_id, 'vet', 'livestock'));
create policy lvs_mating_birth_links_spec_sel on lvs_mating_birth_links
    for select using (auth_is_farm_specialist(farm_id, 'vet', 'livestock'));

-- ...and the species profile assigned to the mother's herd.
create policy herd_profile_assignments_spec_sel on herd_profile_assignments
    for select using (auth_is_farm_specialist(farm_id, 'vet', 'livestock'));

-- Mother-care traits, in days. Null means unknown: the matching state, badge or cue is not shown.
alter table species_profile_versions
    add column dry_off_days_before_due int check (dry_off_days_before_due > 0),
    add column lactation_days int check (lactation_days > 0),
    add column rebreed_after_days int check (rebreed_after_days > 0);

-- New global versions with every mother-care trait empty, until an expert supplies the values.
with latest as (
    select distinct on (v.species_profile_id) v.*
      from species_profiles sp
      join species_profile_versions v on v.species_profile_id = sp.id
     where sp.organization_id is null
       and sp.code in ('CATTLE', 'CATTLE_BEEF', 'CATTLE_DAIRY', 'GOAT')
     order by v.species_profile_id, v.version desc
)
insert into species_profile_versions (
    species_profile_id, version, params, notes,
    tracking_mode, tracking_unit, uses_feed, feed_mode, harvest_mode,
    output_types, allowed_event_types, enabled_calc_modules,
    gestation_days, oestrous_cycle_days,
    weaning_age_days, dry_off_days_before_due, lactation_days, rebreed_after_days
)
select species_profile_id, version + 1, params, 'PLACEHOLDER pending veterinary/husbandry review',
       tracking_mode, tracking_unit, uses_feed, feed_mode, harvest_mode,
       output_types, allowed_event_types, enabled_calc_modules,
       gestation_days, oestrous_cycle_days,
       null, null, null, null
  from latest;

call public.apply_api_policies();
