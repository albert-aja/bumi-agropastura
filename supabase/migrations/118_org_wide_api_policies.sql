-- 118_org_wide_api_policies.sql
-- Allow organization-wide writes (farm_id IS NULL) under bumi_api on tables that have
-- both organization_id and a nullable farm_id (e.g. org_digest_schedules, biogas_energy_rates,
-- domain_events_outbox), while keeping strict farm-level isolation when farm_id IS NOT NULL
-- and strict org-level isolation for all other organizations.

create or replace procedure public.apply_api_policies()
language plpgsql
as $$
declare
    tbl record;
    pol record;
    has_farm_id boolean;
    farm_id_nullable boolean;
    has_org_id boolean;
    cond text;
    has_select boolean;
    has_insert boolean;
    has_update boolean;
    has_delete boolean;
    tbl_ident text;
begin
    for tbl in
        select c.oid as relid, n.nspname as schemaname, c.relname as tablename
        from pg_class c
        join pg_namespace n on n.oid = c.relnamespace
        where n.nspname = 'public'
          and c.relkind in ('r', 'p')
          and c.relrowsecurity = true
        order by c.relname
    loop
        tbl_ident := format('%I.%I', tbl.schemaname, tbl.tablename);

        -- 1. Move any write / ALL policies on this table to bumi_api.
        for pol in
            select p.polname, p.polcmd
            from pg_policy p
            where p.polrelid = tbl.relid
              and p.polcmd in ('a', 'w', 'd', '*')
        loop
            execute format('alter policy %I on %s to bumi_api', pol.polname, tbl_ident);
        end loop;

        -- Determine default condition from columns present.
        select exists (
            select 1 from information_schema.columns
            where table_schema = tbl.schemaname and table_name = tbl.tablename and column_name = 'farm_id'
        ) into has_farm_id;
        select exists (
            select 1 from information_schema.columns
            where table_schema = tbl.schemaname and table_name = tbl.tablename
              and column_name = 'farm_id' and is_nullable = 'YES'
        ) into farm_id_nullable;
        select exists (
            select 1 from information_schema.columns
            where table_schema = tbl.schemaname and table_name = tbl.tablename and column_name = 'organization_id'
        ) into has_org_id;

        if has_farm_id and has_org_id and farm_id_nullable then
            cond := '(case when farm_id is not null'
                 || ' then auth_has_farm_role(farm_id, ''field_operator'')'
                 || ' else auth_has_org_role(organization_id, ''field_operator'') end)';
            -- Upgrade previously generated default *_api_* policies on org-wide tables.
            execute format('drop policy if exists %I on %s', tbl.tablename || '_api_ins', tbl_ident);
            execute format('drop policy if exists %I on %s', tbl.tablename || '_api_upd', tbl_ident);
            execute format('drop policy if exists %I on %s', tbl.tablename || '_api_del', tbl_ident);
            execute format('drop policy if exists %I on %s', tbl.tablename || '_api_sel', tbl_ident);
        elsif has_farm_id then
            cond := 'auth_has_farm_role(farm_id, ''field_operator'')';
        elsif has_org_id then
            cond := 'auth_has_org_role(organization_id, ''field_operator'')';
        else
            cond := 'true';
        end if;

        -- Check what policies hold for bumi_api (directly or via authenticated).
        select exists (
            select 1 from pg_policy p
            where p.polrelid = tbl.relid
              and p.polcmd in ('r', '*')
        ) into has_select;
        select exists (
            select 1 from pg_policy p
            where p.polrelid = tbl.relid
              and p.polcmd in ('a', '*')
        ) into has_insert;
        select exists (
            select 1 from pg_policy p
            where p.polrelid = tbl.relid
              and p.polcmd in ('w', '*')
        ) into has_update;
        select exists (
            select 1 from pg_policy p
            where p.polrelid = tbl.relid
              and p.polcmd in ('d', '*')
        ) into has_delete;

        -- 2. Missing write policies get explicit bumi_api policies.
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

        -- 3. Missing select policy gets one for bumi_api; existing select policies stay untouched.
        if not has_select then
            execute format('create policy %I on %s for select to bumi_api using (%s)',
                tbl.tablename || '_api_sel', tbl_ident, cond);
        end if;

        -- 4. Grants: API role can read/write; direct Supabase roles lose write grants.
        execute format('grant select, insert, update, delete on %s to bumi_api', tbl_ident);
        if exists (select 1 from pg_roles where rolname = 'authenticated') then
            execute format('revoke insert, update, delete on %s from authenticated', tbl_ident);
        end if;
        if exists (select 1 from pg_roles where rolname = 'anon') then
            execute format('revoke insert, update, delete on %s from anon', tbl_ident);
        end if;
    end loop;
end $$;

call public.apply_api_policies();

