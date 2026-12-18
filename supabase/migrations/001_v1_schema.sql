-- Bumi Agropastura v1 - Phase 1 schema (PostgreSQL / Supabase)
-- Advisory only: nothing here controls pumps, valves or actuators.
-- Units: mm (depth), degC, m2 (area), L/min (flow).
-- Backend connects with a privileged DB role (bypasses RLS) and enforces access in Java too.

create extension if not exists btree_gist;

-- =====================================================================
-- 0. helpers
-- =====================================================================

create function forbid_mutation() returns trigger language plpgsql as $$
begin
    raise exception '% on % is not allowed (immutable / append-only)', tg_op, tg_table_name
        using errcode = '55000';
end $$;

create function role_rank(p_role text) returns int language sql immutable as $$
    select case p_role
        when 'owner' then 4 when 'manager' then 3 when 'supervisor' then 2 when 'field_operator' then 1
        else 0 end
$$;

-- =====================================================================
-- 1. tenancy & RBAC
-- =====================================================================

create table organizations (
    id          uuid primary key default gen_random_uuid(),
    name        text not null,
    created_at  timestamptz not null default now()
);

create table organization_memberships (
    id               uuid primary key default gen_random_uuid(),
    organization_id  uuid not null references organizations(id) on delete cascade,
    user_id          uuid not null references auth.users(id) on delete cascade,
    role             text not null check (role in ('owner', 'manager', 'supervisor', 'field_operator')),
    created_at       timestamptz not null default now(),
    unique (organization_id, user_id)
);

create table farms (
    id               uuid primary key default gen_random_uuid(),
    organization_id  uuid not null references organizations(id),
    code             text not null,
    name             text not null,
    timezone         text not null default 'Asia/Jakarta',
    created_at       timestamptz not null default now(),
    unique (organization_id, code)
);

-- owner/manager at org level see every farm of the org; supervisor/field_operator need a farm row.
create table farm_memberships (
    id          uuid primary key default gen_random_uuid(),
    farm_id     uuid not null references farms(id) on delete cascade,
    user_id     uuid not null references auth.users(id) on delete cascade,
    role        text not null check (role in ('manager', 'supervisor', 'field_operator')),
    created_at  timestamptz not null default now(),
    unique (farm_id, user_id)
);

create table blocks (
    id          uuid primary key default gen_random_uuid(),
    farm_id     uuid not null references farms(id),
    code        text not null,
    name        text not null,
    area_m2     numeric(14,2) check (area_m2 > 0),
    created_at  timestamptz not null default now(),
    unique (farm_id, code),
    unique (id, farm_id)
);

-- =====================================================================
-- 2. immutable profile versions (global catalogue, never updated in place)
-- =====================================================================

create table crop_profiles (
    id        uuid primary key default gen_random_uuid(),
    code      text not null unique,
    name      text not null,
    category  text not null check (category in ('perennial_tree', 'annual_row', 'forage_grass'))
);
-- params: {"stages": {"<stage>": {"kc": n, "irrigation_cutoff": bool}}, "heat_threshold_c": n, ...}
create table crop_profile_versions (
    id               uuid primary key default gen_random_uuid(),
    crop_profile_id  uuid not null references crop_profiles(id),
    version          int not null check (version > 0),
    params           jsonb not null,
    notes            text,
    created_at       timestamptz not null default now(),
    unique (crop_profile_id, version)
);

create table soil_profiles (
    id    uuid primary key default gen_random_uuid(),
    code  text not null unique,
    name  text not null
);
create table soil_profile_versions (
    id                          uuid primary key default gen_random_uuid(),
    soil_profile_id             uuid not null references soil_profiles(id),
    version                     int not null check (version > 0),
    field_capacity_mm           numeric(8,2) not null,
    wilting_point_mm            numeric(8,2) not null,
    max_daily_drainage_rate_mm  numeric(8,2) not null check (max_daily_drainage_rate_mm >= 0),
    readily_available_fraction  numeric(4,3) not null check (readily_available_fraction between 0 and 1),
    runoff_factor               numeric(4,3) not null check (runoff_factor between 0 and 1),
    notes                       text,
    created_at                  timestamptz not null default now(),
    unique (soil_profile_id, version),
    check (wilting_point_mm >= 0 and wilting_point_mm < field_capacity_mm)
);

