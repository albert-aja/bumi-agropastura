-- =====================================================================
-- 075_herd_profile_assignments.sql
-- PR 5: Append-only dated herd profile assignments with species/org
-- validation trigger, and widen run_input_refs.ref_type for
-- species_profile_version provenance.
-- =====================================================================

create table herd_profile_assignments (
    id                         uuid primary key default gen_random_uuid(),
    farm_id                    uuid not null references farms(id),
    group_id                   uuid not null references animal_groups(id),
    species_profile_version_id uuid not null references species_profile_versions(id),
    effective_from             date not null,
    created_by                 uuid not null,
    created_at                 timestamptz not null default clock_timestamp()
);

create index ix_herd_profile_assignments_group_date
    on herd_profile_assignments (farm_id, group_id, effective_from desc, created_at desc);

create trigger trg_herd_profile_assignments_append_only
    before update or delete on herd_profile_assignments
    for each row execute function forbid_mutation();

create function guard_herd_profile_assignment() returns trigger language plpgsql as $$
declare
    v_farm_org   uuid;
    v_group_farm uuid;
    v_species    text;
    v_prof_org   uuid;
    v_prof_key   text;
begin
    select organization_id into v_farm_org from farms where id = new.farm_id;
    select farm_id, species into v_group_farm, v_species from animal_groups where id = new.group_id;
    if v_group_farm is distinct from new.farm_id then
        raise exception 'herd does not belong to farm' using errcode = '23514';
    end if;

    select p.organization_id, p.species_key into v_prof_org, v_prof_key
      from species_profile_versions v
      join species_profiles p on p.id = v.species_profile_id
     where v.id = new.species_profile_version_id;
    if v_prof_key is null then
        raise exception 'species profile version not found' using errcode = '23503';
    end if;
    if v_prof_org is not null and v_prof_org is distinct from v_farm_org then
        raise exception 'species profile belongs to another organization' using errcode = '23514';
    end if;
    if v_prof_key is distinct from v_species then
        raise exception 'species profile (%) does not match herd species (%)', v_prof_key, v_species
            using errcode = '23514';
    end if;
    return new;
end $$;

create trigger trg_herd_profile_assignments_validate
    before insert on herd_profile_assignments
    for each row execute function guard_herd_profile_assignment();

-- Widen run_input_refs.ref_type check to allow species_profile_version.
do $$
declare
    def text;
begin
    select pg_get_constraintdef(oid) into strict def from pg_constraint
     where conrelid = 'run_input_refs'::regclass and conname = 'run_input_refs_ref_type_check';
    if def not like '%''species_profile_version''%' then
        alter table run_input_refs drop constraint run_input_refs_ref_type_check;
        execute 'alter table run_input_refs add constraint run_input_refs_ref_type_check '
            || replace(def, 'ARRAY[', 'ARRAY[''species_profile_version''::text, ');
    end if;
end $$;

alter table herd_profile_assignments enable row level security;

create policy herd_profile_assignments_sel on herd_profile_assignments
    for select using (auth_has_farm_role(farm_id, 'field_operator'));

revoke insert, update, delete on herd_profile_assignments from authenticated;
grant select on herd_profile_assignments to authenticated;
