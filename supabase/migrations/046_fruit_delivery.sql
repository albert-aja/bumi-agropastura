-- =====================================================================
-- 046_fruit_delivery.sql
-- Fresh fruit bunch delivery: mill grading cuts on tickets and ticket prices.
-- Builds on 041_harvest_reconciliation.sql (foreign keys reference mill_tickets).
-- Records are append-only: a correction is a new row naming corrects_id.
-- Grading cuts are supervisor-only; prices require supervisor + commerce scope.
-- =====================================================================

-- 1. Grading cut breakdown per exact ticket version (not ticket root_id)
create table mill_ticket_gradings (
    ticket_id    uuid not null,
    farm_id      uuid not null references farms(id),
    reason       text not null check (reason in ('unripe', 'rotten', 'long_stalk', 'dirt', 'water', 'other')),
    kg           numeric(14,3) not null check (kg > 0),
    percent      numeric(5,2) check (percent is null or (percent > 0 and percent <= 100)),
    recorded_by  uuid not null,
    created_at   timestamptz not null default now(),
    primary key (ticket_id, reason),
    foreign key (ticket_id, farm_id) references mill_tickets(id, farm_id)
);
create index ix_mill_ticket_gradings_farm on mill_ticket_gradings (farm_id);

create trigger trg_mill_ticket_gradings_append_only
    before update or delete on mill_ticket_gradings
    for each row execute function forbid_mutation();

alter table mill_ticket_gradings enable row level security;
create policy mill_ticket_gradings_sel on mill_ticket_gradings
    for select using (auth_has_farm_role(farm_id, 'supervisor'));
grant select on mill_ticket_gradings to authenticated;

-- 2. Ticket prices (append-only, attached to ticket_root_id)
create table ticket_prices (
    id              uuid primary key,
    farm_id         uuid not null references farms(id),
    ticket_root_id  uuid not null,
    price_per_kg    numeric(14,4) not null check (price_per_kg > 0),
    currency        text not null default 'IDR' check (currency = 'IDR'),
    priced_on       date not null,
    note            text check (note is null or length(note) <= 500),
    corrects_id     uuid unique,
    voided          boolean not null default false,
    recorded_by     uuid not null,
    created_at      timestamptz not null default clock_timestamp(),
    unique (id, farm_id),
    foreign key (ticket_root_id, farm_id) references mill_tickets(id, farm_id),
    foreign key (corrects_id, farm_id) references ticket_prices(id, farm_id)
);
create index ix_ticket_prices_ticket on ticket_prices (ticket_root_id);
create index ix_ticket_prices_farm on ticket_prices (farm_id, priced_on desc);

create trigger trg_ticket_prices_append_only
    before update or delete on ticket_prices
    for each row execute function forbid_mutation();

create view current_ticket_prices with (security_invoker = true) as
    select * from ticket_prices r
     where not r.voided and not exists (select 1 from ticket_prices c where c.corrects_id = r.id);

alter table ticket_prices enable row level security;
create policy ticket_prices_sel on ticket_prices
    for select using (auth_has_farm_role(farm_id, 'supervisor') and auth_has_farm_scope(farm_id, 'commerce'));
grant select on ticket_prices, current_ticket_prices to authenticated;
