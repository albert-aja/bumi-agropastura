-- =====================================================================
-- 135_contractor_jobs.sql
-- Contractor (borongan) job records, append-only photo-backed progress
-- logs, supervisor sign-off decisions, and sign-off-before-expense link
-- on farm_expenses.
-- Record-only — ZERO banking, ZERO payment execution, ZERO disbursement.
-- Missing quantities and agreed amounts stay NULL (never coerced to 0).
-- =====================================================================

-- 1. Contractor (borongan) job header
-- Contractor identity is snapshotted at creation so field operators can read
-- jobs under bumi_api without joining crew_workers (which is supervisor+ and
-- holds daily_rate_idr).
create table contractor_jobs (
    id                   uuid primary key default gen_random_uuid(),
    farm_id              uuid not null references farms(id),
    job_code             text not null check (length(btrim(job_code)) between 1 and 40),
    contractor_worker_id uuid not null,
    contractor_code      text not null check (length(btrim(contractor_code)) between 1 and 40),
    contractor_name      text not null check (length(btrim(contractor_name)) between 1 and 120),
    contractor_company   text check (contractor_company is null or length(btrim(contractor_company)) <= 120),
    work_type            text not null check (work_type in ('clearing', 'pruning', 'weeding', 'dredging', 'other')),
    title                text not null check (length(btrim(title)) between 1 and 160),
    description          text check (description is null or length(description) <= 2000),
    target_type          text not null default 'farm' check (target_type in ('farm', 'block', 'zone', 'water_unit')),
    block_id             uuid,
    zone_id              uuid,
    water_unit_id        uuid,
    planned_quantity     numeric(14,3) check (planned_quantity is null or planned_quantity > 0),
    uom_code             text references uom_definitions(code),
    agreed_amount_idr    numeric(16,2) check (agreed_amount_idr is null or agreed_amount_idr >= 0),
    currency             text not null default 'IDR',
    start_date           date not null,
    due_date             date check (due_date is null or due_date >= start_date),
    status               text not null default 'open' check (status in ('open', 'in_progress', 'signed_off', 'cancelled')),
    work_order_id        uuid references work_orders(id),
    created_by           uuid not null,
    created_at           timestamptz not null default now(),
    unique (farm_id, job_code),
    unique (id, farm_id),
    foreign key (contractor_worker_id, farm_id) references crew_workers(id, farm_id),
    foreign key (block_id, farm_id) references blocks(id, farm_id),
    foreign key (zone_id, farm_id) references zones(id, farm_id),
    foreign key (water_unit_id, farm_id) references water_units(id, farm_id),
    check ((planned_quantity is null and uom_code is null)
        or (planned_quantity is not null and uom_code is not null)),
    check (
        (target_type = 'farm'       and block_id is null and zone_id is null and water_unit_id is null) or
        (target_type = 'block'      and block_id is not null and zone_id is null and water_unit_id is null) or
        (target_type = 'zone'       and zone_id is not null and block_id is null and water_unit_id is null) or
        (target_type = 'water_unit' and water_unit_id is not null and block_id is null and zone_id is null)
    )
);

create index ix_contractor_jobs_farm_status
    on contractor_jobs (farm_id, status, start_date desc);
create index ix_contractor_jobs_farm_worker
    on contractor_jobs (farm_id, contractor_worker_id);

create or replace function check_contractor_job_insert()
returns trigger language plpgsql as $$
declare
    v_kind text;
begin
    select worker_kind into v_kind
      from crew_workers
     where id = new.contractor_worker_id
       and farm_id = new.farm_id;
    if v_kind is distinct from 'contractor' then
        raise exception 'contractor_worker_id must reference a worker with worker_kind = contractor'
            using errcode = '23514';
    end if;

    if new.work_order_id is not null and not exists (
        select 1 from work_orders where id = new.work_order_id and farm_id = new.farm_id
    ) then
        raise exception 'work_order_id does not belong to farm %', new.farm_id
            using errcode = '23503';
    end if;

    return new;
