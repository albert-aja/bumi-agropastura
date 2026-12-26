-- =====================================================================
-- 065_post_production_storage.sql
-- H4 Slice 11: Bulk storage units (silo, tank, cold room, warehouse bay),
-- append-only storage movements, and grading/packing runs.
-- Gated by org_module_configs.module_key = 'post_production' (OFF by default).
-- Storage sensor alerts are advisory only (never control equipment).
-- =====================================================================

create table pp_storage_units (
    id           uuid primary key default gen_random_uuid(),
    farm_id      uuid not null references farms(id),
    code         text not null check (length(btrim(code)) between 1 and 40),
    name         text not null check (length(btrim(name)) between 1 and 120),
    unit_kind    text not null check (unit_kind in ('silo', 'tank', 'cold_room', 'warehouse_bay')),
    capacity_kg  numeric(14,3) check (capacity_kg is null or capacity_kg > 0),
    cold_room_id uuid,
    tank_id      uuid,
    temp_min_c   numeric(5,2),
    temp_max_c   numeric(5,2),
    rh_max_pct   numeric(5,2) check (rh_max_pct is null or rh_max_pct between 0 and 100),
    active       boolean not null default true,
    created_by   uuid not null,
    created_at   timestamptz not null default now(),
    unique (farm_id, code),
    unique (id, farm_id),
    foreign key (cold_room_id, farm_id) references cold_rooms(id, farm_id),
    foreign key (tank_id, farm_id) references tanks(id, farm_id),
    check (temp_min_c is null or temp_max_c is null or temp_max_c >= temp_min_c)
);

create table pp_storage_movements (
    id              uuid primary key,
    farm_id         uuid not null references farms(id),
    storage_unit_id uuid not null,
    trace_lot_id    uuid not null references trace_lots(id),
    movement_type   text not null check (movement_type in (
        'deposit', 'withdraw', 'transfer_in', 'transfer_out', 'loss', 'adjustment'
    )),
    quantity_kg     numeric(14,3) not null check (quantity_kg <> 0),
    moved_at        timestamptz not null,
    note            text check (note is null or length(note) <= 1000),
    recorded_by     uuid not null,
    created_at      timestamptz not null default now(),
    foreign key (storage_unit_id, farm_id) references pp_storage_units(id, farm_id),
    constraint ck_pp_storage_movements_sign check (
        (movement_type in ('deposit', 'transfer_in') and quantity_kg > 0) or
        (movement_type in ('withdraw', 'transfer_out', 'loss') and quantity_kg < 0) or
        (movement_type = 'adjustment')
    )
);

create index if not exists ix_pp_storage_movements_unit
    on pp_storage_movements (farm_id, storage_unit_id, moved_at desc);

create trigger trg_pp_storage_movements_append_only
    before update or delete on pp_storage_movements
    for each row execute function forbid_mutation();

create table pp_grading_runs (
    id              uuid primary key,
    farm_id         uuid not null references farms(id),
    run_code        text not null check (length(btrim(run_code)) between 1 and 40),
    source_lot_id   uuid not null references trace_lots(id),
    storage_unit_id uuid,
    graded_on       date not null,
    input_kg        numeric(14,3) not null check (input_kg > 0),
    rejected_kg     numeric(14,3) not null default 0 check (rejected_kg >= 0),
    notes           text check (notes is null or length(notes) <= 1000),
    recorded_by     uuid not null,
    created_at      timestamptz not null default now(),
    unique (farm_id, run_code),
    unique (id, farm_id),
    foreign key (storage_unit_id, farm_id) references pp_storage_units(id, farm_id)
);

create table pp_grading_outputs (
    id             uuid primary key default gen_random_uuid(),
    farm_id        uuid not null references farms(id),
    grading_run_id uuid not null,
    output_lot_id  uuid not null references trace_lots(id),
    grade          text not null check (length(btrim(grade)) between 1 and 40),
    container_type text not null check (container_type in (
        'loose', 'sack', 'drum', 'tanker', 'ibc_tote', 'crate', 'bin', 'other'
    )),
    package_count  int check (package_count is null or package_count > 0),
    quantity_kg    numeric(14,3) not null check (quantity_kg > 0),
    foreign key (grading_run_id, farm_id) references pp_grading_runs(id, farm_id)
);

create trigger trg_pp_grading_runs_append_only
    before update or delete on pp_grading_runs
    for each row execute function forbid_mutation();

create trigger trg_pp_grading_outputs_append_only
    before update or delete on pp_grading_outputs
    for each row execute function forbid_mutation();

-- RLS: read-only for authenticated role; all writes go through Java API
alter table pp_storage_units     enable row level security;
alter table pp_storage_movements enable row level security;
alter table pp_grading_runs      enable row level security;
alter table pp_grading_outputs   enable row level security;

create policy pp_storage_units_sel on pp_storage_units for select using (auth_has_farm_role(farm_id, 'field_operator'));
create policy pp_storage_movements_sel on pp_storage_movements for select using (auth_has_farm_role(farm_id, 'field_operator'));
create policy pp_grading_runs_sel on pp_grading_runs for select using (auth_has_farm_role(farm_id, 'field_operator'));
create policy pp_grading_outputs_sel on pp_grading_outputs for select using (auth_has_farm_role(farm_id, 'field_operator'));

revoke insert, update, delete on pp_storage_units, pp_storage_movements, pp_grading_runs, pp_grading_outputs from authenticated;
grant select on pp_storage_units, pp_storage_movements, pp_grading_runs, pp_grading_outputs to authenticated;
