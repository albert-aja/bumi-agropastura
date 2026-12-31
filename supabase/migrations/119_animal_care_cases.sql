-- =====================================================================
-- 119_animal_care_cases.sql
-- Sick Animal Care Plans & Worker Treatment Guides (append-only).
-- Vet / supervisor authored care plans only; the system never diagnoses
-- or prescribes medication. Status transitions, updated instructions,
-- and later work-order links are append-only events.
-- =====================================================================

create table if not exists lvs_care_cases (
    id                 uuid primary key default gen_random_uuid(),
    organization_id    uuid not null references organizations(id),
    farm_id            uuid not null references farms(id),
    animal_id          uuid,
    group_id           uuid,
    condition_name     text not null check (length(btrim(condition_name)) between 1 and 200),
    severity           text not null check (severity in ('mild', 'moderate', 'critical')),
    care_instructions  text not null check (length(btrim(care_instructions)) between 1 and 4000),
    isolation_required boolean not null default false,
    vet_visit_id       uuid references vet_visits(id),
    quarantine_hold_id uuid references quarantine_holds(id),
    work_order_id      uuid references work_orders(id),
    opened_on          date not null,
    opened_by          uuid not null,
    created_at         timestamptz not null default now(),
    unique (id, farm_id),
    constraint ck_lvs_care_cases_target check (animal_id is not null or group_id is not null),
    foreign key (animal_id, farm_id) references lvs_animals(id, farm_id),
    foreign key (group_id, farm_id) references animal_groups(id, farm_id)
);

create index if not exists ix_lvs_care_cases_farm_opened
    on lvs_care_cases (farm_id, opened_on desc, created_at desc);

create index if not exists ix_lvs_care_cases_animal
    on lvs_care_cases (farm_id, animal_id) where animal_id is not null;

create index if not exists ix_lvs_care_cases_group
    on lvs_care_cases (farm_id, group_id) where group_id is not null;

create trigger trg_lvs_care_cases_append_only
    before update or delete on lvs_care_cases
    for each row execute function forbid_mutation();

create table if not exists lvs_care_case_events (
    id                   uuid primary key default gen_random_uuid(),
    seq                  bigserial not null,
    care_case_id         uuid not null,
    farm_id              uuid not null references farms(id),
    status               text not null check (status in ('active', 'recovering', 'cleared', 'deceased')),
    note                 text check (note is null or length(note) <= 2000),
    updated_instructions text check (updated_instructions is null or length(btrim(updated_instructions)) between 1 and 4000),
    work_order_id        uuid references work_orders(id),
    recorded_by          uuid not null,
    recorded_at          timestamptz not null default now(),
    foreign key (care_case_id, farm_id) references lvs_care_cases(id, farm_id)
);

create index if not exists ix_lvs_care_case_events_case_time
    on lvs_care_case_events (care_case_id, recorded_at desc, seq desc);

create trigger trg_lvs_care_case_events_append_only
    before update or delete on lvs_care_case_events
    for each row execute function forbid_mutation();

create or replace view current_lvs_care_cases with (security_invoker = true) as
select
    c.id,
    c.organization_id,
    c.farm_id,
    c.animal_id,
    a.tag as animal_tag,
    coalesce(c.group_id, a.group_id) as group_id,
    g.code as group_code,
    g.name as group_name,
    p.name as pen_name,
    c.condition_name,
    c.severity,
    coalesce(li.updated_instructions, c.care_instructions) as care_instructions,
    c.isolation_required,
    c.vet_visit_id,
    c.quarantine_hold_id,
    coalesce(lw.work_order_id, c.work_order_id) as work_order_id,
    wo.status as work_order_status,
    c.opened_on,
    c.opened_by,
    c.created_at,
    coalesce(le.status, 'active') as status,
    le.note as latest_note,
    le.recorded_by as last_recorded_by,
    coalesce(le.recorded_at, c.created_at) as last_recorded_at,
    (
        (qh.id is not null and qh.released_at is null)
        or exists (
            select 1
              from quarantine_holds qh2
             where qh2.farm_id = c.farm_id
               and qh2.group_id = coalesce(c.group_id, a.group_id)
               and qh2.released_at is null
        )
    ) as quarantine_active,
    (
        select max(d.until_date)
          from (
              select ((e.observed_at at time zone f.timezone)::date + e.withdrawal_days) as until_date
                from livestock_events e
               where e.farm_id = c.farm_id
                 and e.event_type = 'treatment'
                 and e.withdrawal_days is not null
                 and e.withdrawal_days > 0
                 and (
                     (c.animal_id is not null and (e.animal_id = c.animal_id or (e.group_id = a.group_id and e.animal_id is null)))
                     or (c.animal_id is null and e.group_id = c.group_id)
                 )
              union all
              select (v.visit_date + v.withdrawal_days) as until_date
                from current_vet_visits v
               where v.farm_id = c.farm_id
                 and v.withdrawal_days is not null
                 and v.withdrawal_days > 0
                 and (
                     (c.animal_id is not null and (v.animal_id = c.animal_id or (v.group_id = a.group_id and v.animal_id is null)))
                     or (c.animal_id is null and v.group_id = c.group_id)
                     or (c.vet_visit_id is not null and v.id = c.vet_visit_id)
                 )
          ) d
         where d.until_date >= (now() at time zone f.timezone)::date
    ) as withdrawal_until_date
  from lvs_care_cases c
  join farms f on f.id = c.farm_id
  left join lvs_animals a on a.id = c.animal_id and a.farm_id = c.farm_id
  left join animal_groups g on g.id = coalesce(c.group_id, a.group_id) and g.farm_id = c.farm_id
  left join livestock_pens p on p.id = g.pen_id and p.farm_id = g.farm_id
  left join quarantine_holds qh on qh.id = c.quarantine_hold_id and qh.farm_id = c.farm_id
  left join lateral (
      select e.status, e.note, e.recorded_by, e.recorded_at
        from lvs_care_case_events e
       where e.care_case_id = c.id and e.farm_id = c.farm_id
       order by e.recorded_at desc, e.seq desc
       limit 1
  ) le on true
  left join lateral (
      select e.updated_instructions
        from lvs_care_case_events e
       where e.care_case_id = c.id and e.farm_id = c.farm_id
         and e.updated_instructions is not null
       order by e.recorded_at desc, e.seq desc
       limit 1
  ) li on true
  left join lateral (
      select e.work_order_id
        from lvs_care_case_events e
       where e.care_case_id = c.id and e.farm_id = c.farm_id
         and e.work_order_id is not null
       order by e.recorded_at desc, e.seq desc
       limit 1
  ) lw on true
  left join work_orders wo on wo.id = coalesce(lw.work_order_id, c.work_order_id) and wo.farm_id = c.farm_id;

alter table lvs_care_cases       enable row level security;
alter table lvs_care_case_events enable row level security;

create policy lvs_care_cases_sel on lvs_care_cases for select
    using (auth_has_farm_role(farm_id, 'field_operator'));

create policy lvs_care_case_events_sel on lvs_care_case_events for select
    using (auth_has_farm_role(farm_id, 'field_operator'));

call public.apply_api_policies();