end;
$$;

create trigger trg_contractor_jobs_insert
    before insert on contractor_jobs
    for each row execute function check_contractor_job_insert();

create or replace function guard_contractor_job()
returns trigger language plpgsql as $$
begin
    if tg_op = 'DELETE' then
        raise exception 'contractor jobs cannot be deleted' using errcode = '55000';
    end if;
    if old.status in ('signed_off', 'cancelled') then
        raise exception 'contractor job in status % cannot be modified', old.status using errcode = '55000';
    end if;
    if new.farm_id is distinct from old.farm_id
       or new.job_code is distinct from old.job_code
       or new.contractor_worker_id is distinct from old.contractor_worker_id
       or new.work_type is distinct from old.work_type
       or new.created_by is distinct from old.created_by
       or new.created_at is distinct from old.created_at then
        raise exception 'contractor job identity fields are immutable' using errcode = '55000';
    end if;
    return new;
end;
$$;

create trigger trg_contractor_jobs_guard
    before update or delete on contractor_jobs
    for each row execute function guard_contractor_job();

-- 2. Append-only progress logs (client-chosen id for offline mobile sync)
create table contractor_job_progress (
    id                 uuid primary key,
    farm_id            uuid not null references farms(id),
    job_id             uuid not null,
    progress_date      date not null,
    progress_pct       numeric(5,2) not null check (progress_pct >= 0 and progress_pct <= 100),
    completed_quantity numeric(14,3) check (completed_quantity is null or completed_quantity >= 0),
    note               text not null check (length(btrim(note)) between 1 and 1000),
    recorded_by        uuid not null,
    created_at         timestamptz not null default now(),
    unique (id, farm_id),
    foreign key (job_id, farm_id) references contractor_jobs(id, farm_id)
);

create index ix_contractor_job_progress_job
    on contractor_job_progress (farm_id, job_id, progress_date desc, created_at desc);

create trigger trg_contractor_job_progress_append_only
    before update or delete on contractor_job_progress
    for each row execute function forbid_mutation();

create or replace function check_contractor_job_progress_open()
returns trigger language plpgsql as $$
declare
    v_status text;
begin
    select status into v_status
      from contractor_jobs
     where id = new.job_id
       and farm_id = new.farm_id;
    if v_status not in ('open', 'in_progress') then
        raise exception 'cannot record progress for contractor job in status %', v_status
            using errcode = '55000';
    end if;
    return new;
end;
$$;

create trigger trg_contractor_job_progress_job_open
    before insert on contractor_job_progress
    for each row execute function check_contractor_job_progress_open();

-- 3. Append-only supervisor sign-off decisions
create table contractor_job_signoffs (
    id              uuid primary key default gen_random_uuid(),
    farm_id         uuid not null references farms(id),
    job_id          uuid not null,
    decision        text not null check (decision in ('approved', 'rejected')),
    note            text not null check (length(btrim(note)) between 1 and 1000),
    no_photo_reason text check (no_photo_reason is null or length(btrim(no_photo_reason)) between 1 and 500),
    photo_count     int not null default 0 check (photo_count >= 0),
    self_signed     boolean not null default false,
    decided_by      uuid not null,
    decided_at      timestamptz not null default now(),
    foreign key (job_id, farm_id) references contractor_jobs(id, farm_id),
    check (decision = 'rejected' or photo_count > 0 or no_photo_reason is not null)
);

create unique index ux_contractor_job_signoffs_approved
    on contractor_job_signoffs (job_id) where decision = 'approved';
create index ix_contractor_job_signoffs_job
    on contractor_job_signoffs (farm_id, job_id, decided_at desc);

create trigger trg_contractor_job_signoffs_append_only
    before update or delete on contractor_job_signoffs
    for each row execute function forbid_mutation();

-- 4. Allow photos of contractor progress entries
alter table attachments drop constraint attachments_subject_type_check;
alter table attachments add constraint attachments_subject_type_check check (subject_type in (
    'work_order', 'field_report', 'fire_stop', 'mill_ticket', 'trip_paper', 'contractor_progress'
));