-- schema-ready for the future livestock module
create table species_profiles (
    id        uuid primary key default gen_random_uuid(),
    code      text not null unique,
    name      text not null,
    category  text not null
);
create table species_profile_versions (
    id                  uuid primary key default gen_random_uuid(),
    species_profile_id  uuid not null references species_profiles(id),
    version             int not null check (version > 0),
    params              jsonb not null default '{}'::jsonb,
    notes               text,
    created_at          timestamptz not null default now(),
    unique (species_profile_id, version)
);

create table calc_config_versions (
    id          uuid primary key default gen_random_uuid(),
    module      text not null,
    version     int not null check (version > 0),
    config      jsonb not null,
    notes       text,
    created_at  timestamptz not null default now(),
    unique (module, version)
);

create trigger trg_crop_versions_immutable before update or delete on crop_profile_versions
    for each row execute function forbid_mutation();
create trigger trg_soil_versions_immutable before update or delete on soil_profile_versions
    for each row execute function forbid_mutation();
create trigger trg_species_versions_immutable before update or delete on species_profile_versions
    for each row execute function forbid_mutation();
create trigger trg_calc_config_immutable before update or delete on calc_config_versions
    for each row execute function forbid_mutation();

-- =====================================================================
-- 3. zones and shared irrigation topology
-- =====================================================================

create table zones (
    id                       uuid primary key default gen_random_uuid(),
    farm_id                  uuid not null references farms(id),
    block_id                 uuid,
    code                     text not null,
    name                     text not null,
    zone_type                text not null default 'field',
    area_m2                  numeric(14,2) not null check (area_m2 > 0),
    soil_profile_version_id  uuid not null references soil_profile_versions(id),
    is_active                boolean not null default true,
    created_at               timestamptz not null default now(),
    unique (farm_id, code),
    unique (id, farm_id),
    foreign key (block_id, farm_id) references blocks(id, farm_id)
);

create table pumps (
    id                uuid primary key default gen_random_uuid(),
    farm_id           uuid not null references farms(id),
    code              text not null,
    name              text not null,
    rated_flow_l_min  numeric(10,2) check (rated_flow_l_min > 0),
    unique (farm_id, code),
    unique (id, farm_id)
);
create table manifolds (
    id        uuid primary key default gen_random_uuid(),
    farm_id   uuid not null references farms(id),
    code      text not null,
    name      text not null,
    unique (farm_id, code),
    unique (id, farm_id)
);
create table irrigation_lines (
    id               uuid primary key default gen_random_uuid(),
    farm_id          uuid not null references farms(id),
    code             text not null,
    name             text not null,
    flow_rate_l_min  numeric(10,2) not null check (flow_rate_l_min > 0),
    unique (farm_id, code),
    unique (id, farm_id)
);

create table pump_manifold_links (
    id           uuid primary key default gen_random_uuid(),
    farm_id      uuid not null references farms(id),
    pump_id      uuid not null,
    manifold_id  uuid not null,
    unique (pump_id, manifold_id),
    foreign key (pump_id, farm_id) references pumps(id, farm_id),
    foreign key (manifold_id, farm_id) references manifolds(id, farm_id)
);
create table manifold_line_links (
    id                  uuid primary key default gen_random_uuid(),
    farm_id             uuid not null references farms(id),
    manifold_id         uuid not null,
    irrigation_line_id  uuid not null,
    unique (manifold_id, irrigation_line_id),
    foreign key (manifold_id, farm_id) references manifolds(id, farm_id),
    foreign key (irrigation_line_id, farm_id) references irrigation_lines(id, farm_id)
);
-- many-to-many; allocation_fraction = share of the line's delivered volume that reaches this zone
create table zone_irrigation_lines (
    id                  uuid primary key default gen_random_uuid(),
    farm_id             uuid not null references farms(id),
    zone_id             uuid not null,
    irrigation_line_id  uuid not null,
    allocation_fraction numeric(5,4) not null default 1 check (allocation_fraction > 0 and allocation_fraction <= 1),
    unique (zone_id, irrigation_line_id),
    foreign key (zone_id, farm_id) references zones(id, farm_id),
    foreign key (irrigation_line_id, farm_id) references irrigation_lines(id, farm_id)
);

