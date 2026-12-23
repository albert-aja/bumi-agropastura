-- =====================================================================
-- 010_field_operations.sql
-- Mobile Phase 2: work orders + checklists, configurable field reports and
-- inspections, and photo attachment metadata (bytes live outside the DB).
-- All writes go through the Java API; RLS grants read only.
-- =====================================================================

create table work_orders (
    id              uuid primary key default gen_random_uuid(),
    farm_id         uuid not null references farms(id),
    zone_id         uuid references zones(id),
    title           text not null check (length(btrim(title)) between 1 and 200),
    description     text,
    status          text not null default 'assigned'
                    check (status in ('assigned', 'in_progress', 'completed', 'cancelled')),
    priority        text not null default 'normal' check (priority in ('low', 'normal', 'high')),
    assigned_to     uuid,
    due_date        date,
    started_at      timestamptz,
    started_by      uuid,
    completed_at    timestamptz,
    completed_by    uuid,
    completion_note text,
    created_by      uuid not null,
    created_at      timestamptz not null default now(),
    updated_at      timestamptz not null default now(),
    constraint ck_work_orders_times check (
        (status <> 'in_progress' or started_at is not null)
        and (status <> 'completed' or (started_at is not null and completed_at is not null))
    )
);
create index ix_work_orders_farm on work_orders (farm_id, status, due_date);

create table work_order_checklist_items (
    id            uuid primary key default gen_random_uuid(),
    work_order_id uuid not null references work_orders(id) on delete cascade,
    farm_id       uuid not null references farms(id),
    position      int not null,
    label         text not null check (length(btrim(label)) > 0),
    required      boolean not null default true,
    done          boolean not null default false,
    done_at       timestamptz,
    done_by       uuid,
    unique (work_order_id, position)
);

create table field_report_templates (
    id              uuid primary key default gen_random_uuid(),
    organization_id uuid references organizations(id),
    code            text not null check (code ~ '^[A-Z0-9_]{1,40}$'),
    version         int not null check (version > 0),
    kind            text not null check (kind in ('report', 'inspection')),
    name_en         text not null,
    name_id         text not null,
    fields          jsonb not null check (jsonb_typeof(fields) = 'array'),
    created_by      uuid,
    created_at      timestamptz not null default now()
);
create unique index ux_report_templates_global
    on field_report_templates (code, version) where organization_id is null;
create unique index ux_report_templates_org
    on field_report_templates (organization_id, code, version) where organization_id is not null;
create trigger trg_report_templates_append_only
    before update or delete on field_report_templates
    for each row execute function forbid_mutation();

create table field_reports (
    id            uuid primary key,
    farm_id       uuid not null references farms(id),
    zone_id       uuid references zones(id),
    work_order_id uuid references work_orders(id),
    template_id   uuid not null references field_report_templates(id),
    answers       jsonb not null check (jsonb_typeof(answers) = 'object'),
    latitude      double precision check (latitude between -90 and 90),
    longitude     double precision check (longitude between -180 and 180),
    accuracy_m    double precision check (accuracy_m >= 0),
    observed_at   timestamptz not null,
    reported_by   uuid not null,
    created_at    timestamptz not null default now(),
    constraint ck_field_reports_gps check ((latitude is null) = (longitude is null))
);
create index ix_field_reports_farm on field_reports (farm_id, created_at desc);
create trigger trg_field_reports_append_only
    before update or delete on field_reports
    for each row execute function forbid_mutation();

create table attachments (
    id             uuid primary key default gen_random_uuid(),
    client_id      uuid not null,
    farm_id        uuid not null references farms(id),
    subject_type   text not null check (subject_type in ('work_order', 'field_report')),
    subject_id     uuid not null,
    file_name      text not null,
    content_type   text not null check (content_type in ('image/jpeg', 'image/png')),
    byte_size      bigint not null check (byte_size > 0),
    sha256         text not null check (sha256 ~ '^[0-9a-f]{64}$'),
    received_bytes bigint not null default 0 check (received_bytes >= 0 and received_bytes <= byte_size),
    status         text not null default 'pending' check (status in ('pending', 'complete')),
    uploaded_by    uuid not null,
    created_at     timestamptz not null default now(),
    completed_at   timestamptz,
    unique (farm_id, client_id)
);
create index ix_attachments_subject on attachments (farm_id, subject_type, subject_id);

alter table work_orders                enable row level security;
alter table work_order_checklist_items enable row level security;
alter table field_report_templates     enable row level security;
alter table field_reports              enable row level security;
alter table attachments                enable row level security;

create policy work_orders_sel on work_orders for select
    using (auth_has_farm_role(farm_id, 'field_operator'));
create policy wo_items_sel on work_order_checklist_items for select
    using (auth_has_farm_role(farm_id, 'field_operator'));
create policy report_templates_sel on field_report_templates for select to authenticated
    using (organization_id is null or exists (
        select 1 from farms f
         where f.organization_id = field_report_templates.organization_id
           and auth_has_farm_role(f.id, 'field_operator')));
create policy field_reports_sel on field_reports for select
    using (auth_has_farm_role(farm_id, 'field_operator'));
create policy attachments_sel on attachments for select
    using (auth_has_farm_role(farm_id, 'field_operator'));

grant select on work_orders, work_order_checklist_items, field_report_templates,
    field_reports, attachments to authenticated;
