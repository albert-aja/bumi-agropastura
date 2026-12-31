-- 121_security_hardening_rls.sql
-- Wave 4:
--   D9:  Enable security_invoker on current_block_palm_counts so RLS on blocks/plantation_palm_counts applies.
--   082: Replace blanket USING (true) / WITH CHECK (true) policies on user_profiles, push_tokens,
--        run_input_refs, and lvs_vaccination_animals with explicit user-/parent-scoped policies, and
--        stop apply_api_policies() from generating blanket true policies for future tables.

-- ---------------------------------------------------------------------
-- 1. D9: security_invoker on current_block_palm_counts
-- ---------------------------------------------------------------------
alter view public.current_block_palm_counts set (security_invoker = true);

-- ---------------------------------------------------------------------
-- 2. Explicit tenant/user-scoped policies replacing 082 blanket true
-- ---------------------------------------------------------------------
-- Drop any previously generated blanket *_api_* policies on the 4 user/child tables.
do $$
declare
    t text;
    p text;
begin
    foreach t in array array['user_profiles', 'push_tokens', 'run_input_refs', 'lvs_vaccination_animals'] loop
        foreach p in array array[t || '_api_sel', t || '_api_ins', t || '_api_upd', t || '_api_del'] loop
            if exists (
                select 1 from pg_policies
                where schemaname = 'public' and tablename = t and policyname = p
            ) then
                execute format('drop policy %I on public.%I', p, t);
            end if;
        end loop;
    end loop;
end $$;

-- user_profiles: own row or co-member in shared organization for SELECT; own row only for writes.
create policy user_profiles_api_sel on public.user_profiles
    for select to bumi_api
    using (
        user_id = auth.uid()
        or exists (
            select 1
            from public.organization_memberships mine
            join public.organization_memberships theirs
              on theirs.organization_id = mine.organization_id
            where mine.user_id = auth.uid()
              and theirs.user_id = user_profiles.user_id
        )
    );

create policy user_profiles_api_ins on public.user_profiles
    for insert to bumi_api
    with check (user_id = auth.uid());

create policy user_profiles_api_upd on public.user_profiles
    for update to bumi_api
    using (user_id = auth.uid())
    with check (user_id = auth.uid());

create policy user_profiles_api_del on public.user_profiles
    for delete to bumi_api
    using (user_id = auth.uid());

-- push_tokens: strictly own row only.
create policy push_tokens_api_sel on public.push_tokens
    for select to bumi_api
    using (user_id = auth.uid());

create policy push_tokens_api_ins on public.push_tokens
    for insert to bumi_api
    with check (user_id = auth.uid());

create policy push_tokens_api_upd on public.push_tokens
    for update to bumi_api
    using (user_id = auth.uid())
    with check (user_id = auth.uid());

create policy push_tokens_api_del on public.push_tokens
    for delete to bumi_api
    using (user_id = auth.uid());

-- run_input_refs: scoped via parent calculation_runs (farm membership).
create policy run_input_refs_api_sel on public.run_input_refs
    for select to bumi_api
    using (exists (
        select 1 from public.calculation_runs r
        where r.id = run_input_refs.run_id
          and auth_has_farm_role(r.farm_id, 'field_operator')
    ));

create policy run_input_refs_api_ins on public.run_input_refs
    for insert to bumi_api
    with check (exists (
        select 1 from public.calculation_runs r
        where r.id = run_input_refs.run_id
          and auth_has_farm_role(r.farm_id, 'field_operator')
    ));

create policy run_input_refs_api_upd on public.run_input_refs
    for update to bumi_api
    using (exists (
        select 1 from public.calculation_runs r
        where r.id = run_input_refs.run_id
          and auth_has_farm_role(r.farm_id, 'field_operator')
    ))
    with check (exists (
        select 1 from public.calculation_runs r
        where r.id = run_input_refs.run_id
          and auth_has_farm_role(r.farm_id, 'field_operator')
    ));

create policy run_input_refs_api_del on public.run_input_refs
    for delete to bumi_api
    using (exists (
        select 1 from public.calculation_runs r
        where r.id = run_input_refs.run_id
          and auth_has_farm_role(r.farm_id, 'field_operator')
    ));

-- lvs_vaccination_animals: scoped via parent lvs_vaccinations (farm membership).
create policy lvs_vaccination_animals_api_sel on public.lvs_vaccination_animals
    for select to bumi_api
    using (exists (
        select 1 from public.lvs_vaccinations v
        where v.id = lvs_vaccination_animals.vaccination_id
          and auth_has_farm_role(v.farm_id, 'field_operator')
    ));

create policy lvs_vaccination_animals_api_ins on public.lvs_vaccination_animals
    for insert to bumi_api
    with check (exists (
        select 1 from public.lvs_vaccinations v
        where v.id = lvs_vaccination_animals.vaccination_id
          and auth_has_farm_role(v.farm_id, 'field_operator')
    ));

