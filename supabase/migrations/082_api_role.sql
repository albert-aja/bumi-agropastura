-- 082_api_role.sql
-- Restricted database role for the Java API (S5, prepares S4).
-- Note: numbered 082 because 055_notifications.sql already exists and 076-080 are reserved for aquaculture phases 2-4.
-- Every later migration that creates a table in schema public should end with:
--   call apply_api_policies();

do $$
begin
    if not exists (select 1 from pg_roles where rolname = 'bumi_api') then
        create role bumi_api nologin inherit;
    end if;
    if exists (select 1 from pg_roles where rolname = 'authenticated') then
        execute 'grant authenticated to bumi_api';
    end if;
    if exists (select 1 from pg_roles where rolname = 'postgres') then
        execute 'grant bumi_api to postgres';
    end if;
end $$;

grant usage on schema public to bumi_api;
grant usage, select on all sequences in schema public to bumi_api;
grant execute on all functions in schema public to bumi_api;

alter default privileges in schema public grant usage, select on sequences to bumi_api;
alter default privileges in schema public grant execute on functions to bumi_api;
alter default privileges in schema public revoke insert, update, delete on tables from authenticated;
do $$
begin
    if exists (select 1 from pg_roles where rolname = 'anon') then
        execute 'alter default privileges in schema public revoke insert, update, delete on tables from anon';
    end if;
end $$;

create or replace procedure public.apply_api_policies()
language plpgsql
as $$
declare
    tbl record;
    pol record;
    has_farm_id boolean;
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
            where table_schema = tbl.schemaname and table_name = tbl.tablename and column_name = 'organization_id'
        ) into has_org_id;

        if has_farm_id then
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
