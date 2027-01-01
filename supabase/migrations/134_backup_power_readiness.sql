-- =====================================================================
-- 134_backup_power_readiness.sql
-- Backup-power readiness (record-only, advisory-only):
--   - generator_spec_versions: effective-dated, append-only generator specs
--   - generator_asset_links: farm-scoped links from generators to cold rooms,
--     water units (intensive ponds/tanks), and pumps (one-way soft unlink)
--   - generator_transfer_drills: append-only load-transfer drill logs
-- Zero switching, ATS automation, breaker/relay control, or start/stop control.
-- Blank/unrecorded inputs remain NULL (never coerced to 0).
-- =====================================================================

-- =====================================================================
-- 1. Effective-dated, append-only generator_spec_versions
-- =====================================================================
create table generator_spec_versions (
    id                       uuid primary key default gen_random_uuid(),
    seq                      bigint generated always as identity,
    farm_id                  uuid not null references farms(id),
    generator_equipment_id   uuid not null,
    effective_from           date not null,
    rated_kva                numeric(10,2) check (rated_kva is null or rated_kva > 0),
    rated_kw                 numeric(10,2) check (rated_kw is null or rated_kw > 0),
    fuel_consumption_l_per_hr numeric(10,3) check (fuel_consumption_l_per_hr is null or fuel_consumption_l_per_hr > 0),
    day_tank_capacity_l      numeric(10,2) check (day_tank_capacity_l is null or day_tank_capacity_l > 0),
    fuel_item_id             uuid references inv_items(id),
    fuel_tank_id             uuid,
    target_runtime_hours     numeric(8,2) check (target_runtime_hours is null or target_runtime_hours > 0),
    drill_interval_days      integer check (drill_interval_days is null or drill_interval_days > 0),
    notes                    text check (notes is null or length(notes) <= 1000),
    created_by               uuid not null,
    created_at               timestamptz not null default now(),
    foreign key (generator_equipment_id, farm_id) references equipment(id, farm_id),
    foreign key (fuel_tank_id, farm_id) references tanks(id, farm_id)
);

create index ix_generator_spec_versions_lookup
    on generator_spec_versions (farm_id, generator_equipment_id, effective_from desc, seq desc);

create index ix_generator_spec_versions_fuel_item
    on generator_spec_versions (fuel_item_id)
    where fuel_item_id is not null;

create trigger trg_generator_spec_versions_append_only
    before update or delete on generator_spec_versions
    for each row execute function forbid_mutation();

create or replace function check_generator_spec_references()
returns trigger language plpgsql as $$
begin
    if not exists (
        select 1 from equipment
         where id = new.generator_equipment_id
           and farm_id = new.farm_id
           and category = 'generator'
    ) then
        raise exception 'equipment (%) on farm % must have category generator',
            new.generator_equipment_id, new.farm_id
            using errcode = '23514';
    end if;

    if new.fuel_item_id is not null and not exists (
        select 1
          from inv_items i
          join farms f on f.id = new.farm_id
         where i.id = new.fuel_item_id
           and i.organization_id = f.organization_id
           and i.category = 'fuel'
    ) then
        raise exception 'fuel_item_id (%) must be a fuel item in the farm organization',
            new.fuel_item_id
            using errcode = '23514';
    end if;

    if new.fuel_tank_id is not null and not exists (
        select 1 from tanks
         where id = new.fuel_tank_id
           and farm_id = new.farm_id
           and contents = 'fuel'
    ) then
        raise exception 'fuel_tank_id (%) on farm % must have contents fuel',
            new.fuel_tank_id, new.farm_id
            using errcode = '23514';
    end if;

    return new;
end $$;

create trigger trg_generator_spec_versions_check_refs
    before insert on generator_spec_versions
    for each row execute function check_generator_spec_references();

-- =====================================================================
-- 2. Farm-scoped polymorphic generator_asset_links (one-way soft unlink)
-- =====================================================================
create table generator_asset_links (
    id                     uuid primary key default gen_random_uuid(),
    farm_id                uuid not null references farms(id),
    generator_equipment_id uuid not null,
    asset_type             text not null check (asset_type in ('cold_room', 'water_unit', 'pump')),
    asset_id               uuid not null,
    backup_role            text not null default 'primary' check (backup_role in ('primary', 'secondary')),
    estimated_load_kw      numeric(10,3) check (estimated_load_kw is null or estimated_load_kw > 0),
    transfer_priority      integer check (transfer_priority is null or transfer_priority between 1 and 99),
    notes                  text check (notes is null or length(notes) <= 500),
    linked_by              uuid not null,
    linked_at              timestamptz not null default now(),
    unlinked_by            uuid,
    unlinked_at            timestamptz,
    foreign key (generator_equipment_id, farm_id) references equipment(id, farm_id),
    constraint ck_generator_asset_links_unlink_pair check ((unlinked_at is null) = (unlinked_by is null))
);

create unique index ux_generator_asset_links_active
    on generator_asset_links (farm_id, generator_equipment_id, asset_type, asset_id)
    where unlinked_at is null;

create index ix_generator_asset_links_farm_gen
    on generator_asset_links (farm_id, generator_equipment_id)
    where unlinked_at is null;

create index ix_generator_asset_links_farm_asset
    on generator_asset_links (farm_id, asset_type, asset_id)
    where unlinked_at is null;

create or replace function check_generator_asset_link_farm()
returns trigger language plpgsql as $$
declare
    v_found boolean := false;