create function check_line_allocation() returns trigger language plpgsql as $$
begin
    if (select coalesce(sum(allocation_fraction), 0) from zone_irrigation_lines
         where irrigation_line_id = new.irrigation_line_id) > 1.0001 then
        raise exception 'allocation fractions of irrigation line % exceed 1', new.irrigation_line_id
            using errcode = '23514';
    end if;
    return null;
end $$;
create constraint trigger trg_line_allocation after insert or update on zone_irrigation_lines
    deferrable initially immediate for each row execute function check_line_allocation();

-- =====================================================================
-- 4. time-bound batches (no overlapping planned/active batch per zone + subarea)
-- =====================================================================

create table batches (
    id                       uuid primary key default gen_random_uuid(),
    farm_id                  uuid not null references farms(id),
    zone_id                  uuid not null,
    subarea_key              text not null default '',   -- '' = whole zone
    crop_profile_version_id  uuid not null references crop_profile_versions(id),
    status                   text not null check (status in ('planned', 'active', 'closed', 'cancelled')),
    start_date               date not null,
    end_date                 date,                       -- exclusive; null = open-ended
    stage                    text not null,              -- key into crop params.stages
    stage_updated_on         date,
    created_by               uuid,
    created_at               timestamptz not null default now(),
    period                   daterange generated always as (daterange(start_date, end_date, '[)')) stored,
    check (end_date is null or end_date > start_date),
    foreign key (zone_id, farm_id) references zones(id, farm_id),
    constraint batches_no_overlap exclude using gist
        (zone_id with =, subarea_key with =, period with &&)
        where (status in ('planned', 'active'))
);
create index ix_batches_zone on batches(zone_id, status);

-- =====================================================================
-- 5. actual operational state (inputs). Never overwritten by calculation.
-- =====================================================================

-- value NULL <=> quality 'missing'. Missing is never stored as 0.
create table field_readings (
    id               uuid primary key default gen_random_uuid(),
    farm_id          uuid not null references farms(id),
    zone_id          uuid not null,
    reading_date     date not null,
    revision         int not null default 1,
    is_current       boolean not null default true,

    rainfall_mm      numeric(8,2) check (rainfall_mm >= 0),
    rainfall_source  text not null check (rainfall_source in ('manual', 'weather_api', 'simulated', 'iot_sensor')),
    rainfall_quality text not null check (rainfall_quality in ('measured', 'imported', 'estimated', 'carried_forward', 'missing')),

    temp_max_c       numeric(5,2),
    temp_max_source  text not null check (temp_max_source in ('manual', 'weather_api', 'simulated', 'iot_sensor')),
    temp_max_quality text not null check (temp_max_quality in ('measured', 'imported', 'estimated', 'carried_forward', 'missing')),

    et0_mm           numeric(8,2) check (et0_mm >= 0),
    et0_source       text not null check (et0_source in ('manual', 'weather_api', 'simulated', 'iot_sensor')),
    et0_quality      text not null check (et0_quality in ('measured', 'imported', 'estimated', 'carried_forward', 'missing')),

    soil_moisture_mm      numeric(8,2) check (soil_moisture_mm >= 0),   -- optional end-of-day sensor value
    soil_moisture_source  text check (soil_moisture_source in ('manual', 'weather_api', 'simulated', 'iot_sensor')),
    soil_moisture_quality text check (soil_moisture_quality in ('measured', 'imported', 'estimated', 'carried_forward', 'missing')),

    recorded_by      uuid,
    created_at       timestamptz not null default now(),

    unique (zone_id, reading_date, revision),
    foreign key (zone_id, farm_id) references zones(id, farm_id),
    check ((rainfall_quality = 'missing') = (rainfall_mm is null)),
    check ((temp_max_quality = 'missing') = (temp_max_c is null)),
    check ((et0_quality = 'missing') = (et0_mm is null)),
    check (soil_moisture_quality is null or ((soil_moisture_quality = 'missing') = (soil_moisture_mm is null)))
);
create unique index ux_field_readings_current on field_readings(zone_id, reading_date) where is_current;

