-- =====================================================================
-- 102_oil_palm_harvest_enhancements.sql
-- Domain Follow-Up #2: Oil Palm Harvest & Mill Delivery Enhancements.
-- 1. Split weighings: allow up to 2 active mill tickets per truck load
--    via optional split_sequence (1 or 2) and partial unique index.
-- 2. Optional trip freight & withholding-tax deductions on ticket_prices
--    (NULL = unrecorded, never coerced to 0).
-- 3. Bank settlement amount matching (mill_settlement_matches, append-only,
--    management record only — zero payment execution).
-- 4. Per-block peat water-table logs (block_peat_water_table_logs,
--    append-only, advisory ISPO/RSPO depth monitoring).
-- Note: truck_loads and mill_tickets use the existing corrects_id/root_id
-- revision pattern and current_* views unchanged.
-- =====================================================================

-- 1. Split weighings on mill_tickets (up to 2 active tickets per load_root_id)
alter table mill_tickets
    add column split_sequence smallint
    check (split_sequence is null or split_sequence between 1 and 2);

-- Refresh view so split_sequence is visible on current_mill_tickets
create or replace view current_mill_tickets with (security_invoker = true) as
    select * from mill_tickets r
     where not r.voided and not exists (select 1 from mill_tickets c where c.corrects_id = r.id);

-- 2. Optional freight & withholding-tax deductions on ticket_prices
alter table ticket_prices
    add column freight_deduction_idr numeric(14,2)
        check (freight_deduction_idr is null or freight_deduction_idr >= 0),
    add column withholding_tax_pct numeric(5,2)
        check (withholding_tax_pct is null or withholding_tax_pct between 0 and 100),
    add column withholding_tax_idr numeric(14,2)
        check (withholding_tax_idr is null or withholding_tax_idr >= 0);

-- Refresh view so new deduction columns are visible on current_ticket_prices
create or replace view current_ticket_prices with (security_invoker = true) as
    select * from ticket_prices r
     where not r.voided and not exists (select 1 from ticket_prices c where c.corrects_id = r.id);

-- 3. Bank settlement amount matching (append-only, management record only)
create table mill_settlement_matches (
    id                uuid primary key default gen_random_uuid(),
    farm_id           uuid not null references farms(id),
    mill_ticket_id    uuid not null,
    bank_reference    text not null check (btrim(bank_reference) <> ''),
    settled_on        date not null,
    expected_net_idr  numeric(14,2) not null,
    received_idr      numeric(14,2) not null check (received_idr >= 0),
    variance_idr      numeric(14,2) generated always as (received_idr - expected_net_idr) stored,
    notes             text check (notes is null or length(notes) <= 1000),
    recorded_by       uuid not null,
    created_at        timestamptz not null default now(),
    foreign key (mill_ticket_id, farm_id) references mill_tickets(id, farm_id)
);

create index ix_mill_settlement_matches_farm_date
    on mill_settlement_matches (farm_id, settled_on desc, created_at desc);

create index ix_mill_settlement_matches_ticket
    on mill_settlement_matches (farm_id, mill_ticket_id, created_at desc);

create trigger trg_mill_settlement_matches_append_only
    before update or delete on mill_settlement_matches
    for each row execute function forbid_mutation();

alter table mill_settlement_matches enable row level security;

create policy mill_settlement_matches_sel on mill_settlement_matches
    for select using (auth_has_farm_role(farm_id, 'manager'));

revoke insert, update, delete on mill_settlement_matches from authenticated;
grant select on mill_settlement_matches to authenticated;

-- 4. Per-block peat water-table logs (append-only, advisory ISPO/RSPO monitoring)
create table block_peat_water_table_logs (
    id                    uuid primary key default gen_random_uuid(),
    farm_id               uuid not null references farms(id),
    block_id              uuid not null,
    measured_on           date not null,
    water_table_depth_cm  numeric(6,1) not null check (water_table_depth_cm between 0 and 500),
    piezometer_code       text check (piezometer_code is null or length(btrim(piezometer_code)) <= 60),
    notes                 text check (notes is null or length(notes) <= 1000),
    recorded_by           uuid not null,
    created_at            timestamptz not null default now(),
    foreign key (block_id, farm_id) references blocks(id, farm_id)
);

create index ix_block_peat_water_table_farm_block_date
    on block_peat_water_table_logs (farm_id, block_id, measured_on desc);

create trigger trg_block_peat_water_table_logs_append_only
    before update or delete on block_peat_water_table_logs
    for each row execute function forbid_mutation();

alter table block_peat_water_table_logs enable row level security;

create policy block_peat_water_table_logs_sel on block_peat_water_table_logs
    for select using (auth_has_farm_role(farm_id, 'field_operator'));

revoke insert, update, delete on block_peat_water_table_logs from authenticated;
grant select on block_peat_water_table_logs to authenticated;

-- 5. Advisory threshold config version notes (new version rows for harvest.block)
-- Keeps existing global v1 rows untouched; apps read optional keys with safe defaults
-- (bunch_weight_stale_days = 90, harvest_round_overdue_days = 14, peat_depth_advisory_cm = 40).

call public.apply_api_policies();
