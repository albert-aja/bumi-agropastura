-- =====================================================================
-- 157_bioconversion_feed_stock.sql
-- A substrate feeding draws its stock item FEFO. Append-only outcome per
-- event and links to the inv_ledger issue lines, as feeding does (072, 077).
-- inv_ledger.reference_type already allows 'bioconversion_batch' (114).
-- =====================================================================

create table bioconversion_feed_stock_entries (
    id                 uuid primary key default gen_random_uuid(),
    farm_id            uuid not null references farms(id),
    event_id           uuid not null unique references bioconversion_events(id),
    status             text not null check (status in ('posted', 'short', 'unlinked', 'inventory_off')),
    item_id            uuid references inv_items(id),
    -- null means not known or not drawn, never zero
    requested_kg       numeric(14,4) check (requested_kg is null or requested_kg >= 0),
    issued_kg          numeric(14,4) check (issued_kg is null or issued_kg >= 0),
    held_stock_present boolean not null default false,
    recorded_by        uuid not null,
    created_at         timestamptz not null default clock_timestamp()
);

create trigger trg_bioconversion_feed_stock_entries_append_only
    before update or delete on bioconversion_feed_stock_entries
    for each row execute function forbid_mutation();

create table bioconversion_feed_ledger_links (
    id            uuid primary key default gen_random_uuid(),
    farm_id       uuid not null references farms(id),
    event_id      uuid not null references bioconversion_events(id),
    inv_ledger_id uuid not null unique references inv_ledger(id),
    created_at    timestamptz not null default clock_timestamp()
);

create index ix_bioconversion_feed_ledger_links_event
    on bioconversion_feed_ledger_links (farm_id, event_id);

create trigger trg_bioconversion_feed_ledger_links_append_only
    before update or delete on bioconversion_feed_ledger_links
    for each row execute function forbid_mutation();

alter table bioconversion_feed_stock_entries enable row level security;
alter table bioconversion_feed_ledger_links  enable row level security;

create policy bioconversion_feed_stock_sel on bioconversion_feed_stock_entries
    for select to authenticated using (auth_has_farm_role(farm_id, 'field_operator'));
create policy bioconversion_feed_links_sel on bioconversion_feed_ledger_links
    for select to authenticated using (auth_has_farm_role(farm_id, 'field_operator'));

revoke insert, update, delete on bioconversion_feed_stock_entries, bioconversion_feed_ledger_links from authenticated;
grant select on bioconversion_feed_stock_entries, bioconversion_feed_ledger_links to authenticated;

call public.apply_api_policies();