-- opening storage seeded by a person/sensor when no accepted snapshot exists yet
create table storage_baselines (
    id           uuid primary key default gen_random_uuid(),
    farm_id      uuid not null references farms(id),
    zone_id      uuid not null,
    as_of_date   date not null,                 -- storage at START of this date
    storage_mm   numeric(8,2) not null check (storage_mm >= 0),
    source       text not null check (source in ('manual', 'weather_api', 'simulated', 'iot_sensor')),
    quality      text not null check (quality in ('measured', 'imported', 'estimated')),
    recorded_by  uuid,
    created_at   timestamptz not null default now(),
    unique (zone_id, as_of_date),
    foreign key (zone_id, farm_id) references zones(id, farm_id)
);

-- PLANNED irrigation (advisory schedule)
create table irrigation_plans (
    id                  uuid primary key default gen_random_uuid(),
    farm_id             uuid not null references farms(id),
    zone_id             uuid not null,
    irrigation_line_id  uuid,
    plan_date           date not null,
    planned_depth_mm    numeric(8,2) not null check (planned_depth_mm >= 0),
    status              text not null default 'planned' check (status in ('planned', 'cancelled', 'superseded')),
    note                text,
    created_by          uuid,
    created_at          timestamptz not null default now(),
    foreign key (zone_id, farm_id) references zones(id, farm_id),
    foreign key (irrigation_line_id, farm_id) references irrigation_lines(id, farm_id)
);
create index ix_plans_zone_date on irrigation_plans(zone_id, plan_date);

-- ACTUAL irrigation (what was logged as delivered). volume_l wins over flow*duration when metered.
create table irrigation_events (
    id                  uuid primary key default gen_random_uuid(),
    farm_id             uuid not null references farms(id),
    zone_id             uuid not null,
    irrigation_line_id  uuid not null,
    plan_id             uuid references irrigation_plans(id),
    event_date          date not null,
    started_at          timestamptz,
    duration_min        numeric(8,2) not null check (duration_min >= 0),
    volume_l            numeric(12,2) check (volume_l >= 0),
    source              text not null check (source in ('manual', 'weather_api', 'simulated', 'iot_sensor')),
    quality             text not null check (quality in ('measured', 'imported', 'estimated', 'carried_forward')),
    is_voided           boolean not null default false,
    recorded_by         uuid,
    created_at          timestamptz not null default now(),
    foreign key (zone_id, farm_id) references zones(id, farm_id),
    foreign key (irrigation_line_id, farm_id) references irrigation_lines(id, farm_id)
);
create index ix_events_zone_date on irrigation_events(zone_id, event_date);

-- =====================================================================
-- 6. calculated state (append-only runs, snapshots, input lineage)
-- =====================================================================

create table calculation_runs (
    id                    uuid primary key default gen_random_uuid(),
    farm_id               uuid not null references farms(id),
    zone_id               uuid not null,
    calc_date             date not null,
    module                text not null,
    calc_config_version_id uuid not null references calc_config_versions(id),
    idempotency_key       text not null,
    status                text not null check (status in ('completed', 'incomplete', 'failed')),
    supersedes_run_id     uuid references calculation_runs(id),
    requested_by          uuid,                      -- null = system
    error_detail          text,
    started_at            timestamptz not null default now(),
    finished_at           timestamptz not null default now(),
    unique (farm_id, idempotency_key),
    unique (id, zone_id, calc_date),
    foreign key (zone_id, farm_id) references zones(id, farm_id)
);
create trigger trg_runs_append_only before update or delete on calculation_runs
    for each row execute function forbid_mutation();

create function check_run_supersedes() returns trigger language plpgsql as $$
begin
    if new.supersedes_run_id is not null and not exists (
        select 1 from calculation_runs r
         where r.id = new.supersedes_run_id and r.zone_id = new.zone_id and r.calc_date = new.calc_date) then
        raise exception 'supersedes_run_id must reference a run of the same zone and date' using errcode = '23514';
    end if;
    return new;
end $$;
create trigger trg_runs_supersedes before insert on calculation_runs
    for each row execute function check_run_supersedes();

create table run_input_refs (
    id        uuid primary key default gen_random_uuid(),
    run_id    uuid not null references calculation_runs(id),
    ref_type  text not null check (ref_type in (
                 'field_reading', 'irrigation_plan', 'irrigation_event', 'batch', 'storage_baseline',
                 'prior_snapshot', 'soil_profile_version', 'crop_profile_version', 'calc_config_version')),
    ref_id    uuid not null,
    detail    jsonb not null default '{}'::jsonb
);
create index ix_run_input_refs_run on run_input_refs(run_id);
create trigger trg_run_refs_append_only before update or delete on run_input_refs
    for each row execute function forbid_mutation();

