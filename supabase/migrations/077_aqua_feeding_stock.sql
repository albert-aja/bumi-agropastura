-- =====================================================================
-- 077_aqua_feeding_stock.sql
-- Aquaculture Phase 3, Task 4: feed from stock.
-- Widens inv_ledger.reference_type to include 'aqua_cohort', adds
-- append-only aqua_feeding_stock_entries and aqua_feeding_ledger_links,
-- and exposes current_aqua_feeding_stock view.
-- =====================================================================

alter table inv_ledger drop constraint if exists ck_inv_ledger_reference_type;
alter table inv_ledger
    add constraint ck_inv_ledger_reference_type
    check (reference_type in (
        'work_order', 'zone', 'herd', 'aqua_cohort', 'equipment', 'reservation', 'manual'
    ));

create table aqua_feeding_stock_entries (
    id                 uuid primary key default gen_random_uuid(),
    farm_id            uuid not null references farms(id),
    event_id           uuid not null references aqua_cohort_events(id),
    status             text not null check (status in ('posted', 'short', 'unlinked', 'inventory_off', 'settled')),
    item_id            uuid references inv_items(id),
    requested_kg       numeric(14,4) check (requested_kg is null or requested_kg >= 0),
    issued_kg          numeric(14,4) not null default 0 check (issued_kg >= 0),
    settle_mode        text check (settle_mode is null or settle_mode in ('draw', 'link_existing', 'no_stock')),
    reason             text check (reason is null or length(btrim(reason)) <= 500),
    held_stock_present boolean not null default false,
    recorded_by        uuid not null,
    created_at         timestamptz not null default clock_timestamp(),
    check ((status = 'settled') = (settle_mode is not null)),
    check (settle_mode <> 'no_stock' or (reason is not null and length(btrim(reason)) > 0))
);

create index ix_aqua_feeding_stock_event
    on aqua_feeding_stock_entries (farm_id, event_id, created_at desc);
create index ix_aqua_feeding_stock_status
    on aqua_feeding_stock_entries (farm_id, status);

create trigger trg_aqua_feeding_stock_entries_append_only
    before update or delete on aqua_feeding_stock_entries
    for each row execute function forbid_mutation();

create table aqua_feeding_ledger_links (
    id            uuid primary key default gen_random_uuid(),
    farm_id       uuid not null references farms(id),
    event_id      uuid not null references aqua_cohort_events(id),
    inv_ledger_id uuid not null unique references inv_ledger(id),
    created_at    timestamptz not null default clock_timestamp()
);

create index ix_aqua_feeding_ledger_links_event
    on aqua_feeding_ledger_links (farm_id, event_id);

create trigger trg_aqua_feeding_ledger_links_append_only
    before update or delete on aqua_feeding_ledger_links
    for each row execute function forbid_mutation();

create view current_aqua_feeding_stock with (security_invoker = true) as
    select distinct on (e.event_id) e.*
      from aqua_feeding_stock_entries e
     order by e.event_id, e.created_at desc, e.id desc;

alter table aqua_feeding_stock_entries enable row level security;
alter table aqua_feeding_ledger_links  enable row level security;

create policy aqua_feeding_stock_sel on aqua_feeding_stock_entries
    for select using (auth_has_farm_role(farm_id, 'field_operator'));
create policy aqua_feeding_links_sel on aqua_feeding_ledger_links
    for select using (auth_has_farm_role(farm_id, 'field_operator'));

revoke insert, update, delete on aqua_feeding_stock_entries, aqua_feeding_ledger_links from authenticated;
grant select on aqua_feeding_stock_entries, aqua_feeding_ledger_links, current_aqua_feeding_stock to authenticated;

