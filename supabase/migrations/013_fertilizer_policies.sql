-- =====================================================================
-- 013_fertilizer_policies.sql
-- QA release limits and nitrogen loss per organization. Append-only versions;
-- no row means the built-in default. Uses a free number: needs only 011 and older.
-- =====================================================================
create table fertilizer_policy_versions (
    id                  uuid primary key default gen_random_uuid(),
    organization_id     uuid not null references organizations(id),
    version             int not null check (version > 0),
    effective_from      date not null,
    min_days_solid      int not null check (min_days_solid between 1 and 365),
    min_days_liquid     int not null check (min_days_liquid between 1 and 365),
    max_temperature_c   numeric(5,2) not null check (max_temperature_c between 20 and 80),
    max_moisture_pct    numeric(5,2) not null check (max_moisture_pct between 10 and 95),
    max_cn_ratio        numeric(5,2) not null check (max_cn_ratio between 5 and 60),
    n_loss_pct_solid    numeric(5,2) not null check (n_loss_pct_solid between 0 and 90),
    n_loss_pct_liquid   numeric(5,2) not null check (n_loss_pct_liquid between 0 and 90),
    reviewer_name       text check (reviewer_name is null or length(btrim(reviewer_name)) between 1 and 120),
    reviewed_on         date,
    note                text check (note is null or length(note) <= 1000),
    created_by          uuid not null,
    created_at          timestamptz not null default now(),
    unique (organization_id, version),
    constraint ck_fert_policy_review check ((reviewer_name is null) = (reviewed_on is null))
);

create trigger trg_fertilizer_policy_versions_append_only before update or delete on fertilizer_policy_versions
    for each row execute function forbid_mutation();

alter table fertilizer_policy_versions enable row level security;
create policy fertilizer_policy_versions_sel on fertilizer_policy_versions for select
    using (auth_has_org_role(organization_id, 'field_operator'));
grant select on fertilizer_policy_versions to authenticated;

alter table fertilizer_lot_transitions
    add column policy_version_id uuid references fertilizer_policy_versions(id);
