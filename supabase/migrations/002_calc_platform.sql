-- Bumi Agropastura F0 - calculation platform: generic runs/results, config effective dates,
-- zone attribute versions, product profiles, job queue. Advisory only.

-- =====================================================================
-- 1. farms: location (for ET0 / solar inputs later)
-- =====================================================================
alter table farms
    add column latitude    numeric(9,6) check (latitude  between -90 and 90),
    add column longitude   numeric(9,6) check (longitude between -180 and 180),
    add column elevation_m numeric(7,1);

-- =====================================================================
-- 2. calc_config_versions: effective dates + module version
-- =====================================================================
-- trg_calc_config_immutable forbids update; add columns with defaults (no row rewrite semantics issue: defaults only)
alter table calc_config_versions
    add column effective_from date not null default '1970-01-01',
    add column module_version int  not null default 1;
-- existing (first) versions apply to all history; new rows default to 2026-01-01
alter table calc_config_versions alter column effective_from set default '2026-01-01';

-- =====================================================================
-- 3. calculation_runs: generic subject
-- =====================================================================
alter table calculation_runs
    add column module_version int  not null default 1,
    add column subject_type   text not null default 'zone' check (subject_type in (
        'zone','batch','herd','lot','cold_room','device','irrigation_line','pump','farm')),
    add column subject_id     uuid;

alter table calculation_runs disable trigger trg_runs_append_only;
update calculation_runs set subject_id = zone_id where subject_id is null;
alter table calculation_runs enable trigger trg_runs_append_only;

alter table calculation_runs alter column subject_id set not null;
alter table calculation_runs alter column zone_id drop not null;
alter table calculation_runs add constraint ck_runs_zone_subject check (
    (subject_type = 'zone') = (zone_id is not null) and (subject_type <> 'zone' or subject_id = zone_id));

-- zone runs written by v1 code need not name subject_id; fill it from zone_id
create function runs_default_subject() returns trigger language plpgsql as $$
begin
    if new.subject_id is null and new.subject_type = 'zone' then
        new.subject_id := new.zone_id;
    end if;
    return new;
end $$;
create trigger trg_runs_defaults before insert on calculation_runs
    for each row execute function runs_default_subject();

-- supersedes must target a run of the same subject and date (works for non-zone subjects)
create or replace function check_run_supersedes() returns trigger language plpgsql as $$
begin
    if new.supersedes_run_id is not null and not exists (
        select 1 from calculation_runs r
         where r.id = new.supersedes_run_id and r.subject_type = new.subject_type
           and r.subject_id = new.subject_id and r.calc_date = new.calc_date) then
        raise exception 'supersedes_run_id must reference a run of the same subject and date' using errcode = '23514';
    end if;
    return new;
end $$;

create index ix_runs_subject on calculation_runs(subject_type, subject_id, calc_date desc);

-- =====================================================================
-- 4. calculation_results (generic, append-only)
-- =====================================================================
create table calculation_results (
    id                      uuid primary key default gen_random_uuid(),
    run_id                  uuid not null unique references calculation_runs(id),
    farm_id                 uuid not null references farms(id),
    module_key              text not null,
    subject_type            text not null,
    subject_id              uuid not null,
    period_start            timestamptz not null,
    period_end              timestamptz not null,
    acceptance_status       text not null check (acceptance_status in ('accepted', 'incomplete')),
    is_latest_accepted      boolean not null default false,
    outputs                 jsonb not null default '{}'::jsonb,
    flags                   jsonb not null default '{}'::jsonb,
    completeness            jsonb not null default '{}'::jsonb,
    calculation_trace_json  jsonb not null default '[]'::jsonb,
    created_at              timestamptz not null default now(),
    check (period_end > period_start)
);
-- one latest accepted result per module/subject/period, regardless of module version
create unique index ux_results_latest on calculation_results
    (module_key, subject_type, subject_id, period_start, period_end) where is_latest_accepted;
create index ix_results_subject on calculation_results(subject_type, subject_id, period_start desc);

create function results_set_latest() returns trigger language plpgsql as $$
begin
    if new.acceptance_status = 'accepted' then
        update calculation_results set is_latest_accepted = false
         where module_key = new.module_key and subject_type = new.subject_type and subject_id = new.subject_id
           and period_start = new.period_start and period_end = new.period_end and is_latest_accepted;
        new.is_latest_accepted := true;
    else
        new.is_latest_accepted := false;
    end if;
    return new;
