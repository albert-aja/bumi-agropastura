-- =====================================================================
-- 125_contract_farming_kemitraan.sql
-- Contract farming & livestock caretaking (kemitraan: inti-plasma &
-- titip ternak / gaduhan).
-- Gated by org_module_configs.module_key = 'commerce_b2b' and scope
-- 'commerce'. Management settlement records ONLY — ZERO banking,
-- ZERO payment execution, ZERO disbursement.
-- Missing monetary values stay NULL (never coerced to 0).
-- Historical advances, returns, and settlements are append-only.
-- =====================================================================

-- 1. Extend com_counterparties.party_kind to include 'partner'
alter table com_counterparties drop constraint if exists com_counterparties_party_kind_check;
alter table com_counterparties add constraint com_counterparties_party_kind_check
    check (party_kind in ('customer', 'supplier', 'both', 'partner'));

-- 2. Add ownership_mode and partner_id to blocks, animal_groups, and water_units
alter table blocks
    add column if not exists ownership_mode text not null default 'own',
    add column if not exists partner_id uuid;
alter table blocks drop constraint if exists ck_blocks_ownership_mode;
alter table blocks add constraint ck_blocks_ownership_mode
    check (ownership_mode in ('own', 'inti_plasma', 'gaduhan'));
alter table blocks drop constraint if exists ck_blocks_ownership_partner;
alter table blocks add constraint ck_blocks_ownership_partner
    check ((ownership_mode = 'own' and partner_id is null)
        or (ownership_mode <> 'own' and partner_id is not null));
alter table blocks drop constraint if exists fk_blocks_partner_farm;
alter table blocks add constraint fk_blocks_partner_farm
    foreign key (partner_id, farm_id) references com_counterparties(id, farm_id);
create index if not exists ix_blocks_farm_partner
    on blocks (farm_id, partner_id) where partner_id is not null;

alter table animal_groups
    add column if not exists ownership_mode text not null default 'own',
    add column if not exists partner_id uuid;
alter table animal_groups drop constraint if exists ck_animal_groups_ownership_mode;
alter table animal_groups add constraint ck_animal_groups_ownership_mode
    check (ownership_mode in ('own', 'inti_plasma', 'gaduhan'));
alter table animal_groups drop constraint if exists ck_animal_groups_ownership_partner;
alter table animal_groups add constraint ck_animal_groups_ownership_partner
    check ((ownership_mode = 'own' and partner_id is null)
        or (ownership_mode <> 'own' and partner_id is not null));
alter table animal_groups drop constraint if exists fk_animal_groups_partner_farm;
alter table animal_groups add constraint fk_animal_groups_partner_farm
    foreign key (partner_id, farm_id) references com_counterparties(id, farm_id);
create index if not exists ix_animal_groups_farm_partner
    on animal_groups (farm_id, partner_id) where partner_id is not null;

alter table water_units
    add column if not exists ownership_mode text not null default 'own',
    add column if not exists partner_id uuid;
alter table water_units drop constraint if exists ck_water_units_ownership_mode;
alter table water_units add constraint ck_water_units_ownership_mode
    check (ownership_mode in ('own', 'inti_plasma', 'gaduhan'));
alter table water_units drop constraint if exists ck_water_units_ownership_partner;
alter table water_units add constraint ck_water_units_ownership_partner
    check ((ownership_mode = 'own' and partner_id is null)
        or (ownership_mode <> 'own' and partner_id is not null));
alter table water_units drop constraint if exists fk_water_units_partner_farm;
alter table water_units add constraint fk_water_units_partner_farm
    foreign key (partner_id, farm_id) references com_counterparties(id, farm_id);
create index if not exists ix_water_units_farm_partner
    on water_units (farm_id, partner_id) where partner_id is not null;

