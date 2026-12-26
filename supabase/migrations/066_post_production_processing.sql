-- =====================================================================
-- 066_post_production_processing.sql
-- H4 Slice 12: Processing runs (milling, drying, extraction, sorting,
-- fermentation) with strict mass-balance invariant: input = output + loss.
-- Append-only ledger linking input/output lots via trace_lot_edges.
-- =====================================================================

create table pp_processing_runs (
    id                  uuid primary key,
    farm_id             uuid not null references farms(id),
    run_code            text not null check (length(btrim(run_code)) between 1 and 40),
    process_type        text not null check (process_type in (
        'milling', 'drying', 'extraction', 'sorting', 'fermentation', 'other'
    )),
    processed_on        date not null,
    total_input_kg      numeric(14,3) not null check (total_input_kg > 0),
    total_output_kg     numeric(14,3) not null check (total_output_kg >= 0),
    loss_kg             numeric(14,3) not null check (loss_kg >= 0),
    processing_cost_idr numeric(16,2) check (processing_cost_idr is null or processing_cost_idr >= 0),
    currency            text not null default 'IDR',
    notes               text check (notes is null or length(notes) <= 1000),
    recorded_by         uuid not null,
    created_at          timestamptz not null default now(),
    unique (farm_id, run_code),
    unique (id, farm_id),
    constraint ck_pp_processing_mass_balance check (abs(total_input_kg - (total_output_kg + loss_kg)) <= 0.001)
);

create table pp_processing_inputs (
    id                uuid primary key default gen_random_uuid(),
    farm_id           uuid not null references farms(id),
    processing_run_id uuid not null,
    input_lot_id      uuid not null references trace_lots(id),
    quantity_kg       numeric(14,3) not null check (quantity_kg > 0),
    foreign key (processing_run_id, farm_id) references pp_processing_runs(id, farm_id)
);

create table pp_processing_outputs (
    id                uuid primary key default gen_random_uuid(),
    farm_id           uuid not null references farms(id),
    processing_run_id uuid not null,
    output_lot_id     uuid not null references trace_lots(id),
    product_code      text not null check (length(btrim(product_code)) between 1 and 60),
    grade             text check (grade is null or length(btrim(grade)) <= 40),
    container_type    text not null default 'loose' check (container_type in (
        'loose', 'sack', 'drum', 'tanker', 'ibc_tote', 'crate', 'bin', 'other'
    )),
    quantity_kg       numeric(14,3) not null check (quantity_kg > 0),
    storage_unit_id   uuid,
    foreign key (processing_run_id, farm_id) references pp_processing_runs(id, farm_id),
    foreign key (storage_unit_id, farm_id) references pp_storage_units(id, farm_id)
);

create trigger trg_pp_processing_runs_append_only
    before update or delete on pp_processing_runs
    for each row execute function forbid_mutation();

create trigger trg_pp_processing_inputs_append_only
    before update or delete on pp_processing_inputs
    for each row execute function forbid_mutation();

create trigger trg_pp_processing_outputs_append_only
    before update or delete on pp_processing_outputs
    for each row execute function forbid_mutation();

-- RLS: read-only for authenticated role; all writes go through Java API
alter table pp_processing_runs    enable row level security;
alter table pp_processing_inputs  enable row level security;
alter table pp_processing_outputs enable row level security;

create policy pp_processing_runs_sel on pp_processing_runs for select using (auth_has_farm_role(farm_id, 'field_operator'));
create policy pp_processing_inputs_sel on pp_processing_inputs for select using (auth_has_farm_role(farm_id, 'field_operator'));
create policy pp_processing_outputs_sel on pp_processing_outputs for select using (auth_has_farm_role(farm_id, 'field_operator'));

revoke insert, update, delete on pp_processing_runs, pp_processing_inputs, pp_processing_outputs from authenticated;
grant select on pp_processing_runs, pp_processing_inputs, pp_processing_outputs to authenticated;
