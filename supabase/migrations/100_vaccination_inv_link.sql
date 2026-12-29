-- =====================================================================
-- 100_vaccination_inv_link.sql
-- Quick Wins PR C:
--   1. Optional inv_item_id on lvs_vaccine_schedules and lvs_vaccinations.
--   2. Append-only lvs_vaccination_stock_entries & lvs_vaccination_ledger_links
--      (mirroring 072_feeding_stock.sql) + current_lvs_vaccination_stock view.
--   3. Append-only lvs_mating_birth_links so untagged litter births can close
--      open lvs_matings without mutating historical mating dates.
-- =====================================================================

-- 1. Optional inventory item linkage on vaccine schedules and shot details
alter table lvs_vaccine_schedules
    add column if not exists inv_item_id uuid references inv_items(id);

alter table lvs_vaccinations
    add column if not exists inv_item_id uuid references inv_items(id);

-- 2. Append-only vaccination stock status & FEFO ledger links
create table lvs_vaccination_stock_entries (
    id                 uuid primary key default gen_random_uuid(),
    farm_id            uuid not null references farms(id),
    vaccination_id     uuid not null references lvs_vaccinations(id),
    status             text not null check (status in ('posted', 'short', 'unlinked', 'inventory_off', 'settled')),
    item_id            uuid references inv_items(id),
    requested_doses    int check (requested_doses is null or requested_doses >= 0),
    issued_doses       int not null default 0 check (issued_doses >= 0),
    held_stock_present boolean not null default false,
    settle_mode        text check (settle_mode is null or settle_mode in ('draw', 'link_existing', 'no_stock')),
    reason             text check (reason is null or length(btrim(reason)) <= 500),
    recorded_by        uuid not null,
    created_at         timestamptz not null default clock_timestamp(),
    check ((status = 'settled') = (settle_mode is not null)),
    check (settle_mode <> 'no_stock' or (reason is not null and length(btrim(reason)) > 0))
);

create index ix_lvs_vaccination_stock_vacc
    on lvs_vaccination_stock_entries (farm_id, vaccination_id, created_at desc);

create index ix_lvs_vaccination_stock_status
    on lvs_vaccination_stock_entries (farm_id, status);

create trigger trg_lvs_vaccination_stock_entries_append_only
    before update or delete on lvs_vaccination_stock_entries
    for each row execute function forbid_mutation();

create table lvs_vaccination_ledger_links (
    id             uuid primary key default gen_random_uuid(),
    farm_id        uuid not null references farms(id),
    vaccination_id uuid not null references lvs_vaccinations(id),
    inv_ledger_id  uuid not null unique references inv_ledger(id),
    created_at     timestamptz not null default clock_timestamp()
);

create index ix_lvs_vaccination_ledger_links_vacc
    on lvs_vaccination_ledger_links (farm_id, vaccination_id);

create trigger trg_lvs_vaccination_ledger_links_append_only
    before update or delete on lvs_vaccination_ledger_links
    for each row execute function forbid_mutation();

create view current_lvs_vaccination_stock with (security_invoker = true) as
    select distinct on (e.vaccination_id)
           e.*,
           greatest(0, coalesce(e.requested_doses, 0) - e.issued_doses) as shortfall_doses
      from lvs_vaccination_stock_entries e
     order by e.vaccination_id, e.created_at desc, e.id desc;

-- 3. Append-only link allowing untagged litter birth events to close open matings
create table lvs_mating_birth_links (
    id             uuid primary key default gen_random_uuid(),
    farm_id        uuid not null references farms(id),
    mating_id      uuid not null unique references lvs_matings(id),
    birth_event_id uuid not null references livestock_events(id),
    linked_by      uuid not null,
    linked_at      timestamptz not null default clock_timestamp()
);

create index ix_lvs_mating_birth_links_farm
    on lvs_mating_birth_links (farm_id, birth_event_id);

create trigger trg_lvs_mating_birth_links_append_only
    before update or delete on lvs_mating_birth_links
    for each row execute function forbid_mutation();

-- 4. Read-only RLS policies
alter table lvs_vaccination_stock_entries enable row level security;
alter table lvs_vaccination_ledger_links  enable row level security;
alter table lvs_mating_birth_links        enable row level security;

create policy lvs_vaccination_stock_sel on lvs_vaccination_stock_entries
    for select to authenticated
    using (auth_has_farm_role(farm_id, 'field_operator'));

create policy lvs_vaccination_links_sel on lvs_vaccination_ledger_links
    for select to authenticated
    using (auth_has_farm_role(farm_id, 'field_operator'));

create policy lvs_mating_birth_links_sel on lvs_mating_birth_links
    for select to authenticated
    using (auth_has_farm_role(farm_id, 'field_operator'));

revoke insert, update, delete on lvs_vaccination_stock_entries, lvs_vaccination_ledger_links, lvs_mating_birth_links from authenticated;
grant select on lvs_vaccination_stock_entries, lvs_vaccination_ledger_links, lvs_mating_birth_links, current_lvs_vaccination_stock to authenticated;

call public.apply_api_policies();
