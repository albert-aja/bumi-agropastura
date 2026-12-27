-- Aquaculture profile change audit: append-only log of explicit cohort profile version moves.
-- Global starter profiles stay read-only; organizations copy one and add versions to their own copy.

create table aqua_cohort_profile_changes (
    id              uuid primary key default gen_random_uuid(),
    farm_id         uuid not null references farms(id),
    cohort_id       uuid not null,
    from_version_id uuid not null references aqua_profile_versions(id),
    to_version_id   uuid not null references aqua_profile_versions(id),
    reason          text not null check (btrim(reason) <> '' and length(reason) <= 500),
    changed_by      uuid not null,
    created_at      timestamptz not null default now(),
    foreign key (cohort_id, farm_id) references aqua_cohorts(id, farm_id),
    check (from_version_id <> to_version_id)
);

create index ix_aqua_cohort_profile_changes_cohort
    on aqua_cohort_profile_changes (cohort_id, created_at desc);

create trigger trg_aqua_cohort_profile_changes_append_only
    before update or delete on aqua_cohort_profile_changes
    for each row execute function forbid_mutation();

-- Read-only RLS (the backend writes; its role bypasses RLS).
alter table aqua_cohort_profile_changes enable row level security;
create policy aqua_cohort_profile_changes_sel on aqua_cohort_profile_changes
    for select to authenticated
    using (auth_has_farm_role(farm_id, 'field_operator')
           and auth_has_farm_scope(farm_id, 'aquaculture'));
grant select on aqua_cohort_profile_changes to authenticated;
