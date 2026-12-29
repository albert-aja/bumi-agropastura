-- =====================================================================
-- 098_pond_prep_logs.sql
-- Quick Wins PR A: Append-only pond preparation log per water unit.
-- Advisory/records only: no pump, valve, aerator, or feeder control.
-- =====================================================================

create table aqua_pond_prep_logs (
    id                 uuid primary key default gen_random_uuid(),
    farm_id            uuid not null references farms(id),
    water_unit_id      uuid not null,
    previous_cohort_id uuid,
    next_cohort_id     uuid,
    activity_type      text not null check (activity_type in (
        'drying', 'liming', 'water_exchange', 'fertilizing', 'disinfection', 'other')),
    performed_at       timestamptz not null,
    quantity           numeric check (quantity >= 0),
    uom                text check (uom is null or (btrim(uom) <> '' and length(uom) <= 32)),
    water_exchange_pct numeric check (water_exchange_pct between 0 and 100),
    notes              text check (length(notes) <= 2000),
    recorded_by        uuid not null,
    created_at         timestamptz not null default now(),
    foreign key (water_unit_id, farm_id) references water_units(id, farm_id),
    foreign key (previous_cohort_id, farm_id) references aqua_cohorts(id, farm_id),
    foreign key (next_cohort_id, farm_id) references aqua_cohorts(id, farm_id),
    check (previous_cohort_id is null or next_cohort_id is null or previous_cohort_id <> next_cohort_id)
);

create index ix_aqua_pond_prep_logs_unit_time
    on aqua_pond_prep_logs (water_unit_id, performed_at desc);

create index ix_aqua_pond_prep_logs_farm_time
    on aqua_pond_prep_logs (farm_id, performed_at desc);

create trigger trg_aqua_pond_prep_logs_append_only
    before update or delete on aqua_pond_prep_logs
    for each row execute function forbid_mutation();

alter table aqua_pond_prep_logs enable row level security;

create policy aqua_pond_prep_logs_sel on aqua_pond_prep_logs
    for select to authenticated
    using (
        auth_has_farm_role(farm_id, 'field_operator')
        and auth_has_farm_scope(farm_id, 'aquaculture')
    );

revoke insert, update, delete on aqua_pond_prep_logs from authenticated;
grant select on aqua_pond_prep_logs to authenticated;

call public.apply_api_policies();
