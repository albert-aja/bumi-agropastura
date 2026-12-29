-- =====================================================================
-- 104_aqua_health_visits.sql
-- PR G: Append-only aquaculture health visit records (observational /
-- non-diagnostic only — no automated veterinary diagnoses).
-- Protects historical visits with forbid_mutation() and read-only RLS.
-- =====================================================================

create table aqua_health_visits (
    id                         uuid primary key default gen_random_uuid(),
    farm_id                    uuid not null references farms(id),
    water_unit_id              uuid not null,
    cohort_id                  uuid,
    visited_at                 timestamptz not null,
    visitor_name               text not null check (length(btrim(visitor_name)) between 1 and 160),
    visit_type                 text not null check (visit_type in (
        'routine_check', 'mortality_investigation', 'water_incident',
        'treatment_followup', 'biosecurity', 'other')),
    observations               text check (observations is null or length(observations) <= 2000),
    non_diagnostic_notes       text check (non_diagnostic_notes is null or length(non_diagnostic_notes) <= 2000),
    recommended_actions        text check (recommended_actions is null or length(recommended_actions) <= 2000),
    treatment_withdrawal_days  integer check (treatment_withdrawal_days is null or treatment_withdrawal_days >= 0),
    recorded_by                uuid not null,
    created_at                 timestamptz not null default now(),
    foreign key (water_unit_id, farm_id) references water_units(id, farm_id),
    foreign key (cohort_id, farm_id) references aqua_cohorts(id, farm_id)
);

create index ix_aqua_health_visits_unit_time
    on aqua_health_visits (water_unit_id, visited_at desc);

create index ix_aqua_health_visits_cohort_time
    on aqua_health_visits (cohort_id, visited_at desc)
    where cohort_id is not null;

create index ix_aqua_health_visits_farm_time
    on aqua_health_visits (farm_id, visited_at desc);

create trigger trg_aqua_health_visits_append_only
    before update or delete on aqua_health_visits
    for each row execute function forbid_mutation();

alter table aqua_health_visits enable row level security;

create policy aqua_health_visits_sel on aqua_health_visits
    for select to authenticated
    using (
        auth_has_farm_role(farm_id, 'field_operator')
        and auth_has_farm_scope(farm_id, 'aquaculture')
    );

revoke insert, update, delete on aqua_health_visits from authenticated;
grant select on aqua_health_visits to authenticated;

call public.apply_api_policies();