create table water_balance_snapshots (
    id                       uuid primary key default gen_random_uuid(),
    run_id                   uuid not null unique references calculation_runs(id),
    farm_id                  uuid not null references farms(id),
    zone_id                  uuid not null,
    snapshot_date            date not null,
    acceptance_status        text not null check (acceptance_status in ('accepted', 'incomplete')),
    is_latest_accepted       boolean not null default false,
    opening_mm               numeric(10,3),
    closing_mm               numeric(10,3),
    water_status             text check (water_status in ('OK', 'STRESS', 'CRITICAL')),
    planned_irrigation_mm    numeric(10,3),
    actual_irrigation_mm     numeric(10,3),
    effective_irrigation_mm  numeric(10,3),
    inputs                   jsonb not null default '{}'::jsonb,
    outputs                  jsonb not null default '{}'::jsonb,
    completeness             jsonb not null default '{}'::jsonb,
    active_flags_json        jsonb not null default '{}'::jsonb,
    calculation_trace_json   jsonb not null default '[]'::jsonb,
    created_at               timestamptz not null default now(),
    foreign key (zone_id, farm_id) references zones(id, farm_id),
    foreign key (run_id, zone_id, snapshot_date) references calculation_runs(id, zone_id, calc_date),
    check ((acceptance_status = 'accepted') = (closing_mm is not null))
);
-- exactly one latest accepted snapshot per zone/day
create unique index ux_snapshots_latest on water_balance_snapshots(zone_id, snapshot_date) where is_latest_accepted;
create index ix_snapshots_zone_date on water_balance_snapshots(zone_id, snapshot_date desc);

-- an accepted insert demotes the previous latest; incomplete inserts never touch it
create function snapshot_set_latest() returns trigger language plpgsql as $$
begin
    if new.acceptance_status = 'accepted' then
        update water_balance_snapshots set is_latest_accepted = false
         where zone_id = new.zone_id and snapshot_date = new.snapshot_date and is_latest_accepted;
        new.is_latest_accepted := true;
    else
        new.is_latest_accepted := false;
    end if;
    return new;
end $$;
create trigger trg_snapshot_latest before insert on water_balance_snapshots
    for each row execute function snapshot_set_latest();

-- only is_latest_accepted true -> false may change
create function snapshot_guard_update() returns trigger language plpgsql as $$
begin
    if tg_op = 'DELETE' then
        raise exception 'snapshots cannot be deleted' using errcode = '55000';
    end if;
    if (to_jsonb(new) - 'is_latest_accepted') is distinct from (to_jsonb(old) - 'is_latest_accepted')
       or (new.is_latest_accepted and not old.is_latest_accepted) then
        raise exception 'snapshots are immutable except demotion of is_latest_accepted' using errcode = '55000';
    end if;
    return new;
end $$;
create trigger trg_snapshot_guard before update or delete on water_balance_snapshots
    for each row execute function snapshot_guard_update();

-- =====================================================================
-- 7. alerts (OPEN -> ACKNOWLEDGED -> RESOLVED) with audited transitions
-- =====================================================================

create table anomaly_alerts (
    id                 uuid primary key default gen_random_uuid(),
    farm_id            uuid not null references farms(id),
    zone_id            uuid not null,
    dedup_key          text not null,                -- zone_id || ':' || code
    code               text not null,
    severity           text not null check (severity in ('INFO', 'WARNING', 'CRITICAL')),
    status             text not null default 'OPEN' check (status in ('OPEN', 'ACKNOWLEDGED', 'RESOLVED')),
    message            text not null,
    details            jsonb not null default '{}'::jsonb,
    first_seen_date    date not null,
    last_seen_date     date not null,
    occurrence_count   int not null default 1,
    opened_by_run_id   uuid references calculation_runs(id),
    last_run_id        uuid references calculation_runs(id),
    created_at         timestamptz not null default now(),
    resolved_at        timestamptz,
    foreign key (zone_id, farm_id) references zones(id, farm_id)
);
-- one live alert per (zone, code); a resolved one is history, a recurrence opens a new row
create unique index ux_alerts_live on anomaly_alerts(dedup_key) where status in ('OPEN', 'ACKNOWLEDGED');
create index ix_alerts_zone on anomaly_alerts(zone_id, status);

