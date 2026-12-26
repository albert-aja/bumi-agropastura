-- 053_january_safety.sql
-- Keep water_balance on v1 until agronomic review confirms v2, expose placeholder status,
-- close direct irrigation_plans writes (S1), restrict farm_memberships writes to org owners (S2),
-- and validate farm time zone names (R1).

-- 1. Unconfirmed values, read from notes. Generated column does not fire immutability triggers.
alter table calc_config_versions add column is_placeholder boolean not null
    generated always as (coalesce(notes, '') ~* '(placeholder|pending)') stored;
alter table crop_profile_versions add column is_placeholder boolean not null
    generated always as (coalesce(notes, '') ~* '(placeholder|pending)') stored;
alter table soil_profile_versions add column is_placeholder boolean not null
    generated always as (coalesce(notes, '') ~* '(placeholder|pending)') stored;
alter table crop_water_param_versions add column is_placeholder boolean not null
    generated always as (coalesce(notes, '') ~* '(placeholder|pending)') stored;
alter table soil_water_param_versions add column is_placeholder boolean not null
    generated always as (coalesce(notes, '') ~* '(placeholder|pending)') stored;

-- 2. Stay on water_balance version 1 from 2027-01-01 (A1)
create function pin_water_balance_v1(p_org uuid) returns void
language sql set search_path = public as $$
    insert into calc_config_versions (module, version, module_version, effective_from, organization_id, config, notes)
    select 'water_balance',
           coalesce((select max(version) from calc_config_versions
                      where module = 'water_balance' and organization_id = p_org), 0) + 1,
           1, date '2027-01-01', p_org, c.config,
           'stays on water_balance@1; version 2 values pending agronomic review'
      from (select config from calc_config_versions
             where module = 'water_balance' and module_version = 1 and effective_from <= date '2026-12-31'
               and (organization_id is null or organization_id = p_org)
             order by effective_from desc, organization_id nulls last, version desc limit 1) c
     where not exists (select 1 from calc_config_versions
                        where module = 'water_balance' and organization_id = p_org
                          and effective_from = date '2027-01-01')
$$;
revoke execute on function pin_water_balance_v1(uuid) from public, authenticated;
select pin_water_balance_v1(id) from organizations;

-- 3. S1: API is the only writer for irrigation_plans
drop policy if exists irrigation_plans_ins on irrigation_plans;
drop policy if exists irrigation_plans_upd on irrigation_plans;
drop policy if exists irrigation_plans_del on irrigation_plans;

-- 4. S2: only organization owners may write farm_memberships directly
drop policy if exists farmm_write on farm_memberships;
create policy farmm_write on farm_memberships for all
    using (exists (select 1 from farms f where f.id = farm_id and auth_has_org_role(f.organization_id, 'owner')))
    with check (exists (select 1 from farms f where f.id = farm_id and auth_has_org_role(f.organization_id, 'owner')));

-- 5. R1: validate farm time zone names (UTC or IANA Area/Location present in pg_timezone_names)
do $$
declare
    bad_codes text;
begin
    select string_agg(code, ', ' order by code) into bad_codes
      from farms
     where timezone is null
        or not (timezone = 'UTC'
                or (timezone ~ '^[A-Z][A-Za-z_]+/'
                    and exists (select 1 from pg_timezone_names where name = timezone)));
    if bad_codes is not null then
        raise exception 'invalid farm timezone on farms: %', bad_codes using errcode = '23514';
    end if;
end $$;

create function check_farm_timezone() returns trigger
language plpgsql set search_path = public as $$
begin
    if new.timezone is null
       or not (new.timezone = 'UTC'
               or (new.timezone ~ '^[A-Z][A-Za-z_]+/'
                   and exists (select 1 from pg_timezone_names where name = new.timezone))) then
        raise exception 'invalid farm timezone: %', new.timezone using errcode = '23514';
    end if;
    return new;
end $$;

create trigger trg_farms_timezone
    before insert or update of timezone on farms
    for each row execute function check_farm_timezone();
