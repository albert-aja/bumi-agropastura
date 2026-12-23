-- =====================================================================
-- 020_equipment_operations.sql
-- Mobile Phase 4 (part 1): equipment and facilities with an append-only
-- log for engine hours, fuel, maintenance, breakdowns and repairs.
-- All writes go through the Java API; RLS grants read only.
-- =====================================================================

create table equipment (
    id            uuid primary key default gen_random_uuid(),
    farm_id       uuid not null references farms(id),
    code          text not null,
    name          text not null,
    category      text not null check (category in
                  ('tractor', 'vehicle', 'pump', 'generator', 'implement', 'facility', 'other')),
    location      text,
    initial_hours numeric(10,1) not null default 0 check (initial_hours >= 0),
    retired       boolean not null default false,
    created_at    timestamptz not null default now(),
    unique (farm_id, code),
    unique (id, farm_id)
);

create table equipment_logs (
    id              uuid primary key,
    farm_id         uuid not null references farms(id),
    equipment_id    uuid not null,
    log_type        text not null check (log_type in ('hours', 'fuel', 'maintenance', 'breakdown', 'repair')),
    engine_hours    numeric(10,1) check (engine_hours >= 0),
    fuel_litres     numeric(10,2) check (fuel_litres > 0),
    description     text,
    back_in_service boolean not null default false,
    observed_at     timestamptz not null,
    recorded_by     uuid not null,
    created_at      timestamptz not null default now(),
    foreign key (equipment_id, farm_id) references equipment(id, farm_id)
);
create index ix_equipment_logs_unit on equipment_logs (equipment_id, observed_at);
create trigger trg_equipment_logs_append_only
    before update or delete on equipment_logs
    for each row execute function forbid_mutation();

alter table equipment      enable row level security;
alter table equipment_logs enable row level security;
create policy equipment_sel on equipment for select
    using (auth_has_farm_role(farm_id, 'field_operator'));
create policy equipment_logs_sel on equipment_logs for select
    using (auth_has_farm_role(farm_id, 'field_operator'));
grant select on equipment, equipment_logs to authenticated;
