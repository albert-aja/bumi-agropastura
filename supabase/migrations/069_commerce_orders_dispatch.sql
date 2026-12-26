-- =====================================================================
-- 069_commerce_orders_dispatch.sql
-- H5 Slice 15: Purchase & sales orders, append-only weighbridge tickets
-- (building on 041_harvest_reconciliation truck_loads & mill_tickets),
-- and append-only lot dispatches linking trace_lots.
-- Missing prices stay NULL (never coerced to 0).
-- =====================================================================

create table com_orders (
    id              uuid primary key default gen_random_uuid(),
    organization_id uuid not null references organizations(id),
    farm_id         uuid not null references farms(id),
    order_code      text not null check (length(btrim(order_code)) between 1 and 40),
    direction       text not null check (direction in ('sale', 'purchase')),
    counterparty_id uuid not null,
    contract_id     uuid,
    quote_id        uuid,
    order_date      date not null,
    expected_date   date,
    status          text not null default 'draft' check (status in ('draft', 'confirmed', 'partial', 'fulfilled', 'cancelled')),
    notes           text check (notes is null or length(notes) <= 1000),
    created_by      uuid,
    created_at      timestamptz not null default now(),
    check (expected_date is null or expected_date >= order_date),
    unique (farm_id, order_code),
    unique (id, farm_id),
    foreign key (counterparty_id, farm_id) references com_counterparties(id, farm_id),
    foreign key (contract_id, farm_id) references com_contracts(id, farm_id),
    foreign key (quote_id, farm_id) references com_quotes(id, farm_id)
);

create index ix_com_orders_farm_status
    on com_orders (farm_id, status, order_date desc);
create index ix_com_orders_farm_counterparty
    on com_orders (farm_id, counterparty_id);

create table com_order_lines (
    id              uuid primary key default gen_random_uuid(),
    organization_id uuid not null references organizations(id),
    farm_id         uuid not null references farms(id),
    order_id        uuid not null,
    line_no         integer not null check (line_no >= 1),
    product_code    text not null check (length(btrim(product_code)) between 1 and 80),
    grade           text check (grade is null or length(btrim(grade)) <= 40),
    quantity        numeric(14,4) not null check (quantity > 0),
    uom_code        text not null references uom_definitions(code),
    unit_price_idr  numeric(16,2) check (unit_price_idr is null or unit_price_idr >= 0),
    line_total_idr  numeric(18,2) check (line_total_idr is null or line_total_idr >= 0),
    unique (order_id, line_no),
    foreign key (order_id, farm_id) references com_orders(id, farm_id) on delete cascade
);

create index ix_com_order_lines_order
    on com_order_lines (farm_id, order_id, line_no);

-- Append-only weighbridge tickets; optionally linked to 041 truck_loads / mill_tickets
create table com_weighbridge_tickets (
    id              uuid primary key default gen_random_uuid(),
    organization_id uuid not null references organizations(id),
    farm_id         uuid not null references farms(id),
    ticket_no       text not null check (length(btrim(ticket_no)) between 1 and 60),
    order_id        uuid,
    truck_load_id   uuid,
    mill_ticket_id  uuid,
    vehicle_plate   text not null check (length(btrim(vehicle_plate)) between 1 and 32),
    driver_name     text check (driver_name is null or length(btrim(driver_name)) <= 120),
    gross_kg        numeric(14,3) not null check (gross_kg > 0),
    tare_kg         numeric(14,3) not null check (tare_kg >= 0 and tare_kg < gross_kg),
    net_kg          numeric(14,3) generated always as (gross_kg - tare_kg) stored,
    deduction_kg    numeric(14,3) not null default 0 check (deduction_kg >= 0 and deduction_kg <= gross_kg - tare_kg),
    weighed_at      timestamptz not null,
    corrects_id     uuid unique,
    voided          boolean not null default false,
    notes           text check (notes is null or length(notes) <= 1000),
    created_by      uuid,
    created_at      timestamptz not null default now(),
    unique (id, farm_id),
    foreign key (order_id, farm_id) references com_orders(id, farm_id),
    foreign key (truck_load_id, farm_id) references truck_loads(id, farm_id),
    foreign key (mill_ticket_id, farm_id) references mill_tickets(id, farm_id),
    foreign key (corrects_id, farm_id) references com_weighbridge_tickets(id, farm_id)
);

create index ix_com_weighbridge_farm_weighed
    on com_weighbridge_tickets (farm_id, weighed_at desc);

create trigger trg_com_weighbridge_tickets_append_only
    before update or delete on com_weighbridge_tickets
    for each row execute function forbid_mutation();

create view current_com_weighbridge_tickets with (security_invoker = true) as
    select t.*
      from com_weighbridge_tickets t
     where not t.voided
       and not exists (select 1 from com_weighbridge_tickets c where c.corrects_id = t.id);

-- Append-only lot dispatches linking trace_lots to orders and optional weighbridge tickets
create table com_lot_dispatches (
    id                    uuid primary key default gen_random_uuid(),
    organization_id       uuid not null references organizations(id),
    farm_id               uuid not null references farms(id),
    dispatch_code         text not null check (length(btrim(dispatch_code)) between 1 and 40),
    order_id              uuid not null,
    trace_lot_id          uuid not null references trace_lots(id),
    weighbridge_ticket_id uuid,
    quantity              numeric(14,4) not null check (quantity > 0),
    uom_code              text not null references uom_definitions(code),
    weight_kg             numeric(14,3) check (weight_kg is null or weight_kg >= 0),
    dispatched_on         date not null,
    notes                 text check (notes is null or length(notes) <= 1000),
    created_by            uuid,
    created_at            timestamptz not null default now(),
    unique (farm_id, dispatch_code),
    foreign key (order_id, farm_id) references com_orders(id, farm_id),
    foreign key (weighbridge_ticket_id, farm_id) references com_weighbridge_tickets(id, farm_id)
);

create index ix_com_lot_dispatches_farm_date
    on com_lot_dispatches (farm_id, dispatched_on desc);
create index ix_com_lot_dispatches_order
    on com_lot_dispatches (farm_id, order_id);

create trigger trg_com_lot_dispatches_append_only
    before update or delete on com_lot_dispatches
    for each row execute function forbid_mutation();

-- RLS: selectable by supervisor+ (API masks order line prices for non-managers).
-- All writes go through Java API enforcing commerce scope & commerce_b2b module flag.
alter table com_orders              enable row level security;
alter table com_order_lines         enable row level security;
alter table com_weighbridge_tickets enable row level security;
alter table com_lot_dispatches      enable row level security;

create policy com_orders_sel on com_orders
    for select using (auth_has_farm_role(farm_id, 'supervisor'));
create policy com_order_lines_sel on com_order_lines
    for select using (auth_has_farm_role(farm_id, 'supervisor'));
create policy com_weighbridge_tickets_sel on com_weighbridge_tickets
    for select using (auth_has_farm_role(farm_id, 'supervisor'));
create policy com_lot_dispatches_sel on com_lot_dispatches
    for select using (auth_has_farm_role(farm_id, 'supervisor'));

revoke insert, update, delete on com_orders, com_order_lines, com_weighbridge_tickets, com_lot_dispatches from authenticated;
grant select on com_orders, com_order_lines, com_weighbridge_tickets, current_com_weighbridge_tickets,
    com_lot_dispatches to authenticated;