create table alert_transitions (
    id             uuid primary key default gen_random_uuid(),
    alert_id       uuid not null references anomaly_alerts(id),
    from_status    text check (from_status in ('OPEN', 'ACKNOWLEDGED', 'RESOLVED')),   -- null = creation
    to_status      text not null check (to_status in ('OPEN', 'ACKNOWLEDGED', 'RESOLVED')),
    actor_type     text not null check (actor_type in ('user', 'system')),
    actor_user_id  uuid,
    run_id         uuid references calculation_runs(id),
    reason         text,
    created_at     timestamptz not null default now(),
    check ((actor_type = 'user') = (actor_user_id is not null))
);
create index ix_alert_transitions_alert on alert_transitions(alert_id, created_at);

-- Validates the move and applies it to anomaly_alerts. Inserting a transition IS the state change.
create function apply_alert_transition() returns trigger language plpgsql security definer set search_path = public as $$
declare cur text;
begin
    select status into cur from anomaly_alerts where id = new.alert_id for update;
    if cur is null then
        raise exception 'alert % not found', new.alert_id;
    end if;
    if new.from_status is null then
        if new.to_status <> 'OPEN' or cur <> 'OPEN'
           or exists (select 1 from alert_transitions where alert_id = new.alert_id) then
            raise exception 'invalid alert creation transition' using errcode = '23514';
        end if;
        return new;
    end if;
    if cur <> new.from_status then
        raise exception 'alert % is % not %', new.alert_id, cur, new.from_status using errcode = '23514';
    end if;
    if not ((new.from_status, new.to_status) in (
            ('OPEN', 'ACKNOWLEDGED'), ('OPEN', 'RESOLVED'), ('ACKNOWLEDGED', 'RESOLVED'), ('ACKNOWLEDGED', 'OPEN'))) then
        raise exception 'transition % -> % not allowed', new.from_status, new.to_status using errcode = '23514';
    end if;
    if new.from_status = 'ACKNOWLEDGED' and new.to_status = 'OPEN' and new.actor_type <> 'system' then
        raise exception 'only the system may reopen an acknowledged alert' using errcode = '23514';
    end if;
    update anomaly_alerts
       set status = new.to_status,
           resolved_at = case when new.to_status = 'RESOLVED' then now() else null end
     where id = new.alert_id;
    return new;
end $$;
create trigger trg_alert_transition before insert on alert_transitions
    for each row execute function apply_alert_transition();
create trigger trg_alert_transitions_append_only before update or delete on alert_transitions
    for each row execute function forbid_mutation();

-- =====================================================================
-- 8. RLS helpers (security definer so policies do not recurse into RLS)
-- =====================================================================

-- 0 none, 1 field_operator, 2 supervisor, 3 manager, 4 owner
create function auth_farm_role_rank(p_farm_id uuid) returns int
language sql stable security definer set search_path = public as $$
    select coalesce(max(r), 0) from (
        select role_rank(m.role) as r
          from farms f
          join organization_memberships m on m.organization_id = f.organization_id
         where f.id = p_farm_id and m.user_id = auth.uid() and m.role in ('owner', 'manager')
        union all
        select role_rank(fm.role)
          from farm_memberships fm
          join farms f on f.id = fm.farm_id
          join organization_memberships m on m.organization_id = f.organization_id and m.user_id = fm.user_id
         where fm.farm_id = p_farm_id and fm.user_id = auth.uid()
    ) s
$$;

create function auth_has_farm_role(p_farm_id uuid, p_min_role text) returns boolean
language sql stable security definer set search_path = public as $$
    select auth_farm_role_rank(p_farm_id) >= role_rank(p_min_role)
$$;

create function auth_has_org_role(p_org_id uuid, p_min_role text) returns boolean
language sql stable security definer set search_path = public as $$
    select exists (select 1 from organization_memberships m
                    where m.organization_id = p_org_id and m.user_id = auth.uid()
                      and role_rank(m.role) >= role_rank(p_min_role))
$$;

-- =====================================================================
-- 9. RLS policies
-- =====================================================================

