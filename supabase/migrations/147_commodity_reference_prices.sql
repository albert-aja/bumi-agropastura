-- Government commodity reference prices (Bank Indonesia PIHPS, Kemendag SP2KP).
-- Global official records shared by every organization: the server's feed worker writes them,
-- the API only reads them, and nothing here ever feeds costing, inventory, income or quotes.

-- BPS 2-digit province of the farm; null means the farm compares against the national price.
alter table farms add column if not exists province_code text;
alter table farms drop constraint if exists ck_farms_province_code;
alter table farms add constraint ck_farms_province_code check (province_code ~ '^[0-9]{2}$');

create table if not exists commodity_reference_prices (
    id                 uuid primary key default gen_random_uuid(),
    commodity_code     text not null,
    price_tier         text not null check (price_tier in
                           ('producer', 'wholesale', 'retail_traditional', 'retail_modern', 'retail_hnt')),
    province_code      text not null check (province_code = 'NATIONAL' or province_code ~ '^[0-9]{2}$'),
    region_label       text not null,
    age_band_years     text,                       -- reserved for Disbun oil palm TBS age-band tables
    price_idr          numeric(14,2) not null check (price_idr > 0),
    unit               text not null check (unit in ('kg', 'liter', 'head')),
    effective_date     date not null,
    source_agency      text not null check (source_agency in
                           ('kemendag_sp2kp', 'pihps_bi', 'bapanas', 'kkp', 'disbun')),
    source_variant_id  text not null,
    source_ref         text,
    fetched_at         timestamptz not null default now()
);

create unique index if not exists ux_commodity_reference_prices_source
    on commodity_reference_prices
       (source_agency, source_variant_id, price_tier, province_code, coalesce(age_band_years, ''), effective_date);
create index if not exists ix_commodity_reference_prices_lookup
    on commodity_reference_prices (province_code, commodity_code, price_tier, effective_date desc);

drop trigger if exists trg_commodity_reference_prices_immutable on commodity_reference_prices;
create trigger trg_commodity_reference_prices_immutable before update or delete on commodity_reference_prices
    for each row execute function forbid_mutation();

create table if not exists commodity_feed_sync_runs (
    id             uuid primary key default gen_random_uuid(),
    source_agency  text not null,
    started_at     timestamptz not null,
    finished_at    timestamptz not null,
    status         text not null check (status in ('success', 'partial', 'failed')),
    rows_inserted  int not null default 0 check (rows_inserted >= 0),
    last_error     text
);
create index if not exists ix_commodity_feed_sync_runs_latest
    on commodity_feed_sync_runs (source_agency, finished_at desc);

create or replace view current_commodity_reference_prices with (security_invoker = true) as
select distinct on (commodity_code, price_tier, province_code, coalesce(age_band_years, '')) *
  from commodity_reference_prices
 order by commodity_code, price_tier, province_code, coalesce(age_band_years, ''),
          effective_date desc, fetched_at desc;

-- Read-only for every API caller: with no farm or organization column, apply_api_policies() gives
-- bumi_api "false" write policies. Only the server's worker (no user context) writes.
alter table commodity_reference_prices enable row level security;
alter table commodity_feed_sync_runs enable row level security;

drop policy if exists commodity_reference_prices_read on commodity_reference_prices;
create policy commodity_reference_prices_read on commodity_reference_prices
    for select to authenticated, bumi_api using (true);
drop policy if exists commodity_feed_sync_runs_read on commodity_feed_sync_runs;
create policy commodity_feed_sync_runs_read on commodity_feed_sync_runs
    for select to authenticated, bumi_api using (true);

grant select on current_commodity_reference_prices to bumi_api;

call public.apply_api_policies();
