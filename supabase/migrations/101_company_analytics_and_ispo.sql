-- =====================================================================
-- 098_company_analytics_and_ispo.sql
-- Domain Follow-Up #1: Company Analytics & ISPO/RSPO Operational Records.
-- 1. company_whatif_presets (saved what-if scenario presets per org)
-- 2. inv_items.reorder_threshold (nullable low-stock alert threshold)
-- 3. org_digest_schedules & org_digest_deliveries (advisory CSV/PDF digests)
-- 4. crop_treatments PPE checklist + REI columns (nullable, append-only)
-- Advisory-only: zero automated purchasing, work-order execution, or actuation.
-- =====================================================================

-- 1. Saved What-If Scenario Presets
create table company_whatif_presets (
    id              uuid primary key default gen_random_uuid(),
    organization_id uuid not null references organizations(id),
    name            text not null check (length(btrim(name)) between 1 and 120),
    params_json     jsonb not null check (jsonb_typeof(params_json) = 'object'),
    notes           text check (notes is null or length(notes) <= 1000),
    created_by      uuid not null,
    created_at      timestamptz not null default now(),
    archived_at     timestamptz
);

create unique index ux_company_whatif_presets_active_name
    on company_whatif_presets (organization_id, lower(btrim(name)))
    where archived_at is null;

create index ix_company_whatif_presets_org
    on company_whatif_presets (organization_id, created_at desc)
    where archived_at is null;

alter table company_whatif_presets enable row level security;

create policy company_whatif_presets_sel on company_whatif_presets
    for select using (auth_has_org_role(organization_id, 'field_operator'));

revoke insert, update, delete on company_whatif_presets from authenticated;
grant select on company_whatif_presets to authenticated;

-- 2. Low-Stock Reorder Thresholds on inv_items (NULL = no threshold configured)
alter table inv_items
    add column reorder_threshold numeric(14,3)
    check (reorder_threshold is null or reorder_threshold >= 0);

-- 3. Scheduled Advisory Email Digests
create table org_digest_schedules (
    id               uuid primary key default gen_random_uuid(),
    organization_id  uuid not null references organizations(id),
    farm_id          uuid references farms(id),
    name             text not null check (length(btrim(name)) between 1 and 120),
    format           text not null check (format in ('csv', 'pdf')),
    cadence          text not null check (cadence in ('daily', 'weekly')),
    send_hour_local  smallint not null check (send_hour_local between 0 and 23),
    day_of_week      smallint check (day_of_week is null or day_of_week between 1 and 7),
    recipient_emails text[] not null check (cardinality(recipient_emails) > 0),
    enabled          boolean not null default true,
    last_sent_at     timestamptz,
    created_by       uuid not null,
    created_at       timestamptz not null default now(),
    constraint ck_org_digest_weekly_day check (
        (cadence = 'weekly' and day_of_week is not null)
        or (cadence = 'daily' and day_of_week is null)
    )
);

create index ix_org_digest_schedules_org
    on org_digest_schedules (organization_id, created_at desc);

create index ix_org_digest_schedules_due
    on org_digest_schedules (enabled, cadence, send_hour_local)
    where enabled = true;

create table org_digest_deliveries (
    id            uuid primary key default gen_random_uuid(),
    schedule_id   uuid not null references org_digest_schedules(id) on delete cascade,
    sent_at       timestamptz not null default now(),
    status        text not null check (status in ('sent', 'skipped_no_smtp', 'failed')),
    error_message text
);

create index ix_org_digest_deliveries_schedule
    on org_digest_deliveries (schedule_id, sent_at desc);

create trigger trg_org_digest_deliveries_append_only
    before update or delete on org_digest_deliveries
    for each row execute function forbid_mutation();

alter table org_digest_schedules enable row level security;
alter table org_digest_deliveries enable row level security;

create policy org_digest_schedules_sel on org_digest_schedules
    for select using (auth_has_org_role(organization_id, 'field_operator'));

create policy org_digest_deliveries_sel on org_digest_deliveries
    for select using (
        exists (
            select 1
              from org_digest_schedules s
             where s.id = org_digest_deliveries.schedule_id
               and auth_has_org_role(s.organization_id, 'field_operator')
        )
    );

revoke insert, update, delete on org_digest_schedules, org_digest_deliveries from authenticated;
grant select on org_digest_schedules, org_digest_deliveries to authenticated;

-- 4. Expanded ISPO/RSPO Spray Records (nullable for backward compatibility)
alter table crop_treatments
    add column ppe_checklist_json jsonb
        check (ppe_checklist_json is null or jsonb_typeof(ppe_checklist_json) = 'object'),
    add column rei_hours numeric(6,2)
        check (rei_hours is null or rei_hours >= 0),
    add column reentry_allowed_at timestamptz;

call public.apply_api_policies();

