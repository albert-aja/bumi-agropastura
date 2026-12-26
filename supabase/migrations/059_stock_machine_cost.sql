-- =====================================================================
-- 059_stock_machine_cost.sql
-- H2 Slice 3: Unit cost on inventory receipts carried through FEFO
-- issues/transfers/adjustments, plus fuel and repair cost per machine.
-- Cost recording, valuation, and CSV export only; no payment/banking.
-- Missing costs remain NULL (never coerced to 0).
-- =====================================================================

-- ---------------------------------------------------------------------
-- Inventory ledger cost columns & equipment consumer type
-- ---------------------------------------------------------------------
alter table inv_ledger
    add column unit_cost_idr  numeric(14,2) check (unit_cost_idr >= 0),
    add column total_cost_idr numeric(16,2) check (total_cost_idr >= 0),
    add column currency       text not null default 'IDR';

do $$
declare
    r record;
begin
    for r in
        select c.conname
          from pg_constraint c
          join pg_class t on t.oid = c.conrelid
         where t.relname = 'inv_ledger'
           and c.contype = 'c'
           and pg_get_constraintdef(c.oid) like '%reference_type%'
    loop
        execute format('alter table inv_ledger drop constraint %I', r.conname);
    end loop;

    for r in
        select c.conname
          from pg_constraint c
          join pg_class t on t.oid = c.conrelid
         where t.relname = 'inv_reservations'
           and c.contype = 'c'
           and pg_get_constraintdef(c.oid) like '%reference_type%'
    loop
        execute format('alter table inv_reservations drop constraint %I', r.conname);
    end loop;
end $$;

alter table inv_ledger
    add constraint ck_inv_ledger_reference_type
    check (reference_type in ('work_order', 'zone', 'herd', 'equipment', 'reservation', 'manual'));

alter table inv_reservations
    add constraint ck_inv_reservations_reference_type
    check (reference_type in ('work_order', 'zone', 'herd', 'equipment'));

create index if not exists ix_inv_ledger_farm_created
    on inv_ledger (farm_id, created_at desc);

create index if not exists ix_inv_ledger_ref
    on inv_ledger (farm_id, reference_type, reference_id)
    where reference_id is not null;

-- ---------------------------------------------------------------------
-- Equipment log cost columns
-- ---------------------------------------------------------------------
alter table equipment_logs
    add column cost_idr            numeric(14,2) check (cost_idr >= 0),
    add column unit_fuel_price_idr numeric(14,2) check (unit_fuel_price_idr >= 0),
    add column currency            text not null default 'IDR',
    add column vendor_name         text check (vendor_name is null or length(btrim(vendor_name)) <= 120),
    add column inv_ledger_id       uuid references inv_ledger(id),
    add constraint ck_equipment_logs_fuel_price check (unit_fuel_price_idr is null or log_type = 'fuel');

create index if not exists ix_equipment_logs_farm_observed
    on equipment_logs (farm_id, observed_at desc);