-- 3. Partnership agreements (com_partnerships)
create table com_partnerships (
    id                          uuid primary key default gen_random_uuid(),
    organization_id             uuid not null references organizations(id),
    farm_id                     uuid not null references farms(id),
    agreement_code              text not null check (length(btrim(agreement_code)) between 1 and 40),
    scheme                      text not null check (scheme in ('inti_plasma', 'gaduhan')),
    partner_id                  uuid not null,
    asset_type                  text not null check (asset_type in ('block', 'herd', 'pond')),
    asset_id                    uuid not null,
    commodity_code              text not null check (length(btrim(commodity_code)) between 1 and 80),
    start_date                  date not null,
    end_date                    date,
    buyback_unit_price_idr      numeric(16,2) check (buyback_unit_price_idr is null or buyback_unit_price_idr >= 0),
    buyback_uom_code            text references uom_definitions(code),
    partner_profit_share_pct    numeric(5,2) check (partner_profit_share_pct is null or (partner_profit_share_pct >= 0 and partner_profit_share_pct <= 100)),
    partner_offspring_share_pct numeric(5,2) check (partner_offspring_share_pct is null or (partner_offspring_share_pct >= 0 and partner_offspring_share_pct <= 100)),
    offspring_split_rule        text check (offspring_split_rule is null or offspring_split_rule in ('maro_50_50', 'mertelu_1_3', 'custom_pct', 'alternate_head')),
    status                      text not null default 'active' check (status in ('draft', 'active', 'settled', 'terminated')),
    notes                       text check (notes is null or length(notes) <= 1000),
    created_by                  uuid,
    created_at                  timestamptz not null default now(),
    check (end_date is null or end_date >= start_date),
    unique (farm_id, agreement_code),
    unique (id, farm_id),
    foreign key (partner_id, farm_id) references com_counterparties(id, farm_id)
);

create index ix_com_partnerships_farm_status
    on com_partnerships (farm_id, status, start_date desc);
create index ix_com_partnerships_farm_partner
    on com_partnerships (farm_id, partner_id);
create index ix_com_partnerships_farm_asset
    on com_partnerships (farm_id, asset_type, asset_id);

-- Farm-scoped polymorphic asset integrity trigger (follows migration 124 pattern)
create or replace function check_com_partnership_asset_farm()
returns trigger language plpgsql as $$
declare
    v_found boolean := false;
begin
    case new.asset_type
        when 'block' then
            select exists(select 1 from blocks where id = new.asset_id and farm_id = new.farm_id) into v_found;
        when 'herd' then
            select exists(select 1 from animal_groups where id = new.asset_id and farm_id = new.farm_id) into v_found;
        when 'pond' then
            select exists(select 1 from water_units where id = new.asset_id and farm_id = new.farm_id) into v_found;
        else
            raise exception 'unsupported asset_type: %', new.asset_type
                using errcode = '23514';
    end case;

    if not v_found then
        raise exception 'asset % (%) does not belong to farm %',
            new.asset_type, new.asset_id, new.farm_id
            using errcode = '23503';
    end if;

    return new;
end $$;

create trigger trg_com_partnerships_check_asset_farm
    before insert or update of farm_id, asset_type, asset_id on com_partnerships
    for each row execute function check_com_partnership_asset_farm();

-- 4. Append-only input advances (saprodi, DOC/seedlings, feed, vet supplies)
create table com_partnership_advances (
    id                uuid primary key default gen_random_uuid(),
    organization_id   uuid not null references organizations(id),
    farm_id           uuid not null references farms(id),
    partnership_id    uuid not null,
    advance_code      text not null check (length(btrim(advance_code)) between 1 and 40),
    category          text not null check (category in ('saprodi', 'doc_seedling', 'feed', 'vet_supply', 'other')),
    item_name         text not null check (length(btrim(item_name)) between 1 and 160),
    quantity          numeric(14,4) not null check (quantity > 0),
    uom_code          text not null references uom_definitions(code),
    unit_value_idr    numeric(16,2) check (unit_value_idr is null or unit_value_idr >= 0),
    total_value_idr   numeric(18,2) check (total_value_idr is null or total_value_idr >= 0),
    issued_on         date not null,
    voids_advance_id  uuid,
    notes             text check (notes is null or length(notes) <= 1000),
    recorded_by       uuid,
    created_at        timestamptz not null default now(),
    unique (farm_id, advance_code),
    unique (id, farm_id),
    foreign key (partnership_id, farm_id) references com_partnerships(id, farm_id),
    foreign key (voids_advance_id, farm_id) references com_partnership_advances(id, farm_id)
);

create unique index ux_com_partnership_advances_voids
    on com_partnership_advances (farm_id, voids_advance_id)
    where voids_advance_id is not null;

create index ix_com_partnership_advances_partnership_date
    on com_partnership_advances (farm_id, partnership_id, issued_on desc);

create trigger trg_com_partnership_advances_immutable
    before update or delete on com_partnership_advances
    for each row execute function forbid_mutation();