alter table organizations              enable row level security;
alter table organization_memberships   enable row level security;
alter table farms                      enable row level security;
alter table farm_memberships           enable row level security;
alter table crop_profiles              enable row level security;
alter table crop_profile_versions      enable row level security;
alter table soil_profiles              enable row level security;
alter table soil_profile_versions      enable row level security;
alter table species_profiles           enable row level security;
alter table species_profile_versions   enable row level security;
alter table calc_config_versions       enable row level security;
alter table run_input_refs             enable row level security;
alter table calculation_runs           enable row level security;
alter table water_balance_snapshots    enable row level security;
alter table anomaly_alerts             enable row level security;
alter table alert_transitions          enable row level security;

-- tenancy
create policy org_select on organizations for select using (auth_has_org_role(id, 'field_operator'));

create policy orgm_select on organization_memberships for select
    using (user_id = auth.uid() or auth_has_org_role(organization_id, 'manager'));
create policy orgm_write on organization_memberships for all
    using (auth_has_org_role(organization_id, 'owner')) with check (auth_has_org_role(organization_id, 'owner'));

create policy farms_select on farms for select using (auth_has_farm_role(id, 'field_operator'));
create policy farms_write on farms for all
    using (auth_has_org_role(organization_id, 'manager')) with check (auth_has_org_role(organization_id, 'manager'));

create policy farmm_select on farm_memberships for select
    using (user_id = auth.uid() or auth_has_farm_role(farm_id, 'manager'));
create policy farmm_write on farm_memberships for all
    using (auth_has_farm_role(farm_id, 'manager')) with check (auth_has_farm_role(farm_id, 'manager'));

-- global profile catalogue: readable by any signed-in user, written only by service role
create policy crop_p_read  on crop_profiles            for select to authenticated using (true);
create policy crop_v_read  on crop_profile_versions    for select to authenticated using (true);
create policy soil_p_read  on soil_profiles            for select to authenticated using (true);
create policy soil_v_read  on soil_profile_versions    for select to authenticated using (true);
create policy spec_p_read  on species_profiles         for select to authenticated using (true);
create policy spec_v_read  on species_profile_versions for select to authenticated using (true);
create policy cfg_read     on calc_config_versions     for select to authenticated using (true);

-- farm-scoped operational tables: (table, min role to insert, to update, to delete); select needs any farm role
do $$
declare
    t record;
begin
    for t in select * from (values
        ('blocks',                'manager',        'manager',    'manager'),
        ('zones',                 'manager',        'manager',    'manager'),
        ('pumps',                 'manager',        'manager',    'manager'),
        ('manifolds',             'manager',        'manager',    'manager'),
        ('irrigation_lines',      'manager',        'manager',    'manager'),
        ('pump_manifold_links',   'manager',        'manager',    'manager'),
        ('manifold_line_links',   'manager',        'manager',    'manager'),
        ('zone_irrigation_lines', 'manager',        'manager',    'manager'),
        ('batches',               'manager',        'supervisor', 'manager'),
        ('field_readings',        'field_operator', 'supervisor', 'manager'),
        ('irrigation_events',     'field_operator', 'supervisor', 'manager'),
        ('irrigation_plans',      'supervisor',     'supervisor', 'supervisor'),
        ('storage_baselines',     'supervisor',     'manager',    'manager')
    ) as v(tbl, ins_role, upd_role, del_role)
    loop
        execute format('alter table %I enable row level security', t.tbl);
        execute format('create policy %I on %I for select using (auth_has_farm_role(farm_id, ''field_operator''))',
                       t.tbl || '_sel', t.tbl);
        execute format('create policy %I on %I for insert with check (auth_has_farm_role(farm_id, %L))',
                       t.tbl || '_ins', t.tbl, t.ins_role);
        execute format('create policy %I on %I for update using (auth_has_farm_role(farm_id, %L)) with check (auth_has_farm_role(farm_id, %L))',
                       t.tbl || '_upd', t.tbl, t.upd_role, t.upd_role);
        execute format('create policy %I on %I for delete using (auth_has_farm_role(farm_id, %L))',
                       t.tbl || '_del', t.tbl, t.del_role);
    end loop;
end $$;

