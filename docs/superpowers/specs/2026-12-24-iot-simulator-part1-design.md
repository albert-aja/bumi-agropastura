# IoT simulator, part 1: the base

## Intent

The farm system will be connected to IoT hardware that is not available yet. The simulator must stand in for it
and **act like real devices**, with as many kinds of device as practical, so the whole app can be built, tested and
demonstrated without hardware.

The full work is split into four parts, each with its own design and plan:

1. **Base (this document):** new device types, tank and cold room records, device behaviour, shared farm world, live mode.
2. Screens: manage tanks and cold rooms, show readings on web and mobile.
3. Moving things: animal collar, tractor GPS.
4. Computer vision, with **fake detection results** (a real model may replace them later).

## Goals

- 13 new device types next to the 3 existing ones.
- Each simulated device behaves like hardware: own serial and key, own send interval, battery that drains and dies,
  lost connection with later resend, faults.
- Readings of different devices agree with each other (rain, pump, tank).
- A live mode that sends data dated "now" and keeps running.
- Adding a simple new sensor needs a database row and a recipe, not new Java code.

## Non-goals

- No new screens, and no tank or cold room API (part 2).
- No new alerts or calculations on the new channels.
- No MQTT or LoRaWAN. HTTP `POST /api/v1/ingest` only.
- No commands to devices. The system only reads sensors.
- No collar, GPS or camera (parts 3 and 4).

## Anti-goals

- The new sensors must not change irrigation results or existing numbers by accident.
- The simulator must not need the database or Spring. It talks to the backend only over HTTP, like a device.

## Current state

- Simulator: `backend/src/main/java/com/bumi/agropastura/simulator/`, with generators for `WEATHER_STATION`,
  `SOIL_PROBE`, `FLOW_METER`, 8 YAML scenarios, CSV replay, fast and realtime modes. Timestamps start at the
  scenario's fixed date, so "realtime" is not "now".
- Device types are data (`device_type_versions.channels`, seeded in `003_iot.sql`). Ingest, aggregation and device
  health read them generically.
- `device_attachments.target_type` allows `zone`, `irrigation_line`, `pump`, `cold_room`, `tank`, `herd_pen`, but
  `DeviceService.attach` rejects the last three.
- `livestock_pens` and `inv_warehouses` exist. There is no table for tanks or cold rooms.
- Aggregation merges all devices attached to one target **by channel name**: two rain sources on one zone would be
  summed twice.

## Approaches

| Way | Trade-off |
|---|---|
| Recipes: one engine, sensors described in config | Cheap new sensors, less lifelike, linked behaviour is hard |
| Code per sensor | Most lifelike, much code per sensor |
| CSV replay | No new engine, data written by hand |

**Picked: a mix.** Shared device behaviour and a shared farm world, recipes for simple sensors, own code for linked
ones. It gives realism where devices depend on each other and keeps the other sensors cheap.

## Design

### 1. Database (new migration `023_iot_devices.sql`)

- `tanks(id, farm_id, code, name, contents, capacity_l)` with `contents` `water` or `fuel`, and `cold_rooms(id, farm_id, code, name)`, unique `(farm_id, code)`,
  row level security and no-delete rules like the other farm tables.
- `device_attachments.target_type` gains `warehouse`.
- New `device_types` and version 1 rows:

