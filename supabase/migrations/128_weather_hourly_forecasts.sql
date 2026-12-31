-- Hourly weather forecast cache for sub-6-hour spray/fertilizer wash-off and drift timing.
-- Predictions only: never copied into field_readings or read by a calculation. The backend is the only writer.

create table weather_hourly_forecasts (
    id              uuid primary key default gen_random_uuid(),
    farm_id         uuid not null references farms(id) on delete cascade,
    provider        text not null,
    forecast_hour   timestamptz not null,
    fetched_at      timestamptz not null,
    -- NULL = the provider did not send it. Never 0.
    rain_mm         numeric(8,2) check (rain_mm >= 0),
    rain_prob_pct   smallint check (rain_prob_pct between 0 and 100),
    wind_kmh        numeric(6,2) check (wind_kmh >= 0),
    created_at      timestamptz not null default now(),
    updated_at      timestamptz not null default now(),
    unique (farm_id, forecast_hour)
);
-- the unique constraint already indexes (farm_id, forecast_hour)

alter table weather_hourly_forecasts enable row level security;

-- Matches WeatherController.forecast audience: field_operator+ or agronomist with water or sensors scope.
create policy weather_hourly_forecasts_sel on weather_hourly_forecasts
    for select using (
        auth_has_farm_role_or_specialist(farm_id, 'field_operator', array['agronomist'], 'water')
        or auth_has_farm_role_or_specialist(farm_id, 'field_operator', array['agronomist'], 'sensors')
    );
revoke insert, update, delete on weather_hourly_forecasts from authenticated;
grant select on weather_hourly_forecasts to authenticated;

call public.apply_api_policies();
