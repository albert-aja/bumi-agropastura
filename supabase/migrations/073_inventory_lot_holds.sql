-- =====================================================================
-- 073_inventory_lot_holds.sql
-- PR 3: Inventory lot holds (manual + trace-lot ancestor quarantine),
-- append-only hold events and inv_lot <-> trace_lot links, and
-- held_stock_present flag on lvs_feeding_stock_entries.
-- =====================================================================

create table inv_lot_hold_events (
    id          uuid primary key default gen_random_uuid(),
    farm_id     uuid not null references farms(id),
    lot_id      uuid not null references inv_lots(id),
    action      text not null check (action in ('hold', 'release')),
    reason      text not null check (length(btrim(reason)) > 0 and length(btrim(reason)) <= 500),
    recorded_by uuid not null,
    created_at  timestamptz not null default clock_timestamp()
);

create index ix_inv_lot_hold_events_lot
    on inv_lot_hold_events (farm_id, lot_id, created_at desc, id desc);

create trigger trg_inv_lot_hold_events_append_only
    before update or delete on inv_lot_hold_events
    for each row execute function forbid_mutation();

create table inv_lot_trace_links (
    inv_lot_id   uuid not null references inv_lots(id),
    trace_lot_id uuid not null references trace_lots(id),
    farm_id      uuid not null references farms(id),
    created_at   timestamptz not null default clock_timestamp(),
    primary key (inv_lot_id, trace_lot_id)
);

create index ix_inv_lot_trace_links_trace
    on inv_lot_trace_links (trace_lot_id);

create trigger trg_inv_lot_trace_links_append_only
    before update or delete on inv_lot_trace_links
    for each row execute function forbid_mutation();

-- Backfill links from existing internal_transfers that received into inventory.
insert into inv_lot_trace_links (inv_lot_id, trace_lot_id, farm_id)
select l.lot_id, x.trace_id, t.farm_id
  from internal_transfers t
  join inv_ledger l on l.id = t.inv_ledger_id
  cross join lateral (
      values (t.trace_lot_id), (t.source_trace_lot_id)
  ) as x(trace_id)
 where t.stock_action = 'receive'
   and t.inv_ledger_id is not null
   and x.trace_id is not null
on conflict (inv_lot_id, trace_lot_id) do nothing;

-- Single definition of why (if at all) an inventory lot is blocked from issue/reserve/feeding.
-- Recursive UNION (not UNION ALL) terminates even if trace_lot_edges contains a cycle.
create function inv_lot_block_reason(p_lot uuid) returns text
    language sql stable
as $$
    select case
        when (
            select h.action
              from inv_lot_hold_events h
             where h.lot_id = p_lot
             order by h.created_at desc, h.id desc
             limit 1
        ) = 'hold' then 'manual'
        when exists (
            with recursive ancestors(id) as (
                select tl.trace_lot_id
                  from inv_lot_trace_links tl
                 where tl.inv_lot_id = p_lot
                union
                select e.parent_lot_id
                  from trace_lot_edges e
                  join ancestors a on a.id = e.child_lot_id
                 where e.parent_lot_id is not null
            )
            select 1
              from ancestors a
              join trace_lots t on t.id = a.id
             where t.status in ('quarantined', 'voided')
        ) then 'trace_lot'
        else null
    end;
$$;

create function inv_lot_blocked(p_lot uuid) returns boolean
    language sql stable
as $$
    select inv_lot_block_reason(p_lot) is not null;
$$;

-- Track whether any non-expired held stock existed when a feeding came up short.
alter table lvs_feeding_stock_entries
    add column held_stock_present boolean not null default false;

create or replace view current_lvs_feeding_stock with (security_invoker = true) as
    select distinct on (e.event_id) e.*
      from lvs_feeding_stock_entries e
     order by e.event_id, e.created_at desc, e.id desc;

alter table inv_lot_hold_events enable row level security;
alter table inv_lot_trace_links enable row level security;

create policy inv_lot_hold_events_sel on inv_lot_hold_events
    for select using (auth_has_farm_role(farm_id, 'field_operator'));
create policy inv_lot_trace_links_sel on inv_lot_trace_links
    for select using (auth_has_farm_role(farm_id, 'field_operator'));

revoke insert, update, delete on inv_lot_hold_events, inv_lot_trace_links from authenticated;
grant select on inv_lot_hold_events, inv_lot_trace_links to authenticated;
