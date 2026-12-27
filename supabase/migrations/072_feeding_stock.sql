-- =====================================================================
-- 072_feeding_stock.sql
-- Feeding PR 1: unified feeding ledger link, append-only stock status
-- tracking (posted | short | unlinked | inventory_off | settled), and
-- unsettled feedings view.
-- =====================================================================

create table lvs_feeding_stock_entries (
    id           uuid primary key default gen_random_uuid(),
    farm_id      uuid not null references farms(id),
    event_id     uuid not null references livestock_events(id),
    status       text not null check (status in ('posted', 'short', 'unlinked', 'inventory_off', 'settled')),
    item_id      uuid references inv_items(id),
    requested_kg numeric(14,4) check (requested_kg is null or requested_kg >= 0),
    issued_kg    numeric(14,4) not null default 0 check (issued_kg >= 0),
    settle_mode  text check (settle_mode is null or settle_mode in ('draw', 'link_existing', 'no_stock')),
    reason       text check (reason is null or length(btrim(reason)) <= 500),
    recorded_by  uuid not null,
    created_at   timestamptz not null default clock_timestamp(),
    check ((status = 'settled') = (settle_mode is not null)),
    check (settle_mode <> 'no_stock' or (reason is not null and length(btrim(reason)) > 0))
);

create index ix_lvs_feeding_stock_event
    on lvs_feeding_stock_entries (farm_id, event_id, created_at desc);
create index ix_lvs_feeding_stock_status
    on lvs_feeding_stock_entries (farm_id, status);

create trigger trg_lvs_feeding_stock_entries_append_only
    before update or delete on lvs_feeding_stock_entries
    for each row execute function forbid_mutation();

create table lvs_feeding_ledger_links (
    id            uuid primary key default gen_random_uuid(),
    farm_id       uuid not null references farms(id),
    event_id      uuid not null references livestock_events(id),
    inv_ledger_id uuid not null unique references inv_ledger(id),
    created_at    timestamptz not null default clock_timestamp()
);

create index ix_lvs_feeding_ledger_links_event
    on lvs_feeding_ledger_links (farm_id, event_id);

create trigger trg_lvs_feeding_ledger_links_append_only
    before update or delete on lvs_feeding_ledger_links
    for each row execute function forbid_mutation();

create view current_lvs_feeding_stock with (security_invoker = true) as
    select distinct on (e.event_id) e.*
      from lvs_feeding_stock_entries e
     order by e.event_id, e.created_at desc, e.id desc;

alter table lvs_feeding_stock_entries enable row level security;
alter table lvs_feeding_ledger_links  enable row level security;

create policy lvs_feeding_stock_sel on lvs_feeding_stock_entries
    for select using (auth_has_farm_role(farm_id, 'field_operator'));
create policy lvs_feeding_links_sel on lvs_feeding_ledger_links
    for select using (auth_has_farm_role(farm_id, 'field_operator'));

revoke insert, update, delete on lvs_feeding_stock_entries, lvs_feeding_ledger_links from authenticated;
grant select on lvs_feeding_stock_entries, lvs_feeding_ledger_links, current_lvs_feeding_stock to authenticated;
