-- =====================================================================
-- 155_rain_delay_tags.sql
-- Rain-delay tag: nullable delay metadata on work_orders and an
-- append-only palm_harvest_rain_delays event table for oil palm
-- harvest rounds (palm_harvest_entries is append-only).
-- Missing rainfall values stay NULL (never coerced to 0).
-- =====================================================================

alter table work_orders
    add column if not exists delay_reason text
        check (delay_reason is null or delay_reason in ('rain_delayed')),
    add column if not exists delay_rainfall_mm numeric(10,2)
        check (delay_rainfall_mm is null or delay_rainfall_mm >= 0),
    add column if not exists delayed_at timestamptz,
    add column if not exists delayed_by uuid;

alter table work_orders
    drop constraint if exists ck_work_orders_delay;

alter table work_orders
    add constraint ck_work_orders_delay check (
        delay_reason is not null
        or (delay_rainfall_mm is null and delayed_at is null and delayed_by is null)
    );

create table if not exists palm_harvest_rain_delays (
    id                uuid primary key default gen_random_uuid(),
    farm_id           uuid not null references farms(id),
    harvest_entry_id  uuid not null references palm_harvest_entries(id),
    block_id          uuid not null,
    zone_id           uuid,
    delay_date        date not null,
    delay_reason      text not null default 'rain_delayed'
        check (delay_reason in ('rain_delayed')),
    delay_rainfall_mm numeric(10,2)
        check (delay_rainfall_mm is null or delay_rainfall_mm >= 0),
    delayed_at        timestamptz not null default now(),
    delayed_by        uuid not null,
    created_at        timestamptz not null default clock_timestamp(),
    foreign key (block_id, farm_id) references blocks(id, farm_id),
    foreign key (zone_id, farm_id) references zones(id, farm_id)
);

create index if not exists ix_palm_harvest_rain_delays_farm_entry
    on palm_harvest_rain_delays (farm_id, harvest_entry_id, delayed_at desc);

create trigger trg_palm_harvest_rain_delays_append_only
    before update or delete on palm_harvest_rain_delays
    for each row execute function forbid_mutation();

alter table palm_harvest_rain_delays enable row level security;

create policy palm_harvest_rain_delays_sel on palm_harvest_rain_delays
    for select using (auth_has_farm_role(farm_id, 'field_operator'));

create policy palm_harvest_rain_delays_api_ins on palm_harvest_rain_delays
    for insert to bumi_api
    with check (auth_has_farm_role(farm_id, 'field_operator'));

revoke insert, update, delete on palm_harvest_rain_delays from authenticated;
grant select on palm_harvest_rain_delays to authenticated;

call public.apply_api_policies();
