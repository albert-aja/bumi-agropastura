-- Sale dispatch: ship a customer hold, post stock out, record revenue and freight.
alter table fertilizer_stock_movements drop constraint fertilizer_stock_movements_movement_type_check;
alter table fertilizer_stock_movements add constraint fertilizer_stock_movements_movement_type_check
    check (movement_type in ('produced', 'curing_loss', 'packed_out', 'packed_in', 'internal_transfer', 'sale_out'));

create table fertilizer_dispatches (
    id             uuid primary key default gen_random_uuid(),
    farm_id        uuid not null references farms(id),
    reservation_id uuid not null references fertilizer_reservations(id),
    batch_id       uuid not null references fertilizer_batches(id),
    sku_id         uuid references fertilizer_skus(id),
    packs          int check (packs > 0),
    quantity       numeric(14,4) check (quantity > 0),
    unit_price     numeric(14,4) not null check (unit_price >= 0),   -- per pack or per bulk unit
    revenue        numeric(16,4) not null check (revenue >= 0),
    cost_of_goods  numeric(16,4) not null check (cost_of_goods >= 0),
    freight_cost   numeric(16,4) not null check (freight_cost >= 0),
    currency       text not null,
    dispatched_on  date not null,
    document_ref   text,
    recorded_by    uuid not null,
    created_at     timestamptz not null default now(),
    constraint ck_fert_dispatch_unit check ((sku_id is null) = (packs is null) and (sku_id is null) = (quantity is not null))
);
create index ix_fert_dispatch_farm on fertilizer_dispatches (farm_id, dispatched_on);
create trigger trg_fertilizer_dispatches_append_only before update or delete on fertilizer_dispatches
    for each row execute function forbid_mutation();
alter table fertilizer_dispatches enable row level security;
-- revenue is commercial data
create policy fertilizer_dispatches_sel on fertilizer_dispatches for select
    using (auth_has_farm_role(farm_id, 'field_operator') and auth_has_farm_scope(farm_id, 'commerce'));
grant select on fertilizer_dispatches to authenticated;