-- calculated state: read-only for users. The backend (privileged role) is the only writer.
create policy runs_sel      on calculation_runs        for select using (auth_has_farm_role(farm_id, 'field_operator'));
create policy snapshots_sel on water_balance_snapshots for select using (auth_has_farm_role(farm_id, 'field_operator'));
create policy alerts_sel    on anomaly_alerts          for select using (auth_has_farm_role(farm_id, 'field_operator'));
create policy refs_sel      on run_input_refs          for select
    using (exists (select 1 from calculation_runs r where r.id = run_id and auth_has_farm_role(r.farm_id, 'field_operator')));
create policy transitions_sel on alert_transitions     for select
    using (exists (select 1 from anomaly_alerts a where a.id = alert_id and auth_has_farm_role(a.farm_id, 'field_operator')));

-- users may only acknowledge/resolve (as themselves); the trigger validates the move and updates the alert
create policy transitions_user_ins on alert_transitions for insert
    with check (
        actor_type = 'user' and actor_user_id = auth.uid() and to_status in ('ACKNOWLEDGED', 'RESOLVED')
        and exists (select 1 from anomaly_alerts a where a.id = alert_id and auth_has_farm_role(a.farm_id, 'supervisor'))
    );

-- =====================================================================
-- 10. seed: profile versions + calc config (global; no tenant data)
-- =====================================================================

insert into soil_profiles (code, name) values ('clay', 'Clay'), ('loam', 'Loam'), ('sandy', 'Sandy');

insert into soil_profile_versions
    (soil_profile_id, version, field_capacity_mm, wilting_point_mm, max_daily_drainage_rate_mm,
     readily_available_fraction, runoff_factor)
select p.id, 1, v.fc, v.wp, v.drain, v.raf, v.runoff
  from soil_profiles p
  join (values ('clay', 180, 100, 15, 0.400, 0.200),
               ('loam', 150,  70, 30, 0.500, 0.100),
               ('sandy', 90,  30, 60, 0.600, 0.050)) as v(code, fc, wp, drain, raf, runoff)
    on v.code = p.code;

insert into crop_profiles (code, name, category) values
    ('OIL_PALM',     'Oil Palm',     'perennial_tree'),
    ('CORN',         'Corn',         'annual_row'),
    ('NAPIER_GRASS', 'Napier Grass', 'forage_grass');

insert into crop_profile_versions (crop_profile_id, version, params, notes)
select p.id, 1, v.params::jsonb, 'seed v1; kc values are placeholders pending agronomy review'
  from crop_profiles p
  join (values
    ('OIL_PALM',
     '{"stages":{"mature":{"kc":0.95,"irrigation_cutoff":false}},"heat_threshold_c":38,"root_depth":"deep","canopy":"steady"}'),
    ('CORN',
     '{"stages":{"seedling":{"kc":0.40,"irrigation_cutoff":false},"growing":{"kc":1.15,"irrigation_cutoff":false},"harvest_ready":{"kc":0.60,"irrigation_cutoff":true}},"lifecycle":["seedling","growing","harvest_ready"],"heat_threshold_c":35}'),
    ('NAPIER_GRASS',
     '{"stages":{"seedling":{"kc":0.50,"irrigation_cutoff":false},"growing":{"kc":1.00,"irrigation_cutoff":false},"harvest_ready":{"kc":0.90,"irrigation_cutoff":false}},"use":"livestock_forage","heat_threshold_c":38}')
  ) as v(code, params) on v.code = p.code;

insert into species_profiles (code, name, category) values
    ('CATTLE', 'Cattle (Beef / Dairy)', 'ruminant'),
    ('GOAT',   'Goat',                  'small_ruminant');
insert into species_profile_versions (species_profile_id, version, params, notes)
select id, 1, case code when 'CATTLE' then '{"types":["beef","dairy"]}'::jsonb else '{}'::jsonb end,
       'schema-ready only; no livestock calculations in v1 phase 1'
  from species_profiles;

insert into calc_config_versions (module, version, config, notes) values
    ('water_balance', 1,
     '{"required_inputs":["rainfall_mm","et0_mm"],
       "optional_inputs":["temp_max_c"],
       "sensor_drift_mm":20,
       "irrigation_application_efficiency":1.0,
       "plan_deviation_fraction":0.2,
       "max_opening_gap_days":1}',
     'seed v1; thresholds are defaults pending agronomy review');
