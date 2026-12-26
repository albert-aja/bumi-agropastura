-- =====================================================================
-- 057_production_lots.sql
-- H2 Slice 1: Production lots (D4).
-- Reuses trace_lots and trace_lot_edges (no separate production_lots table).
-- Adds missing harvest/livestock UOMs, 'wool' output product, typed
-- source/quality/quarantine/lineage columns, unique origin index,
-- immutability trigger on core lot facts, and 'correction' edge type.
-- =====================================================================

-- 1. Missing count UOMs used by harvest_reports and palm_harvest_entries
insert into uom_definitions (code, name, dimension, base_uom_code, to_base_factor) values
    ('bunch', 'Bunch', 'count', 'bunch', 1),
    ('crate', 'Crate', 'count', 'crate', 1),
    ('piece', 'Piece', 'count', 'piece', 1)
on conflict (code) do nothing;

-- 2. Allow 'wool' on livestock_events.product
do $$
declare
    c record;
begin
    for c in
        select conname
          from pg_constraint
         where conrelid = 'livestock_events'::regclass
           and contype = 'c'
           and pg_get_constraintdef(oid) like '%product%'
           and pg_get_constraintdef(oid) like '%live_animal%'
    loop
        execute format('alter table livestock_events drop constraint %I', c.conname);
    end loop;
end $$;

alter table livestock_events
    add constraint ck_livestock_events_product
    check (product in ('milk', 'egg', 'wool', 'live_animal'));

-- 3. Optional quality/reject columns on harvest source tables
alter table palm_harvest_entries
    add column if not exists grade text check (grade is null or length(btrim(grade)) <= 40),
    add column if not exists rejected_quantity numeric(14,3) check (rejected_quantity >= 0);

alter table harvest_reports
    add column if not exists rejected_quantity numeric(14,3) check (rejected_quantity >= 0);

-- 4. Extend trace_lots with structured source, quality, weight, quarantine, and lineage columns
alter table trace_lots
    add column if not exists source_block_id           uuid,
    add column if not exists source_zone_id            uuid,
    add column if not exists source_batch_id           uuid references batches(id),
    add column if not exists source_group_id           uuid,
    add column if not exists product_code              text,
    add column if not exists grade                     text check (grade is null or length(btrim(grade)) <= 40),
    add column if not exists rejected_quantity         numeric(14,4) not null default 0 check (rejected_quantity >= 0),
    add column if not exists weight_kg                 numeric(14,3) check (weight_kg >= 0),
    add column if not exists harvested_on              date,
    add column if not exists quarantine_reason         text,
    add column if not exists quarantine_released_at    timestamptz,
    add column if not exists quarantine_released_by    uuid,
    add column if not exists quarantine_release_reason text,
    add column if not exists corrects_lot_id           uuid references trace_lots(id),
    add column if not exists voided_at                 timestamptz,
    add column if not exists voided_by                 uuid;

alter table trace_lots
    add constraint fk_trace_lots_source_block
        foreign key (source_block_id, farm_id) references blocks(id, farm_id),
    add constraint fk_trace_lots_source_zone
        foreign key (source_zone_id, farm_id) references zones(id, farm_id),
    add constraint fk_trace_lots_source_group
        foreign key (source_group_id, farm_id) references animal_groups(id, farm_id);

-- One lot per source record per farm
create unique index if not exists ux_trace_lots_origin
    on trace_lots (farm_id, origin_domain, origin_entity_id)
    where origin_entity_id is not null;

create index if not exists ix_trace_lots_farm_harvested
    on trace_lots (farm_id, harvested_on desc, created_at desc);

-- Immutability guard: quantity, unit, source, grade, rejects, origin, and lineage never change; no DELETE.
create or replace function guard_trace_lot_core() returns trigger
language plpgsql as $$
begin
    if tg_op = 'DELETE' then
        raise exception 'trace_lots rows cannot be deleted' using errcode = '55000';
    end if;
    if new.organization_id is distinct from old.organization_id
       or new.farm_id is distinct from old.farm_id
       or new.lot_code is distinct from old.lot_code
       or new.lot_kind is distinct from old.lot_kind
       or new.origin_domain is distinct from old.origin_domain
       or new.origin_entity_id is distinct from old.origin_entity_id
       or new.quantity is distinct from old.quantity
       or new.uom_code is distinct from old.uom_code
       or new.rejected_quantity is distinct from old.rejected_quantity
       or new.grade is distinct from old.grade
       or new.source_block_id is distinct from old.source_block_id
       or new.source_zone_id is distinct from old.source_zone_id
       or new.source_batch_id is distinct from old.source_batch_id
       or new.source_group_id is distinct from old.source_group_id
       or new.harvested_on is distinct from old.harvested_on
       or new.corrects_lot_id is distinct from old.corrects_lot_id
       or new.created_by is distinct from old.created_by
       or new.created_at is distinct from old.created_at
    then
        raise exception 'core fields of trace_lots are immutable' using errcode = '55000';
    end if;
    return new;
end $$;

drop trigger if exists trg_trace_lots_immutable_core on trace_lots;
create trigger trg_trace_lots_immutable_core
    before update or delete on trace_lots
    for each row execute function guard_trace_lot_core();

-- 5. Allow 'correction' edges in trace_lot_edges
do $$
declare
    c record;
begin
    for c in
        select conname
          from pg_constraint
         where conrelid = 'trace_lot_edges'::regclass
           and contype = 'c'
           and pg_get_constraintdef(oid) like '%relation_type%'
    loop
        execute format('alter table trace_lot_edges drop constraint %I', c.conname);
    end loop;
end $$;

alter table trace_lot_edges
    add constraint ck_trace_lot_edges_relation_type
    check (relation_type in (
        'harvest_origin', 'input_applied', 'treatment_applied',
        'split', 'merge', 'processed_into', 'internal_transfer',
        'dispatched_to', 'correction'
    ));
