-- =====================================================================
-- 068_commerce_contacts_contracts.sql
-- H5 Slice 14: Customers, suppliers, price contracts, and quotes.
-- Strictly gated by org_module_configs.module_key = 'commerce_b2b'
-- (OFF by default in 009_h1_foundation_hooks.sql) and scope 'commerce'.
-- Commercial records only — NO banking, NO payment processing.
-- Missing prices stay NULL (never coerced to 0).
-- =====================================================================

create table com_counterparties (
    id                 uuid primary key default gen_random_uuid(),
    organization_id    uuid not null references organizations(id),
    farm_id            uuid not null references farms(id),
    code               text not null check (length(btrim(code)) between 1 and 40),
    name               text not null check (length(btrim(name)) between 1 and 160),
    party_kind         text not null check (party_kind in ('customer', 'supplier', 'both')),
    tax_id             text check (tax_id is null or length(btrim(tax_id)) <= 60),
    contact_name       text check (contact_name is null or length(btrim(contact_name)) <= 120),
    phone              text check (phone is null or length(btrim(phone)) <= 40),
    email              text check (email is null or length(btrim(email)) <= 160),
    address            text check (address is null or length(address) <= 500),
    payment_terms_days integer check (payment_terms_days is null or payment_terms_days >= 0),
    active             boolean not null default true,
    notes              text check (notes is null or length(notes) <= 1000),
    created_by         uuid,
    created_at         timestamptz not null default now(),
    unique (farm_id, code),
    unique (id, farm_id)
);

create index ix_com_counterparties_farm_active
    on com_counterparties (farm_id, active, code);

create table com_contracts (
    id              uuid primary key default gen_random_uuid(),
    organization_id uuid not null references organizations(id),
    farm_id         uuid not null references farms(id),
    contract_code   text not null check (length(btrim(contract_code)) between 1 and 40),
    direction       text not null check (direction in ('sale', 'purchase')),
    counterparty_id uuid not null,
    product_code    text not null check (length(btrim(product_code)) between 1 and 80),
    uom_code        text not null references uom_definitions(code),
    unit_price_idr  numeric(16,2) check (unit_price_idr is null or unit_price_idr >= 0),
    min_qty         numeric(14,4) check (min_qty is null or min_qty >= 0),
    max_qty         numeric(14,4) check (max_qty is null or max_qty >= 0),
    valid_from      date not null,
    valid_to        date,
    status          text not null default 'draft' check (status in ('draft', 'active', 'expired', 'cancelled')),
    notes           text check (notes is null or length(notes) <= 1000),
    created_by      uuid,
    created_at      timestamptz not null default now(),
    check (valid_to is null or valid_to >= valid_from),
    check (min_qty is null or max_qty is null or max_qty >= min_qty),
    unique (farm_id, contract_code),
    unique (id, farm_id),
    foreign key (counterparty_id, farm_id) references com_counterparties(id, farm_id)
);

create index ix_com_contracts_farm_status
    on com_contracts (farm_id, status, valid_from desc);
create index ix_com_contracts_farm_counterparty
    on com_contracts (farm_id, counterparty_id);

create table com_quotes (
    id              uuid primary key default gen_random_uuid(),
    organization_id uuid not null references organizations(id),
    farm_id         uuid not null references farms(id),
    quote_code      text not null check (length(btrim(quote_code)) between 1 and 40),
    direction       text not null check (direction in ('sale', 'purchase')),
    counterparty_id uuid not null,
    contract_id     uuid,
    product_code    text not null check (length(btrim(product_code)) between 1 and 80),
    quantity        numeric(14,4) not null check (quantity > 0),
    uom_code        text not null references uom_definitions(code),
    unit_price_idr  numeric(16,2) check (unit_price_idr is null or unit_price_idr >= 0),
    total_amount_idr numeric(18,2) check (total_amount_idr is null or total_amount_idr >= 0),
    valid_until     date,
    status          text not null default 'draft' check (status in ('draft', 'sent', 'accepted', 'rejected', 'expired')),
    notes           text check (notes is null or length(notes) <= 1000),
    created_by      uuid,
    created_at      timestamptz not null default now(),
    unique (farm_id, quote_code),
    unique (id, farm_id),
    foreign key (counterparty_id, farm_id) references com_counterparties(id, farm_id),
    foreign key (contract_id, farm_id) references com_contracts(id, farm_id)
);

create index ix_com_quotes_farm_status
    on com_quotes (farm_id, status, created_at desc);
create index ix_com_quotes_farm_counterparty
    on com_quotes (farm_id, counterparty_id);

-- RLS: all writes go through Java API (enforcing commerce scope + commerce_b2b switch).
-- Counterparties visible to field operators; price-sensitive contracts & quotes manager-only.
alter table com_counterparties enable row level security;
alter table com_contracts      enable row level security;
alter table com_quotes         enable row level security;

create policy com_counterparties_sel on com_counterparties
    for select using (auth_has_farm_role(farm_id, 'field_operator'));
create policy com_contracts_sel on com_contracts
    for select using (auth_has_farm_role(farm_id, 'manager'));
create policy com_quotes_sel on com_quotes
    for select using (auth_has_farm_role(farm_id, 'manager'));

revoke insert, update, delete on com_counterparties, com_contracts, com_quotes from authenticated;
grant select on com_counterparties, com_contracts, com_quotes to authenticated;
