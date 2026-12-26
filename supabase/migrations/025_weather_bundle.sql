-- Bumi Agropastura Phase 2A - weather bundle. Forecasts are predictions: they live here only and are never
-- copied into field_readings or read by a calculation. The backend is the only writer; users may only read.

create table weather_forecasts (
    id              uuid primary key default gen_random_uuid(),
    farm_id         uuid not null references farms(id) on delete cascade,
    provider        text not null,
    forecast_date   date not null,
    fetched_at      timestamptz not null,
    -- NULL = the provider did not send it. Never 0.
    rain_mm         numeric(8,2) check (rain_mm >= 0),
    rain_prob_pct   smallint check (rain_prob_pct between 0 and 100),
    temp_max_c      numeric(5,2),
    temp_min_c      numeric(5,2),
    rh_mean_pct     numeric(5,2) check (rh_mean_pct between 0 and 100),
    wind_max_kmh    numeric(6,2) check (wind_max_kmh >= 0),
    et0_fao_mm      numeric(8,2) check (et0_fao_mm >= 0),
    weather_code    integer,
    created_at      timestamptz not null default now(),
    updated_at      timestamptz not null default now(),
    unique (farm_id, forecast_date)
);
-- the unique constraint already indexes (farm_id, forecast_date)

create table weather_sync_status (
    farm_id            uuid primary key references farms(id) on delete cascade,
    provider           text not null,
    last_fetched_at    timestamptz,           -- last successful fetch
    last_actuals_date  date,                  -- farm-local day whose actuals were imported
    last_status        text not null check (last_status in ('ok', 'failed', 'skipped_no_coords')),
    last_error         text,
    updated_at         timestamptz not null default now()
);

do $$
declare t text;
begin
    foreach t in array array['weather_forecasts', 'weather_sync_status'] loop
        execute format('alter table %I enable row level security', t);
        execute format('create policy %I on %I for select using (auth_has_farm_role(farm_id, ''field_operator''))',
                       t || '_sel', t);
        execute format('revoke insert, update, delete on %I from authenticated', t);
        execute format('grant select on %I to authenticated', t);
    end loop;
end $$;
