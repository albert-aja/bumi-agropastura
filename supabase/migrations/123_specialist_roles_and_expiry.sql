-- 123_specialist_roles_and_expiry.sql
-- Parallel specialist roles ('vet', 'agronomist') and optional time-limited farm memberships (expires_at).
-- Guardrails:
--   * 4-tier ladder unchanged: field_operator (1) < supervisor (2) < manager (3) < owner (4).
--   * 'vet' and 'agronomist' have role_rank = 0 (non-hierarchical), so generic
--     auth_has_farm_role(farm_id, 'field_operator' | 'supervisor' | 'manager') checks NEVER match them.
--   * organization_memberships.role stays unchanged (4 org ladder roles only).
--   * Any farm_memberships row with revoked_at IS NOT NULL OR expires_at <= now() grants zero access.

-- ---------------------------------------------------------------------
-- 1. Extend farm role CHECK constraints (farm_memberships & org_member_invites)
-- ---------------------------------------------------------------------
alter table public.farm_memberships
    add column if not exists expires_at timestamptz null;

create index if not exists ix_farm_memberships_active
    on public.farm_memberships (farm_id, user_id)
    where revoked_at is null;

do $$
declare
    c record;
begin
    for c in
        select conname
          from pg_constraint
         where conrelid = 'public.farm_memberships'::regclass
           and contype = 'c'
           and pg_get_constraintdef(oid) ilike '%role%'
           and pg_get_constraintdef(oid) not ilike '%scopes%'
    loop
        execute format('alter table public.farm_memberships drop constraint %I', c.conname);
    end loop;

    for c in
        select conname
          from pg_constraint
         where conrelid = 'public.org_member_invites'::regclass
           and contype = 'c'
           and pg_get_constraintdef(oid) ilike '%farm_role%'
    loop
        execute format('alter table public.org_member_invites drop constraint %I', c.conname);
    end loop;
end $$;

alter table public.farm_memberships
    add constraint ck_fm_role
    check (role in ('manager', 'supervisor', 'field_operator', 'vet', 'agronomist'));

alter table public.org_member_invites
    add constraint ck_omi_farm_role
    check (farm_role is null or farm_role in ('manager', 'supervisor', 'field_operator', 'vet', 'agronomist'));

-- ---------------------------------------------------------------------
-- 2. Update RLS helper functions to enforce expires_at & support specialists
-- ---------------------------------------------------------------------
create or replace function public.auth_farm_role_rank(p_farm_id uuid) returns int
language sql stable security definer set search_path = public as $$
    select coalesce(max(r), 0) from (
        select role_rank(m.role) as r
          from farms f
          join organization_memberships m on m.organization_id = f.organization_id
         where f.id = p_farm_id
           and m.user_id = auth.uid()
           and m.revoked_at is null
           and m.role in ('owner', 'manager')
        union all
        select role_rank(fm.role)
          from farm_memberships fm
          join farms f on f.id = fm.farm_id
          join organization_memberships m on m.organization_id = f.organization_id and m.user_id = fm.user_id
         where fm.farm_id = p_farm_id
           and fm.user_id = auth.uid()
           and fm.revoked_at is null
           and (fm.expires_at is null or fm.expires_at > now())
           and m.revoked_at is null
    ) s
$$;

create or replace function public.auth_has_farm_scope(p_farm_id uuid, p_scope text)
returns boolean language sql stable security definer set search_path = public as $$
    select exists (
        select 1
          from farms f
          join organization_memberships m on m.organization_id = f.organization_id
         where f.id = p_farm_id
           and m.user_id = auth.uid()
           and m.revoked_at is null
           and m.role in ('owner', 'manager')
    )
    or exists (
        select 1
          from farm_memberships fm
          join farms f on f.id = fm.farm_id
          join organization_memberships m on m.organization_id = f.organization_id and m.user_id = fm.user_id
         where fm.farm_id = p_farm_id
           and fm.user_id = auth.uid()
           and fm.revoked_at is null
           and (fm.expires_at is null or fm.expires_at > now())
           and m.revoked_at is null
           and ('all' = any(fm.scopes) or p_scope = any(fm.scopes))
    )
$$;

create or replace function public.auth_is_farm_specialist(p_farm_id uuid, p_role text, p_scope text default null)
returns boolean language sql stable security definer set search_path = public as $$
    select exists (
        select 1
          from farm_memberships fm
          join farms f on f.id = fm.farm_id
          join organization_memberships m on m.organization_id = f.organization_id and m.user_id = fm.user_id
         where fm.farm_id = p_farm_id
           and fm.user_id = auth.uid()
           and fm.role = p_role
           and fm.revoked_at is null
           and (fm.expires_at is null or fm.expires_at > now())
           and m.revoked_at is null
           and (p_scope is null or 'all' = any(fm.scopes) or p_scope = any(fm.scopes))
    )