create policy lvs_vaccination_animals_api_upd on public.lvs_vaccination_animals
    for update to bumi_api
    using (exists (
        select 1 from public.lvs_vaccinations v
        where v.id = lvs_vaccination_animals.vaccination_id
          and auth_has_farm_role(v.farm_id, 'field_operator')
    ))
    with check (exists (
        select 1 from public.lvs_vaccinations v
        where v.id = lvs_vaccination_animals.vaccination_id
          and auth_has_farm_role(v.farm_id, 'field_operator')
    ));

create policy lvs_vaccination_animals_api_del on public.lvs_vaccination_animals
    for delete to bumi_api
    using (exists (
        select 1 from public.lvs_vaccinations v
        where v.id = lvs_vaccination_animals.vaccination_id
          and auth_has_farm_role(v.farm_id, 'field_operator')
    ));

-- ---------------------------------------------------------------------
-- 3. Update apply_api_policies(): never fall back to blanket true on writes
-- ---------------------------------------------------------------------
create or replace procedure public.apply_api_policies()
language plpgsql
as $$
declare
    tbl record;
    pol record;
    has_farm_id boolean;
    has_org_id boolean;
    has_select boolean;
    has_insert boolean;
    has_update boolean;
    has_delete boolean;
    cond text;
    tbl_ident text;
begin
    for tbl in
        select c.oid as relid, n.nspname as schemaname, c.relname as tablename
        from pg_class c
        join pg_namespace n on n.oid = c.relnamespace
        where n.nspname = 'public'
          and c.relkind = 'r'
          and c.relrowsecurity = true
        order by c.relname
    loop
        tbl_ident := format('%I.%I', tbl.schemaname, tbl.tablename);

        for pol in
            select p.polname, p.polcmd
            from pg_policy p
            where p.polrelid = tbl.relid
              and p.polcmd in ('a', 'w', 'd', '*')
              and p.polname not like '%_api_%'
        loop
            execute format('alter policy %I on %s to bumi_api', pol.polname, tbl_ident);
        end loop;

        select exists (
            select 1 from information_schema.columns
            where table_schema = tbl.schemaname and table_name = tbl.tablename and column_name = 'farm_id'
        ) into has_farm_id;
        select exists (
            select 1 from information_schema.columns
            where table_schema = tbl.schemaname and table_name = tbl.tablename and column_name = 'organization_id'
        ) into has_org_id;

        if has_farm_id and has_org_id then
            cond := '((farm_id is not null and auth_has_farm_role(farm_id, ''field_operator''))'
                 || ' or (farm_id is null and auth_has_org_role(organization_id, ''field_operator'')))';
        elsif has_farm_id then
            cond := 'auth_has_farm_role(farm_id, ''field_operator'')';
        elsif has_org_id then
            cond := 'auth_has_org_role(organization_id, ''field_operator'')';
        else
            -- Fail closed for any table without farm_id/organization_id unless it already has explicit policies.
            cond := 'false';
        end if;

        select exists (select 1 from pg_policy p where p.polrelid = tbl.relid and p.polcmd in ('r', '*')) into has_select;
        select exists (select 1 from pg_policy p where p.polrelid = tbl.relid and p.polcmd in ('a', '*')) into has_insert;
        select exists (select 1 from pg_policy p where p.polrelid = tbl.relid and p.polcmd in ('w', '*')) into has_update;
        select exists (select 1 from pg_policy p where p.polrelid = tbl.relid and p.polcmd in ('d', '*')) into has_delete;

        if not has_insert then
            execute format('create policy %I on %s for insert to bumi_api with check (%s)',
                tbl.tablename || '_api_ins', tbl_ident, cond);
        end if;
        if not has_update then
            execute format('create policy %I on %s for update to bumi_api using (%s) with check (%s)',
                tbl.tablename || '_api_upd', tbl_ident, cond, cond);
        end if;
        if not has_delete then
            execute format('create policy %I on %s for delete to bumi_api using (%s)',
                tbl.tablename || '_api_del', tbl_ident, cond);
        end if;
        if not has_select then
            execute format('create policy %I on %s for select to bumi_api using (%s)',
                tbl.tablename || '_api_sel', tbl_ident, cond);
        end if;

        execute format('grant select, insert, update, delete on %s to bumi_api', tbl_ident);
        if exists (select 1 from pg_roles where rolname = 'authenticated') then
            execute format('revoke insert, update, delete on %s from authenticated', tbl_ident);
        end if;
        if exists (select 1 from pg_roles where rolname = 'anon') then
            execute format('revoke all on %s from anon', tbl_ident);
        end if;
    end loop;
end;
$$;

call public.apply_api_policies();