begin
    if not exists (
        select 1 from equipment
         where id = new.generator_equipment_id
           and farm_id = new.farm_id
           and category = 'generator'
           and retired = false
    ) then
        raise exception 'generator (%) on farm % must be an active generator',
            new.generator_equipment_id, new.farm_id
            using errcode = '23514';
    end if;

    case new.asset_type
        when 'cold_room' then
            select exists(
                select 1 from cold_rooms where id = new.asset_id and farm_id = new.farm_id
            ) into v_found;
        when 'water_unit' then
            select exists(
                select 1 from water_units where id = new.asset_id and farm_id = new.farm_id
            ) into v_found;
        when 'pump' then
            select exists(
                select 1 from pumps where id = new.asset_id and farm_id = new.farm_id
            ) into v_found;
        else
            raise exception 'unsupported asset_type: %', new.asset_type
                using errcode = '23514';
    end case;

    if not v_found then
        raise exception 'linked % (%) does not belong to farm %',
            new.asset_type, new.asset_id, new.farm_id
            using errcode = '23503';
    end if;

    return new;
end $$;

create trigger trg_generator_asset_links_check_farm
    before insert on generator_asset_links
    for each row execute function check_generator_asset_link_farm();

create or replace function guard_generator_asset_link_mutation()
returns trigger language plpgsql as $$
begin
    if tg_op = 'DELETE' then
        raise exception 'generator_asset_links rows cannot be deleted'
            using errcode = '55000';
    end if;
    if old.unlinked_at is not null then
        raise exception 'generator_asset_links row is already unlinked and immutable'
            using errcode = '55000';
    end if;
    if new.unlinked_at is null or new.unlinked_by is null then
        raise exception 'only one-way unlink is allowed on generator_asset_links'
            using errcode = '55000';
    end if;
    if (to_jsonb(new) - 'unlinked_at' - 'unlinked_by')
       is distinct from (to_jsonb(old) - 'unlinked_at' - 'unlinked_by') then
        raise exception 'generator_asset_links columns other than unlinked_at/unlinked_by are immutable'
            using errcode = '55000';
    end if;
    return new;
end $$;

create trigger trg_generator_asset_links_guard
    before update or delete on generator_asset_links
    for each row execute function guard_generator_asset_link_mutation();

-- =====================================================================
-- 3. Append-only generator_transfer_drills
-- =====================================================================
create table generator_transfer_drills (
    id                     uuid primary key,
    farm_id                uuid not null references farms(id),
    generator_equipment_id uuid not null,
    drill_at               timestamptz not null,
    outcome                text not null check (outcome in ('pass', 'pass_with_issues', 'fail')),
    transfer_time_sec      integer check (transfer_time_sec is null or transfer_time_sec >= 0),
    duration_min           integer check (duration_min is null or duration_min > 0),
    load_tested_kw         numeric(10,2) check (load_tested_kw is null or load_tested_kw > 0),
    fuel_level_before_l    numeric(10,2) check (fuel_level_before_l is null or fuel_level_before_l >= 0),
    fuel_level_after_l     numeric(10,2) check (fuel_level_after_l is null or fuel_level_after_l >= 0),
    tested_assets          jsonb not null default '[]'::jsonb check (jsonb_typeof(tested_assets) = 'array'),
    issues_found           text check (issues_found is null or length(issues_found) <= 2000),
    notes                  text check (notes is null or length(notes) <= 2000),
    recorded_by            uuid not null,
    created_at             timestamptz not null default now(),
    foreign key (generator_equipment_id, farm_id) references equipment(id, farm_id),
    constraint ck_generator_drill_fuel_order
        check (fuel_level_before_l is null or fuel_level_after_l is null or fuel_level_after_l <= fuel_level_before_l),
    constraint ck_generator_drill_issues_required
        check (outcome = 'pass' or (issues_found is not null and length(btrim(issues_found)) > 0))
);

create index ix_generator_transfer_drills_gen
    on generator_transfer_drills (farm_id, generator_equipment_id, drill_at desc, created_at desc);

create index ix_generator_transfer_drills_farm
    on generator_transfer_drills (farm_id, drill_at desc, created_at desc);

create trigger trg_generator_transfer_drills_append_only
    before update or delete on generator_transfer_drills
    for each row execute function forbid_mutation();

create or replace function check_generator_drill_equipment()
returns trigger language plpgsql as $$
begin
    if not exists (
        select 1 from equipment
         where id = new.generator_equipment_id
           and farm_id = new.farm_id
           and category = 'generator'
    ) then
        raise exception 'equipment (%) on farm % must have category generator',
            new.generator_equipment_id, new.farm_id
            using errcode = '23514';
    end if;
    return new;
end $$;

create trigger trg_generator_transfer_drills_check_eq
    before insert on generator_transfer_drills
    for each row execute function check_generator_drill_equipment();

-- =====================================================================
-- 4. RLS & Grants (read-only for authenticated; writes via Java API / bumi_api)
-- =====================================================================
do $$
declare
    t text;
begin
    foreach t in array array[
        'generator_spec_versions',
        'generator_asset_links',
        'generator_transfer_drills'
    ] loop
        execute format('alter table %I enable row level security', t);
        execute format('revoke insert, update, delete on %I from authenticated', t);
        execute format('grant select on %I to authenticated', t);
        execute format(
            'create policy %I on %I for select to authenticated using (auth_has_farm_role(farm_id, ''field_operator''))',
            t || '_sel', t
        );
    end loop;
end $$;

call public.apply_api_policies();