$$;

create or replace function public.auth_has_farm_role_or_specialist(
    p_farm_id uuid,
    p_min_role text,
    p_specialists text[],
    p_scope text default null
) returns boolean language sql stable security definer set search_path = public as $$
    select auth_has_farm_role(p_farm_id, p_min_role)
        or exists (
            select 1
              from farm_memberships fm
              join farms f on f.id = fm.farm_id
              join organization_memberships m on m.organization_id = f.organization_id and m.user_id = fm.user_id
             where fm.farm_id = p_farm_id
               and fm.user_id = auth.uid()
               and fm.role = any(p_specialists)
               and fm.revoked_at is null
               and (fm.expires_at is null or fm.expires_at > now())
               and m.revoked_at is null
               and (p_scope is null or 'all' = any(fm.scopes) or p_scope = any(fm.scopes))
        )
$$;

-- ---------------------------------------------------------------------
-- 3. Explicit RLS policies for vet-owned and agronomist-owned tables
-- ---------------------------------------------------------------------
-- Helper block to drop existing *_sel / *_ins / *_api_* policies on targeted tables before recreating.
do $$
declare
    t text;
    pol record;
begin
    foreach t in array array[
        'vet_visits',
        'lvs_care_cases',
        'lvs_care_case_events',
        'quarantine_holds',
        'lvs_vaccinations',
        'lvs_vaccine_schedules',
        'lvs_vaccine_postponements',
        'lvs_vaccination_animals',
        'soil_tests',
        'pest_scouting_records',
        'crop_observations'
    ] loop
        for pol in
            select policyname
              from pg_policies
             where schemaname = 'public'
               and tablename = t
               and (policyname like '%_api_%' or policyname like t || '_sel' or policyname like t || '_ins')
        loop
            execute format('drop policy if exists %I on public.%I', pol.policyname, t);
        end loop;
    end loop;

    -- Read-only policies for specialist access on supporting tables
    foreach t in array array[
        'lvs_animals',
        'animal_groups',
        'livestock_pens',
        'livestock_events',
        'blocks',
        'zones',
        'hort_cycles',
        'calculation_runs',
        'calculation_results',
        'field_readings'
    ] loop
        for pol in
            select policyname
              from pg_policies
             where schemaname = 'public'
               and tablename = t
               and policyname = t || '_spec_sel'
        loop
            execute format('drop policy if exists %I on public.%I', pol.policyname, t);
        end loop;
    end loop;
end $$;

-- Vet-owned tables (read & write for ladder field_operator+ OR vet with livestock scope)
do $$
declare
    t text;
    cond text := 'auth_has_farm_role_or_specialist(farm_id, ''field_operator'', array[''vet''], ''livestock'')';
begin
    foreach t in array array[
        'vet_visits',
        'lvs_care_cases',
        'lvs_care_case_events',
        'quarantine_holds',
        'lvs_vaccinations',
        'lvs_vaccine_schedules',
        'lvs_vaccine_postponements'
    ] loop
        execute format('create policy %I on public.%I for select using (%s)', t || '_sel', t, cond);
        execute format('create policy %I on public.%I for insert to bumi_api with check (%s)', t || '_api_ins', t, cond);
        execute format('create policy %I on public.%I for update to bumi_api using (%s) with check (%s)', t || '_api_upd', t, cond, cond);
        execute format('create policy %I on public.%I for delete to bumi_api using (%s)', t || '_api_del', t, cond);
    end loop;
end $$;

-- lvs_vaccination_animals: scoped via parent lvs_vaccinations
create policy lvs_vaccination_animals_api_sel on public.lvs_vaccination_animals
    for select to bumi_api
    using (exists (
        select 1 from public.lvs_vaccinations v
         where v.id = lvs_vaccination_animals.vaccination_id
           and auth_has_farm_role_or_specialist(v.farm_id, 'field_operator', array['vet'], 'livestock')
    ));
create policy lvs_vaccination_animals_api_ins on public.lvs_vaccination_animals
    for insert to bumi_api
    with check (exists (
        select 1 from public.lvs_vaccinations v
         where v.id = lvs_vaccination_animals.vaccination_id
           and auth_has_farm_role_or_specialist(v.farm_id, 'field_operator', array['vet'], 'livestock')
    ));
create policy lvs_vaccination_animals_api_upd on public.lvs_vaccination_animals
    for update to bumi_api
    using (exists (
        select 1 from public.lvs_vaccinations v
         where v.id = lvs_vaccination_animals.vaccination_id
           and auth_has_farm_role_or_specialist(v.farm_id, 'field_operator', array['vet'], 'livestock')
    ))
    with check (exists (
        select 1 from public.lvs_vaccinations v
         where v.id = lvs_vaccination_animals.vaccination_id
           and auth_has_farm_role_or_specialist(v.farm_id, 'field_operator', array['vet'], 'livestock')
    ));
