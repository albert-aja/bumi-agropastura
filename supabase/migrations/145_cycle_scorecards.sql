-- Cycle post-mortem scorecard: targets typed per cycle, and the saved plan-against-result cards.
-- subject_id points at aqua_cohorts, batches or animal_groups, so it has no foreign key.

alter table animal_groups
    add column closed_on      date,
    add column sold_weight_kg numeric check (sold_weight_kg > 0);

-- Every change adds a row; the newest one counts.
create table cycle_targets (
    id                   uuid primary key default gen_random_uuid(),
    farm_id              uuid not null references farms(id),
    subject_type         text not null check (subject_type in ('aqua_cohort', 'batch', 'herd')),
    subject_id           uuid not null,
    target_end_on        date,
    target_yield_kg      numeric(14,3) check (target_yield_kg > 0),
    target_survival_pct  numeric(5,2) check (target_survival_pct between 0 and 100),
    target_fcr           numeric(8,3) check (target_fcr > 0),
    target_unit_cost_idr numeric(16,2) check (target_unit_cost_idr > 0),
    set_by               uuid not null,
    created_at           timestamptz not null default clock_timestamp()
);
create index ix_cycle_targets_subject on cycle_targets (farm_id, subject_type, subject_id, created_at desc);

create table cycle_scorecards (
    id                 uuid primary key default gen_random_uuid(),
    farm_id            uuid not null references farms(id),
    subject_type       text not null check (subject_type in ('aqua_cohort', 'batch', 'herd')),
    subject_id         uuid not null,
    subject_label      text not null,
    profile_kind       text check (profile_kind in ('crop', 'species', 'aqua')),
    profile_id         uuid,
    profile_version_id uuid,
    revision           int not null check (revision > 0),
    reason             text check (length(reason) <= 1000),
    started_on         date not null,
    ended_on           date not null,
    metrics            jsonb not null default '[]'::jsonb,
    alerts             jsonb not null default '[]'::jsonb,
    notes              text[] not null default '{}',
    cost               jsonb,
    created_by         uuid,          -- null: made automatically when the cycle closed
    created_at         timestamptz not null default clock_timestamp(),
    unique (subject_type, subject_id, revision),
    check (ended_on >= started_on),
    check (revision = 1 or length(btrim(coalesce(reason, ''))) > 0)
);
create index ix_cycle_scorecards_profile on cycle_scorecards (farm_id, profile_kind, profile_id, ended_on desc);

create trigger trg_cycle_targets_append_only before update or delete on cycle_targets
    for each row execute function forbid_mutation();
create trigger trg_cycle_scorecards_append_only before update or delete on cycle_scorecards
    for each row execute function forbid_mutation();

-- Both can hold cost figures, so a direct read needs a manager.
do $$
declare t text;
begin
    foreach t in array array['cycle_targets', 'cycle_scorecards'] loop
        execute format('alter table %I enable row level security', t);
        execute format('revoke insert, update, delete on %I from authenticated', t);
        execute format('grant select on %I to authenticated', t);
        execute format(
            'create policy %I on %I for select to authenticated using (auth_has_farm_role(farm_id, ''manager'')'
            || ' and auth_has_farm_scope(farm_id, case subject_type when ''aqua_cohort'' then ''aquaculture'''
            || ' when ''batch'' then ''crop'' else ''livestock'' end))',
            t || '_sel', t);
    end loop;
end $$;

call public.apply_api_policies();