-- 5. Link farm_expenses to signed-off contractor jobs (defense-in-depth)
alter table farm_expenses add column if not exists contractor_job_id uuid;
alter table farm_expenses drop constraint if exists fk_farm_expenses_contractor_job;
alter table farm_expenses add constraint fk_farm_expenses_contractor_job
    foreign key (contractor_job_id, farm_id) references contractor_jobs(id, farm_id);
create index if not exists ix_farm_expenses_contractor_job
    on farm_expenses (farm_id, contractor_job_id) where contractor_job_id is not null;

create or replace function check_farm_expense_contractor_job_signed_off()
returns trigger language plpgsql as $$
begin
    if new.contractor_job_id is not null and not new.voided then
        if not exists (
            select 1
              from contractor_jobs j
              join contractor_job_signoffs s
                on s.job_id = j.id
               and s.farm_id = j.farm_id
             where j.id = new.contractor_job_id
               and j.farm_id = new.farm_id
               and j.status = 'signed_off'
               and s.decision = 'approved'
        ) then
            raise exception 'contractor job must be signed off before recording an expense'
                using errcode = '55000';
        end if;
    end if;
    return new;
end;
$$;

create trigger trg_farm_expenses_contractor_job_signed_off
    before insert on farm_expenses
    for each row execute function check_farm_expense_contractor_job_signed_off();

-- Append contractor_job_id at the end so create or replace view succeeds cleanly.
create or replace view current_farm_expenses with (security_invoker = true) as
    select e.id,
           e.farm_id,
           e.expense_date,
           e.category,
           e.target_type,
           e.block_id,
           e.zone_id,
           e.batch_id,
           e.group_id,
           e.description,
           e.vendor_name,
           e.amount_idr,
           e.currency,
           e.receipt_ref,
           e.note,
           e.recorded_by,
           e.created_at,
           e.corrects_id,
           e.voided,
           e.contractor_job_id
      from farm_expenses e
     where not e.voided
       and not exists (select 1 from farm_expenses c where c.corrects_id = e.id);

grant select on current_farm_expenses to authenticated, bumi_api;

-- 6. Row-level security (all writes go through the Java API under bumi_api)
alter table contractor_jobs         enable row level security;
alter table contractor_job_progress enable row level security;
alter table contractor_job_signoffs enable row level security;

create policy contractor_jobs_sel on contractor_jobs
    for select to authenticated using (auth_has_farm_role(farm_id, 'supervisor'));
create policy contractor_jobs_api_sel on contractor_jobs
    for select to bumi_api using (auth_has_farm_role(farm_id, 'field_operator'));
create policy contractor_jobs_api_ins on contractor_jobs
    for insert to bumi_api with check (auth_has_farm_role(farm_id, 'supervisor'));
create policy contractor_jobs_api_upd on contractor_jobs
    for update to bumi_api using (auth_has_farm_role(farm_id, 'supervisor'))
    with check (auth_has_farm_role(farm_id, 'supervisor'));

create policy contractor_job_progress_sel on contractor_job_progress
    for select using (auth_has_farm_role(farm_id, 'field_operator'));
create policy contractor_job_progress_api_ins on contractor_job_progress
    for insert to bumi_api with check (auth_has_farm_role(farm_id, 'field_operator'));

create policy contractor_job_signoffs_sel on contractor_job_signoffs
    for select using (auth_has_farm_role(farm_id, 'field_operator'));
create policy contractor_job_signoffs_api_ins on contractor_job_signoffs
    for insert to bumi_api with check (auth_has_farm_role(farm_id, 'supervisor'));

revoke insert, update, delete on contractor_jobs, contractor_job_progress, contractor_job_signoffs from authenticated;
grant select on contractor_jobs, contractor_job_progress, contractor_job_signoffs to authenticated;

call public.apply_api_policies();