create policy lvs_vaccination_animals_api_del on public.lvs_vaccination_animals
    for delete to bumi_api
    using (exists (
        select 1 from public.lvs_vaccinations v
         where v.id = lvs_vaccination_animals.vaccination_id
           and auth_has_farm_role_or_specialist(v.farm_id, 'field_operator', array['vet'], 'livestock')
    ));

-- Vet read-only supporting livestock tables (additive permissive SELECT policies)
do $$
declare
    t text;
begin
    foreach t in array array['lvs_animals', 'animal_groups', 'livestock_pens', 'livestock_events'] loop
        execute format(
            'create policy %I on public.%I for select using (auth_is_farm_specialist(farm_id, ''vet'', ''livestock''))',
            t || '_spec_sel', t);
    end loop;
end $$;

-- Agronomist-owned tables (soil_tests, pest_scouting_records, crop_observations)
drop policy if exists soil_tests_sel on public.soil_tests;
drop policy if exists soil_tests_ins on public.soil_tests;
create policy soil_tests_sel on public.soil_tests
    for select using (auth_has_farm_role_or_specialist(farm_id, 'field_operator', array['agronomist'], 'crop'));
create policy soil_tests_ins on public.soil_tests
    for insert to bumi_api
    with check (auth_has_farm_role_or_specialist(farm_id, 'supervisor', array['agronomist'], 'crop'));
create policy soil_tests_api_upd on public.soil_tests
    for update to bumi_api
    using (auth_has_farm_role_or_specialist(farm_id, 'supervisor', array['agronomist'], 'crop'))
    with check (auth_has_farm_role_or_specialist(farm_id, 'supervisor', array['agronomist'], 'crop'));
create policy soil_tests_api_del on public.soil_tests
    for delete to bumi_api
    using (auth_has_farm_role_or_specialist(farm_id, 'supervisor', array['agronomist'], 'crop'));

drop policy if exists pest_scouting_sel on public.pest_scouting_records;
create policy pest_scouting_records_sel on public.pest_scouting_records
    for select using (auth_has_farm_role_or_specialist(farm_id, 'field_operator', array['agronomist'], 'crop'));
create policy pest_scouting_records_api_ins on public.pest_scouting_records
    for insert to bumi_api
    with check (auth_has_farm_role_or_specialist(farm_id, 'field_operator', array['agronomist'], 'crop'));
create policy pest_scouting_records_api_upd on public.pest_scouting_records
    for update to bumi_api
    using (auth_has_farm_role_or_specialist(farm_id, 'field_operator', array['agronomist'], 'crop'))
    with check (auth_has_farm_role_or_specialist(farm_id, 'field_operator', array['agronomist'], 'crop'));
create policy pest_scouting_records_api_del on public.pest_scouting_records
    for delete to bumi_api
    using (auth_has_farm_role_or_specialist(farm_id, 'field_operator', array['agronomist'], 'crop'));

create policy crop_observations_sel on public.crop_observations
    for select using (auth_has_farm_role_or_specialist(farm_id, 'field_operator', array['agronomist'], 'crop'));
create policy crop_observations_api_ins on public.crop_observations
    for insert to bumi_api
    with check (auth_has_farm_role_or_specialist(farm_id, 'field_operator', array['agronomist'], 'crop'));
create policy crop_observations_api_upd on public.crop_observations
    for update to bumi_api
    using (auth_has_farm_role_or_specialist(farm_id, 'field_operator', array['agronomist'], 'crop'))
    with check (auth_has_farm_role_or_specialist(farm_id, 'field_operator', array['agronomist'], 'crop'));
create policy crop_observations_api_del on public.crop_observations
    for delete to bumi_api
    using (auth_has_farm_role_or_specialist(farm_id, 'field_operator', array['agronomist'], 'crop'));

-- Agronomist read-only supporting tables (additive permissive SELECT policies)
do $$
declare
    t text;
begin
    foreach t in array array['blocks', 'zones', 'hort_cycles'] loop
        execute format(
            'create policy %I on public.%I for select using (auth_is_farm_specialist(farm_id, ''agronomist'', ''crop''))',
            t || '_spec_sel', t);
    end loop;
    foreach t in array array['calculation_runs', 'calculation_results', 'field_readings'] loop
        execute format(
            'create policy %I on public.%I for select using (auth_is_farm_specialist(farm_id, ''agronomist'', ''crop'') or auth_is_farm_specialist(farm_id, ''agronomist'', ''water'') or auth_is_farm_specialist(farm_id, ''agronomist'', ''sensors''))',
            t || '_spec_sel', t);
    end loop;
end $$;

call public.apply_api_policies();