-- 5. Append-only returns & splits (harvest buybacks, offspring splits, profit splits)
create table com_partnership_returns (
    id                      uuid primary key default gen_random_uuid(),
    organization_id         uuid not null references organizations(id),
    farm_id                 uuid not null references farms(id),
    partnership_id          uuid not null,
    return_code             text not null check (length(btrim(return_code)) between 1 and 40),
    return_kind             text not null check (return_kind in ('harvest_buyback', 'offspring_split', 'profit_split')),
    recorded_on             date not null,
    product_code            text check (product_code is null or length(btrim(product_code)) between 1 and 80),
    quantity                numeric(14,4) check (quantity is null or quantity > 0),
    uom_code                text references uom_definitions(code),
    unit_price_idr          numeric(16,2) check (unit_price_idr is null or unit_price_idr >= 0),
    gross_value_idr         numeric(18,2) check (gross_value_idr is null or gross_value_idr >= 0),
    offspring_total_head    integer check (offspring_total_head is null or offspring_total_head > 0),
    offspring_partner_head  integer check (offspring_partner_head is null or offspring_partner_head >= 0),
    offspring_owner_head    integer check (offspring_owner_head is null or offspring_owner_head >= 0),
    voids_return_id         uuid,
    notes                   text check (notes is null or length(notes) <= 1000),
    recorded_by             uuid,
    created_at              timestamptz not null default now(),
    check (offspring_total_head is null or (coalesce(offspring_partner_head, 0) + coalesce(offspring_owner_head, 0) = offspring_total_head)),
    unique (farm_id, return_code),
    unique (id, farm_id),
    foreign key (partnership_id, farm_id) references com_partnerships(id, farm_id),
    foreign key (voids_return_id, farm_id) references com_partnership_returns(id, farm_id)
);

create unique index ux_com_partnership_returns_voids
    on com_partnership_returns (farm_id, voids_return_id)
    where voids_return_id is not null;

create index ix_com_partnership_returns_partnership_date
    on com_partnership_returns (farm_id, partnership_id, recorded_on desc);

create trigger trg_com_partnership_returns_immutable
    before update or delete on com_partnership_returns
    for each row execute function forbid_mutation();

-- 6. Append-only management settlement records (ZERO payment/bank columns)
create table com_partnership_settlements (
    id                          uuid primary key default gen_random_uuid(),
    organization_id             uuid not null references organizations(id),
    farm_id                     uuid not null references farms(id),
    partnership_id              uuid not null,
    settlement_code             text not null check (length(btrim(settlement_code)) between 1 and 40),
    period_start                date not null,
    period_end                  date not null,
    scheme                      text not null check (scheme in ('inti_plasma', 'gaduhan')),
    advance_count               integer not null default 0 check (advance_count >= 0),
    return_count                integer not null default 0 check (return_count >= 0),
    unpriced_item_count         integer not null default 0 check (unpriced_item_count >= 0),
    total_advances_idr          numeric(18,2),
    total_gross_returns_idr     numeric(18,2),
    net_profit_idr              numeric(18,2),
    partner_profit_share_pct    numeric(5,2),
    partner_share_idr           numeric(18,2),
    owner_share_idr             numeric(18,2),
    net_partner_entitlement_idr numeric(18,2),
    offspring_total_head        integer not null default 0 check (offspring_total_head >= 0),
    offspring_partner_head      integer not null default 0 check (offspring_partner_head >= 0),
    offspring_owner_head        integer not null default 0 check (offspring_owner_head >= 0),
    supersedes_settlement_id    uuid,
    notes                       text check (notes is null or length(notes) <= 1000),
    recorded_by                 uuid,
    created_at                  timestamptz not null default now(),
    check (period_end >= period_start),
    unique (farm_id, settlement_code),
    unique (id, farm_id),
    foreign key (partnership_id, farm_id) references com_partnerships(id, farm_id),
    foreign key (supersedes_settlement_id, farm_id) references com_partnership_settlements(id, farm_id)
);

create index ix_com_partnership_settlements_partnership
    on com_partnership_settlements (farm_id, partnership_id, created_at desc);

create trigger trg_com_partnership_settlements_immutable
    before update or delete on com_partnership_settlements
    for each row execute function forbid_mutation();

-- 7. Row-Level Security
alter table com_partnerships            enable row level security;
alter table com_partnership_advances    enable row level security;
alter table com_partnership_returns     enable row level security;
alter table com_partnership_settlements enable row level security;

create policy com_partnerships_sel on com_partnerships
    for select using (auth_has_farm_role(farm_id, 'field_operator'));
create policy com_partnership_advances_sel on com_partnership_advances
    for select using (auth_has_farm_role(farm_id, 'field_operator'));
create policy com_partnership_returns_sel on com_partnership_returns
    for select using (auth_has_farm_role(farm_id, 'field_operator'));
create policy com_partnership_settlements_sel on com_partnership_settlements
    for select using (auth_has_farm_role(farm_id, 'manager'));

call public.apply_api_policies();
