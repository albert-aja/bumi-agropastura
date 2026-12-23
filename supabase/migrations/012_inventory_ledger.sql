-- =====================================================================
-- 012_inventory_ledger.sql
-- H2 / D6 Resource & Inventory Intelligence.
-- Warehouses and bins per farm, org-wide item catalog, farm-scoped lots with expiry,
-- append-only stock ledger (on hand = sum of signed rows), and reservations that hold stock.
-- All writes go through the Java API; RLS grants read only.
-- Fertilizer (011) keeps its own batch ledger; this module is the generic store for everything else.
-- =====================================================================

create table inv_warehouses (
    id              uuid primary key default gen_random_uuid(),
    organization_id uuid not null references organizations(id),
    farm_id         uuid not null references farms(id),
    code            text not null check (length(btrim(code)) between 1 and 40),
    name            text not null check (length(btrim(name)) between 1 and 120),
    created_by      uuid not null,
    created_at      timestamptz not null default now(),
    unique (farm_id, code)
);

create table inv_bins (
    id           uuid primary key default gen_random_uuid(),
    warehouse_id uuid not null references inv_warehouses(id),
    farm_id      uuid not null references farms(id),
    code         text not null check (length(btrim(code)) between 1 and 40),
    created_by   uuid not null,
    created_at   timestamptz not null default now(),
    unique (warehouse_id, code)
);

create table inv_items (
    id              uuid primary key default gen_random_uuid(),
    organization_id uuid not null references organizations(id),
    code            text not null check (length(btrim(code)) between 1 and 60),
    name            text not null check (length(btrim(name)) between 1 and 160),
    category        text not null check (category in (
                        'fertilizer', 'feed', 'seed', 'crop_protection', 'veterinary',
                        'fuel', 'spare_part', 'packaging', 'other')),
    uom_code        text not null references uom_definitions(code),
    created_by      uuid not null,
    created_at      timestamptz not null default now(),
    unique (organization_id, code)
);

create table inv_lots (
    id              uuid primary key default gen_random_uuid(),
    organization_id uuid not null references organizations(id),
    farm_id         uuid not null references farms(id),
    item_id         uuid not null references inv_items(id),
    lot_code        text not null check (length(btrim(lot_code)) between 1 and 80),
    expires_on      date,
    created_by      uuid not null,
    created_at      timestamptz not null default now(),
    unique (farm_id, item_id, lot_code)
);
create index ix_inv_lots_item on inv_lots (farm_id, item_id, expires_on);

-- One row per stock movement. quantity is signed: receipts and transfer-in are positive,
-- issues and transfer-out are negative, adjustments may be either sign.
create table inv_ledger (
    id             uuid primary key default gen_random_uuid(),
    farm_id        uuid not null references farms(id),
    item_id        uuid not null references inv_items(id),
    lot_id         uuid not null references inv_lots(id),
    bin_id         uuid not null references inv_bins(id),
    movement_type  text not null check (movement_type in (
                       'receipt', 'issue', 'transfer_out', 'transfer_in', 'adjustment')),
    quantity       numeric(14,4) not null check (quantity <> 0),
    reference_type text check (reference_type in ('work_order', 'zone', 'herd', 'reservation', 'manual')),
    reference_id   uuid,
    reason         text,
    recorded_by    uuid not null,
    created_at     timestamptz not null default now(),
    constraint ck_inv_ledger_sign check (
        (movement_type = 'receipt'      and quantity > 0)
     or (movement_type = 'transfer_in'  and quantity > 0)
     or (movement_type = 'issue'        and quantity < 0)
     or (movement_type = 'transfer_out' and quantity < 0)
     or (movement_type = 'adjustment'   and reason is not null and length(btrim(reason)) > 0))
);
create index ix_inv_ledger_lot_bin on inv_ledger (farm_id, lot_id, bin_id);
create index ix_inv_ledger_item on inv_ledger (farm_id, item_id);

-- A reservation holds stock for one consumer (work order, zone, herd). Quantity is fixed at creation;
-- only fulfilled_quantity and status move, and only forward.
create table inv_reservations (
    id                 uuid primary key default gen_random_uuid(),
    farm_id            uuid not null references farms(id),
    item_id            uuid not null references inv_items(id),
    quantity           numeric(14,4) not null check (quantity > 0),
    fulfilled_quantity numeric(14,4) not null default 0 check (fulfilled_quantity >= 0),
    reference_type     text not null check (reference_type in ('work_order', 'zone', 'herd')),
    reference_id       uuid not null,
    needed_by          date,
    status             text not null default 'active' check (status in ('active', 'fulfilled', 'released')),
    created_by         uuid not null,
    created_at         timestamptz not null default now(),
    updated_at         timestamptz not null default now(),
    constraint ck_inv_res_fulfilled check (fulfilled_quantity <= quantity)
);
create index ix_inv_res_item on inv_reservations (farm_id, item_id, status);

create function guard_inv_reservation() returns trigger language plpgsql as $$
begin
    if tg_op = 'DELETE' then
        raise exception 'inventory reservations cannot be deleted' using errcode = '55000';
    end if;
    if to_jsonb(new) - 'fulfilled_quantity' - 'status' - 'updated_at'
       is distinct from to_jsonb(old) - 'fulfilled_quantity' - 'status' - 'updated_at' then
        raise exception 'reservation facts are immutable' using errcode = '55000';
    end if;
    if new.fulfilled_quantity < old.fulfilled_quantity then
        raise exception 'fulfilled quantity cannot go down' using errcode = '23514';
    end if;
    if new.status <> old.status and not (
           (old.status = 'active' and new.status in ('fulfilled', 'released'))) then
        raise exception 'illegal reservation status change % -> %', old.status, new.status using errcode = '23514';
    end if;
    return new;
end $$;

create trigger trg_inv_reservations_guard before update or delete on inv_reservations
    for each row execute function guard_inv_reservation();

do $$
declare t text;
begin
    foreach t in array array['inv_ledger']
    loop
        execute format('create trigger trg_%s_append_only before update or delete on %I'
                       || ' for each row execute function forbid_mutation()', t, t);
    end loop;
end $$;

-- Warehouse, bin, item and lot facts are immutable once written; corrections are new rows.
do $$
declare t text;
begin
    foreach t in array array['inv_warehouses', 'inv_bins', 'inv_items', 'inv_lots']
    loop
        execute format('create trigger trg_%s_append_only before update or delete on %I'
                       || ' for each row execute function forbid_mutation()', t, t);
    end loop;
end $$;

alter table inv_warehouses   enable row level security;
alter table inv_bins         enable row level security;
alter table inv_lots         enable row level security;
alter table inv_ledger       enable row level security;
alter table inv_reservations enable row level security;
alter table inv_items        enable row level security;

create policy inv_warehouses_sel on inv_warehouses for select
    using (auth_has_farm_role(farm_id, 'field_operator'));
create policy inv_bins_sel on inv_bins for select
    using (auth_has_farm_role(farm_id, 'field_operator'));
create policy inv_lots_sel on inv_lots for select
    using (auth_has_farm_role(farm_id, 'field_operator'));
create policy inv_ledger_sel on inv_ledger for select
    using (auth_has_farm_role(farm_id, 'field_operator'));
create policy inv_reservations_sel on inv_reservations for select
    using (auth_has_farm_role(farm_id, 'field_operator'));
create policy inv_items_sel on inv_items for select
    using (auth_has_org_role(organization_id, 'field_operator'));

grant select on inv_warehouses, inv_bins, inv_lots, inv_ledger, inv_reservations, inv_items to authenticated;
