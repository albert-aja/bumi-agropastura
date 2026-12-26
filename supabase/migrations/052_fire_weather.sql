-- Bumi Agropastura - daily Canadian FWI fire weather inputs and computed codes per farm.
-- Missing days are omitted and restart the chain; backend writes only.

create table fire_weather_days (
    farm_id      uuid not null references farms(id) on delete cascade,
    weather_date date not null,
    temp_c       numeric(5,2) not null,
    rh_pct       numeric(5,2) not null,
    wind_kmh     numeric(6,2) not null,
    rain_24_mm   numeric(8,2) not null,
    ffmc         numeric(6,2) not null,
    dmc          numeric(7,2) not null,
    dc           numeric(7,2) not null,
    isi          numeric(6,2) not null,
    bui          numeric(7,2) not null,
    fwi          numeric(6,2) not null,
    chain_start  date not null,
    fetched_at   timestamptz not null default now(),
    primary key (farm_id, weather_date)
);

alter table fire_weather_days enable row level security;
create policy fire_weather_days_sel on fire_weather_days for select
    using (auth_has_farm_role(farm_id, 'field_operator'));
revoke insert, update, delete on fire_weather_days from authenticated;
grant select on fire_weather_days to authenticated;