| Type | Attaches to | Channels (unit) | Interval | Built as |
|---|---|---|---|---|
| `RAIN_GAUGE` | zone | `gauge_rain_mm` (mm) | 5 min | code (world rain) |
| `WATER_QUALITY` | irrigation_line, tank | `water_ph` (pH), `water_ec_ds_m` (dS/m), `water_temp_c` (°C) | 15 min | recipe |
| `PUMP_MONITOR` | pump | `power_kw` (kW), `vibration_mm_s` (mm/s), `motor_temp_c` (°C), `running` (0/1) | 1 min | code |
| `TANK_LEVEL` | tank | `level_pct` (%) | 5 min | code |
| `WATER_METER` | herd_pen | `flow_l_min` (L/min), `volume_l` (L) | 5 min | recipe |
| `COLD_ROOM_SENSOR` | cold_room | `temp_c` (°C), `rh_pct` (%), `door_open` (0/1) | 5 min | code |
| `SILO_SENSOR` | warehouse | `temp_c` (°C), `rh_pct` (%), `fill_pct` (%) | 15 min | recipe |
| `PEN_CLIMATE` | herd_pen | `temp_c` (°C), `rh_pct` (%), `nh3_ppm` (ppm), `co2_ppm` (ppm) | 5 min | recipe |
| `ANIMAL_SCALE` | herd_pen | `last_weight_kg` (kg) | 15 min | recipe |
| `WIND_SENSOR` | zone | `wind_speed_m_s` (m/s), `wind_dir_deg` (deg) | 5 min | code (world weather) |
| `SUNLIGHT_SENSOR` | zone | `solar_w_m2` (W/m2) | 5 min | code (world weather) |
| `FUEL_TANK` | tank (fuel) | `fuel_level_pct` (%) | 15 min | recipe (drains, refills) |
| `EGG_COUNTER` | herd_pen | `egg_count` (eggs, summed) | 15 min | recipe (mostly mornings) |

Every type also has `battery_v` hourly.

`gauge_rain_mm` is separate from the weather station's `rain_mm` so a zone with both is not counted twice. Any future
type follows the same rule: a channel name is shared only when two devices on one target may safely be merged.

### 2. Backend

`DeviceService.attach` accepts `tank`, `cold_room`, `herd_pen` (checked against `livestock_pens`) and `warehouse`
(checked against `inv_warehouses`), with the same farm ownership check as today. `meterRole` stays limited to zones
and irrigation lines. The request validation pattern gains `warehouse`.

### 3. Simulator

Three layers:

- **World:** weather (sun, wind, temperature, humidity, rain) and farm activity (pump schedules). Deterministic from seed
  and time.
- **Sensor:** turns the world into channel values. Code for linked sensors; recipe for simple ones.
- **Device:** battery, send interval, buffering, faults, key. Written once for all sensors.

Links: rain raises soil moisture and tank level; a running pump raises line flow and pump power and lowers tank level;
outside temperature affects pen, silo and cold room; an open cold room door raises its temperature.

A recipe is a YAML file per type: for each channel a base value, daily swing, noise, limits, and optionally a drift
per hour with a reset point, or an on/off schedule.

Device behaviour:

- Battery drains over time; at empty the device stops sending.
- Connection loss: readings are kept and sent later with their original timestamps.
- Faults, set per device as scenario events: stuck value, spike, drift, silence, battery drain.

### 4. Live mode

- `--mode=live`: timestamps are the current time, aligned to each device's interval so a restart does not store the
  same moment twice. Runs until stopped. A backend that is down counts as connection loss.
- `--backfill-days=N` (default 0): sends the past N days first, then continues live.
- A new scenario `full_farm.yaml` lists a device for every suitable target of the dev farm.
- Faults in live mode happen at random with low probability; a fault rate of 0 turns them off.

The 8 existing scenarios and the `fast` and `realtime` modes keep producing the same output as today.

### 5. Dev seed (never for production)

Tanks, cold rooms, pens, a warehouse (where missing) and simulated devices with public dev keys for farm `ALPHA`.
New devices are attached from 2026-03-01, the same date as the 3 existing ones, so any backfill inside that range
reaches the aggregated features (builder's call). Existing tests must still pass; if the extra devices slow or break
them, the new seed is kept out of the test database.

### 6. Tests

- Migration and attach tests for each new target type, including another farm's target being refused.
- Each sensor stays inside its channel limits and units.
- World links: rain raises tank level, pump on lowers it.
- Device behaviour: buffered readings arrive once, empty battery stops sending, live restart adds no duplicates.
- Existing simulator tests pass unchanged.

## Left to the builder

Class layout, recipe field names, exact value ranges and drain rates, and whether the 3 existing generators are
reused in live mode or wrapped. Constraint: existing scenario output does not change.
