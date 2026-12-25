# Phase 2A — Weather Bundle: design and file plan

Date: 2026-12-24. Status: approved 2026-12-25 (server keeps imported values). Built in worktree `bumi-weather`, branch `feat/weather-bundle`.
The requirements are the user's Phase 2A brief; this file holds what the repo audit adds.

## Audit facts

- Next migration: `036_weather_bundle.sql` (highest on all branches: 035).
- `farms` already has `latitude`, `longitude`, `elevation_m` (002) and `timezone` (001). Dev seed `003_gis_dev_seed.sql` sets coordinates.
- `field_readings` allows `weather_api` / `imported` already. It also has `temp_min`, `rh_mean`, `et0_forecast` (water_balance@2 inputs).
- `InputService.saveReading` writes revisions and queues `late_data`. It keeps unsent temp_min / rh / et0_forecast, but not soil moisture.
- Web has no endpoint to read a zone's current reading, and `DailyInputForm` starts blank.
- Mobile also posts `/readings` (`ops_forms.dart`).
- Current branch `feat/iot-sensor-screens` has 12 uncommitted files, including `api.ts`, `client.ts`, `en.ts`, `id.ts`.

## Problems found, with fixes

1. **A manual save wipes imported values.** Operator enters only rain; temp_max and ET0 are saved as `missing`. The daily import already ran, so they are not refilled.
   Fix (proposed, needs a yes): in `saveReading`, an incoming `missing` rainfall / temp_max / ET0 keeps the previous value when that value is `weather_api / imported`. Covers web, mobile and offline queue. Cost: an operator cannot blank an API value, only replace it.
2. **Import and operator save can race.** A stale merge could overwrite a just-saved measured value.
   Fix: both paths take `pg_advisory_xact_lock` on (zone, date); the importer reads and merges inside that lock.
3. **Provenance cannot be shown today.** Add `GET /api/v1/farms/{farmId}/zones/{zoneId}/readings/{date}` (field_operator+) and prefill `DailyInputForm` with value, source, quality.

## Builder calls (correct if wrong)

- Merge: fill `missing`; refresh an earlier `weather_api / imported` value if the API value changed; leave everything else (measured, estimated, carried_forward, simulated) untouched.
- Only rainfall, temp_max, ET0 are imported, as briefed. `temp_min`, `rh_mean`, `et0_forecast` stay untouched.
- `last_actuals_date` advances only when the fetch worked and at least one of the three values is present. Else retry next tick.
- `past_days=1` means a server outage longer than a day leaves a gap. No backfill.
- Stored forecast rows are today (farm-local) and later; yesterday is used for actuals only.
- "Next 48h" = today + tomorrow. If either day's value is null, show a dash, never a partial sum.
- `last_error` stores a short reason only, never the URL (it can carry the API key).
- Tests never call the real Open-Meteo.

## Layout

Backend `com.bumi.agropastura.weather`: `WeatherProvider`, `OpenMeteoWeatherProvider` (with pure parser), `WeatherModels` (provider records), `WeatherReadingMerger` (pure), `WeatherSyncService`, `WeatherSyncWorker`, `WeatherController`, `WeatherDtos`, `WeatherForecast` + `WeatherSyncStatus` entities and mappers.
Also edit: `InputService`, `ApiController` (reading GET), `application.yml` (pool 8, `bumi.weather.*`), test `application.properties` (weather off).

DTOs:

- `WeatherForecastResponseDto { farmId, hasCoordinates, provider, fetchedAt, lastStatus, lastError, days }`
- `WeatherForecastDayDto { date, rainMm, rainProbPct, tempMaxC, tempMinC, rhMeanPct, windMaxKmh, et0FaoMm, weatherCode }`
- `CurrentReadingDto` (shape of `ReadingRequest`); 204 when none.

Web: `types/api.ts`, `api/client.ts`, new `WeatherForecastCard` (+ test), `lib/weather.ts` (WMO code to icon, 48h sum), `Dashboard`, `ZoneWorkspace`, `DailyInputForm`, `en.ts`, `id.ts`. `EmptyState` link goes to the Setup view, location action.

Mobile: `local_database.dart` (schema 2 to 3, `cached_weather_forecasts`), `api_client.dart`, `api_models.dart`, `farm_context_provider.dart` (pull, failure ignored), new weather strip widget, `home_screen.dart`, both ARB files, tests.

`about_project.md`: feature explained, todo items (weather forecast, daily auto-import, mobile weather strip) removed.

## Approaches

One sensible way: the brief fixes provider, tables, endpoints and screens. The only real choice is problem 1:
(a) server keeps imported values — recommended, covers offline mobile;
(b) web prefill only — smaller, but mobile still wipes values.

## Test plan

- `WeatherReadingMergerTest`: empty row, manual rain kept, IoT measured kept, null stays missing, no-op, changed API value.
- `OpenMeteoParserTest`: normal, missing fields, malformed, HTTP error, timeout.
- `WeatherApiTest`: RLS read-only, farm isolation, skipped_no_coords, manager+ sync, late_data job, manual save after import keeps API values, reading GET.
- `ContractTest` extended for the new DTOs.
- Run: `scripts/scratch-db.sh`, backend tests, `npm test`, `tsc -b && vite build`, `flutter analyze`, `flutter test`. Report exact counts.