end $$;
create trigger trg_results_latest before insert on calculation_results
    for each row execute function results_set_latest();

create function results_guard_update() returns trigger language plpgsql as $$
begin
    if tg_op = 'DELETE' then
        raise exception 'results cannot be deleted' using errcode = '55000';
    end if;
    if (to_jsonb(new) - 'is_latest_accepted') is distinct from (to_jsonb(old) - 'is_latest_accepted')
       or (new.is_latest_accepted and not old.is_latest_accepted) then
        raise exception 'results are immutable except demotion of is_latest_accepted' using errcode = '55000';
    end if;
    return new;
end $$;
create trigger trg_results_guard before update or delete on calculation_results
    for each row execute function results_guard_update();

-- =====================================================================
-- 5. zone_attribute_versions (effective-dated exposure / cover)
-- =====================================================================
create table zone_attribute_versions (
    id              uuid primary key default gen_random_uuid(),
    farm_id         uuid not null references farms(id),
    zone_id         uuid not null,
    effective_from  date not null,
    exposure_index  numeric(5,3) not null check (exposure_index > 0),
    f_cover         numeric(4,3) not null check (f_cover between 0 and 1),
    notes           text,
    created_by      uuid,
    created_at      timestamptz not null default now(),
    unique (zone_id, effective_from),
    foreign key (zone_id, farm_id) references zones(id, farm_id)
);
create trigger trg_zone_attr_immutable before update or delete on zone_attribute_versions
    for each row execute function forbid_mutation();

-- =====================================================================
-- 6. product profiles (global catalogue, versioned, no seed)
-- =====================================================================
create table product_profiles (
    id        uuid primary key default gen_random_uuid(),
    code      text not null unique,
    name      text not null,
    category  text
);
create table product_profile_versions (
    id                  uuid primary key default gen_random_uuid(),
    product_profile_id  uuid not null references product_profiles(id),
    version             int  not null,
    params              jsonb not null default '{}'::jsonb,
    notes               text,
    created_at          timestamptz not null default now(),
    unique (product_profile_id, version)
);
create trigger trg_product_versions_immutable before update or delete on product_profile_versions
    for each row execute function forbid_mutation();

-- =====================================================================
-- 7. calc_jobs (queue)
-- =====================================================================
create table calc_jobs (
    id            bigserial primary key,
    farm_id       uuid not null references farms(id),
    module_key    text not null,
    subject_type  text not null,
    subject_id    uuid not null,
    period_date   date not null,
    origin_date   date not null,
    reason        text not null check (reason in ('nightly','late_data','cascade','dependency','manual')),
    status        text not null default 'pending' check (status in ('pending','running','done','failed')),
    attempts      int  not null default 0,
    last_error    text,
    run_id        uuid,
    created_at    timestamptz not null default now(),
    started_at    timestamptz,
    finished_at   timestamptz
);
-- Dedupe only queued work: a running job may already have read old inputs, so a newer enqueue must not be
-- swallowed by it. Runs of one zone are serialised by RunService's advisory lock.
create unique index ux_calc_jobs_live on calc_jobs(module_key, subject_type, subject_id, period_date)
    where status = 'pending';
create index ix_calc_jobs_status on calc_jobs(status, created_at);

-- =====================================================================
-- 8. RLS
-- =====================================================================
alter table calculation_results      enable row level security;
alter table zone_attribute_versions  enable row level security;
alter table product_profiles         enable row level security;
alter table product_profile_versions enable row level security;
alter table calc_jobs                enable row level security;

create policy results_sel  on calculation_results     for select using (auth_has_farm_role(farm_id, 'field_operator'));
create policy zattr_sel    on zone_attribute_versions for select using (auth_has_farm_role(farm_id, 'field_operator'));
create policy zattr_ins    on zone_attribute_versions for insert with check (auth_has_farm_role(farm_id, 'manager'));
create policy calc_jobs_sel on calc_jobs              for select using (auth_has_farm_role(farm_id, 'field_operator'));
create policy prod_p_read  on product_profiles         for select to authenticated using (true);
create policy prod_v_read  on product_profile_versions for select to authenticated using (true);
