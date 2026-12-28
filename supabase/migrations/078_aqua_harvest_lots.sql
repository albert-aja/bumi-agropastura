-- Aquaculture harvest lots and size grades.
-- Widens trace_lots.lot_kind to include 'aquaculture_output' (keeping all existing values).
-- Adds append-only aqua_harvest_grades for size grading lines on harvest events.

alter table trace_lots drop constraint trace_lots_lot_kind_check;
alter table trace_lots add constraint trace_lots_lot_kind_check check (lot_kind in (
    'crop_harvest', 'livestock_output', 'bulk_processed', 'input_batch', 'internal_transfer',
    'aquaculture_output'
));

create table aqua_harvest_grades (
    id          uuid primary key default gen_random_uuid(),
    farm_id     uuid not null references farms(id),
    event_id    uuid not null references aqua_cohort_events(id),
    size_class  text not null check (btrim(size_class) <> '' and length(size_class) <= 40),
    weight_kg   numeric not null check (weight_kg > 0),
    count_qty   bigint check (count_qty is null or count_qty > 0),
    created_at  timestamptz not null default now(),
    unique (event_id, size_class)
);

create index ix_aqua_harvest_grades_event on aqua_harvest_grades (event_id);

create trigger trg_aqua_harvest_grades_append_only
    before update or delete on aqua_harvest_grades
    for each row execute function forbid_mutation();

-- Read-only RLS (the backend writes; its role bypasses RLS).
alter table aqua_harvest_grades enable row level security;
create policy aqua_harvest_grades_sel on aqua_harvest_grades
    for select to authenticated
    using (auth_has_farm_role(farm_id, 'field_operator')
           and auth_has_farm_scope(farm_id, 'aquaculture'));
grant select on aqua_harvest_grades to authenticated;
