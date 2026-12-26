-- =====================================================================
-- 060_internal_transfers.sql
-- H2 Slice 4: Circular internal transfers (residue -> feed, manure -> soil,
-- by-product -> feed, shared resources) linking stock moves, manure draws,
-- trace lots, and trace edges atomically.
-- Cost tracking and CSV export only; missing costs remain NULL.
-- =====================================================================

-- 1. Allow 'to_soil' draws from manure_lots in manure_movements
do $$
declare
    r record;
begin
    for r in
        select c.conname
          from pg_constraint c
          join pg_class t on t.oid = c.conrelid
         where t.relname = 'manure_movements'
           and c.contype = 'c'
           and pg_get_constraintdef(c.oid) like '%to_fertilizer%'
    loop
        execute format('alter table manure_movements drop constraint %I', r.conname);
    end loop;
end $$;

alter table manure_movements
    add constraint ck_manure_movements_kind
        check (kind in ('collected', 'to_fertilizer', 'to_digester', 'to_soil', 'discarded', 'voided')),
    add constraint ck_manure_movements_ref
        check (kind not in ('to_fertilizer', 'to_digester', 'to_soil') or reference_id is not null);

-- 2. Extend append-only internal_transfers with lot, manure, inventory, and correction columns
alter table internal_transfers
    add column if not exists source_trace_lot_id uuid references trace_lots(id),
    add column if not exists manure_lot_id       uuid,
    add column if not exists inv_item_id         uuid references inv_items(id),
    add column if not exists inv_bin_id          uuid references inv_bins(id),
    add column if not exists inv_ledger_id       uuid references inv_ledger(id),
    add column if not exists stock_action        text check (stock_action is null or stock_action in ('receive', 'issue')),
    add column if not exists corrects_id         uuid references internal_transfers(id),
    add column if not exists voided              boolean not null default false;

do $$
begin
    if not exists (select 1 from pg_constraint where conname = 'fk_internal_transfers_manure_lot') then
        alter table internal_transfers
            add constraint fk_internal_transfers_manure_lot
            foreign key (manure_lot_id, farm_id) references manure_lots(id, farm_id);
    end if;
end $$;

create unique index if not exists ux_internal_transfers_corrects
    on internal_transfers (corrects_id) where corrects_id is not null;

create index if not exists ix_internal_transfers_farm_kind
    on internal_transfers (farm_id, transfer_kind, transfer_date desc);

create or replace view current_internal_transfers with (security_invoker = true) as
select t.*
  from internal_transfers t
 where not t.voided
   and not exists (select 1 from internal_transfers c where c.corrects_id = t.id);

grant select on current_internal_transfers to authenticated;
