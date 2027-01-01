-- =====================================================================
-- 152_profile_calibration_proposals.sql
-- Advisory self-calibrating profile diff proposals (§4.3 Part B).
--
-- Strictly advisory & immutable:
--   * Never mutates existing *_profile_versions, calc_config_versions,
--     calculation_runs, inv_ledger, or historical costing.batch@1 rows.
--   * Proposals only suggest a candidate immutable *_profile_version row
--     for explicit manager approval; never auto-publish or rebind active
--     batch/cohort/herd assignments.
--   * Insufficient samples or missing predictions/actuals emit no proposal.
-- =====================================================================

create table if not exists profile_calibration_proposals (
    id                       uuid primary key default gen_random_uuid(),
    organization_id          uuid not null references organizations(id),
    farm_id                  uuid references farms(id),
    domain                   text not null check (domain in ('crop', 'soil', 'species', 'aqua')),
    profile_id               uuid not null,
    base_version_id          uuid not null,
    base_version_no          int not null check (base_version_no >= 1),
    module_key               text not null check (length(btrim(module_key)) between 1 and 80),
    source_run_id            uuid references calculation_runs(id),
    sample_count             int not null check (sample_count >= 0),
    min_sample_threshold     int not null check (min_sample_threshold >= 1),
    mean_error               numeric(14,4),
    mean_error_pct           numeric(10,4),
    divergence_threshold_pct numeric(10,4) not null check (divergence_threshold_pct >= 0),
    current_params           jsonb not null default '{}'::jsonb,
    proposed_params          jsonb not null default '{}'::jsonb,
    diff_summary             jsonb not null default '[]'::jsonb,
    confidence_note          text not null check (length(btrim(confidence_note)) between 1 and 500),
    is_placeholder           boolean not null default false,
    status                   text not null default 'pending' check (status in ('pending', 'approved', 'dismissed')),
    minted_version_id        uuid,
    minted_version_no        int,
    decision_note            text check (decision_note is null or length(btrim(decision_note)) <= 500),
    decided_by               uuid,
    decided_at               timestamptz,
    created_by               uuid,
    created_at               timestamptz not null default now(),
    check (status = 'pending' or decided_at is not null),
    check (status <> 'approved' or minted_version_id is not null)
);

create unique index if not exists ux_profile_calibration_pending
    on profile_calibration_proposals (organization_id, domain, profile_id, base_version_id, module_key)
    where status = 'pending';

create index if not exists ix_profile_calibration_org_status
    on profile_calibration_proposals (organization_id, status, created_at desc);

-- Append-only audit trail for every proposal creation, approval, and dismissal
create table if not exists profile_calibration_audit (
    id                uuid primary key default gen_random_uuid(),
    organization_id   uuid not null references organizations(id),
    proposal_id       uuid not null references profile_calibration_proposals(id),
    action            text not null check (action in ('proposed', 'approved', 'dismissed')),
    idempotency_key   text check (idempotency_key is null or length(btrim(idempotency_key)) between 1 and 128),
    actor_id          uuid,
    note              text check (note is null or length(btrim(note)) <= 500),
    minted_version_id uuid,
    minted_version_no int,
    created_at        timestamptz not null default now()
);

create unique index if not exists ux_profile_calibration_audit_idem
    on profile_calibration_audit (organization_id, action, idempotency_key)
    where idempotency_key is not null;

create index if not exists ix_profile_calibration_audit_proposal
    on profile_calibration_audit (proposal_id, created_at desc);

drop trigger if exists trg_profile_calibration_audit_immutable on profile_calibration_audit;
create trigger trg_profile_calibration_audit_immutable
    before update or delete on profile_calibration_audit
    for each row execute function forbid_mutation();

-- RLS: manager+ only for both proposals and audit trail
alter table profile_calibration_proposals enable row level security;
alter table profile_calibration_audit enable row level security;

drop policy if exists profile_calibration_proposals_sel on profile_calibration_proposals;
create policy profile_calibration_proposals_sel on profile_calibration_proposals
    for select to authenticated
    using (auth_has_org_role(organization_id, 'manager'));

drop policy if exists profile_calibration_audit_sel on profile_calibration_audit;
create policy profile_calibration_audit_sel on profile_calibration_audit
    for select to authenticated
    using (auth_has_org_role(organization_id, 'manager'));

revoke insert, update, delete on profile_calibration_proposals, profile_calibration_audit from authenticated;
grant select on profile_calibration_proposals, profile_calibration_audit to authenticated;

call public.apply_api_policies();
