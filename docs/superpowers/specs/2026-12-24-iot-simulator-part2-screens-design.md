# IoT, part 2: sensor screens

## Intent

Part 1 made 16 sensor types send data, but nobody can see the values: the Devices screen shows only last seen and
battery, and no backend call returns readings. Farm staff should see on one page what each place is doing now, notice
plain trouble (tank low, cold room warm, pen hot), and look back over time. Managers should be able to set up tanks and
cold rooms without touching the database.

## Goals

- One **Sensors** page on web: one card per place with its current values and a warning colour; click for charts.
- Add and edit tanks and cold rooms (managers).
- Attach sensors to every target type from the web Devices screen.
- A view-only Sensors screen on the phone.
- English and Bahasa Indonesia; no text written in component or Dart files.

## Non-goals

- No notifications, stored alerts or action-queue entries. Warning colours exist only on these screens.
- No editable warning limits yet.
- No deleting tanks or cold rooms (the database forbids it) and no archive.
- No map view, collar, GPS or camera (parts 3 and 4).
- No commands to devices.

## Current state

- `tanks(farm_id, code, name, contents water|fuel, capacity_l)` and `cold_rooms(farm_id, code, name)` exist
  (`023_iot_devices.sql`), select-only policies, no API.
- Pens (`GET/POST /farms/{farmId}/pens`) and warehouses (`.../inventory/warehouses`) have APIs.
- Raw readings: `telemetry_readings`. Summaries: `telemetry_features` per (target type, target id, channel, hour or
  day), with `quality = 'missing'` for gaps. A summary of a period appears after it closes.
- Web: `components/shell/AppShell.tsx` lists the views; `DeviceAdmin.tsx` attaches only to zones and irrigation lines;
  Recharts is available. Phone: sqflite for local data, `l10n/app_en.arb` / `app_id.arb`, no chart library.

## Approaches

| Where readings live | Trade-off |
|---|---|
| **One Sensors page** (picked) | One place to look, simplest |
| Inside existing pages | Near daily work, but tanks and cold rooms have no page and users hunt |
| Both | Most handy, most work |

| Source of numbers | Trade-off |
|---|---|
| **Newest raw reading on the card, summaries in the chart** (picked) | Fresh and fast; chart trails by up to an hour |
| Summaries only | Simplest; card can be over an hour old |
| Raw only | Always fresh; slow long charts, repeats aggregation |

## Design

### 1. Backend

All routes are farm scoped with the usual guard: reading needs `field_operator`, writing needs `manager`. A target of
another farm is refused the same way as an unknown one.

- `GET /farms/{farmId}/sensors`: one entry per place that has an active attached device, plus every tank and cold room
  (shown as "no sensor" when empty). Entry: target type, id, name, overall level, and per channel: value, unit, time of
  the reading, stale flag, level (`ok | warning | critical | none`). `battery_v` is left out (Devices screen has it).
- `GET /farms/{farmId}/sensors/{targetType}/{targetId}/history?channel=&range=24h|7d|30d`: hourly points for 24h and
  7d, daily for 30d, taken from `telemetry_features`. A missing period is returned as a gap, never as zero. Summed
  channels return the total per period. Others return what aggregation stored: mean, plus min and max where the
  channel has them (no band otherwise). Flags return the minutes open or running in the period.
- `GET/POST /farms/{farmId}/tanks`, `PATCH .../tanks/{id}` (name, capacity; `contents` is fixed after creation).
- `GET/POST /farms/{farmId}/cold-rooms`, `PATCH .../cold-rooms/{id}` (name).
- `GET /farms/{farmId}/pumps`: read-only list for the attach form. No pump create or control.
- A duplicate code answers 409.

**Card values.** Ordinary channels show the newest measured reading. Summed channels (`rain_mm`, `gauge_rain_mm`,
`volume_l`, `egg_count`) show **today's total** in the farm's time zone, because one 5-minute slice means nothing.
When several sensors on one place send the same channel, the card shows the fresh reading with the worst level
(newest when levels are equal), so a warm sensor is never hidden by another. Summed channels add up across sensors,
as the summaries already do. Flags (`running`, `door_open`) show on/off or open/closed. A reading older than its device type's `stale_after_min` is
stale: shown greyed with its age, with no level.

**Warning limits** are fixed in one backend class, so web and phone always agree:

| Channel (place) | Warning | Critical |
|---|---|---|
| `level_pct`, `fuel_level_pct` (tank) | below 30 | below 15 |
| `temp_c` (cold room) | above 6 | above 8 |
| `door_open` (cold room) | open | - |
| `temp_c` (pen) | above 30 | above 33 |
| `nh3_ppm` (pen) | above 20 | above 25 |
| `co2_ppm` (pen) | above 3000 | - |
| `temp_c` (warehouse) | above 35 | - |
| `rh_pct` (warehouse) | above 75 | - |
| `fill_pct` (warehouse) | below 15 | - |
| `vibration_mm_s` (pump) | above 4.5 | above 7 |
| `motor_temp_c` (pump) | above 75 | above 90 |

Everything else, including field and water-line readings, has no colour: the irrigation features already judge those.

### 2. Web

- New view **Sensors** in the side menu, following the farm filter like Devices (all farms or one).
- Cards grouped by place type; critical first. Card: name, level colour and label (never colour alone), main values.
  Refreshes every 60 s.
- Clicking a card opens a side drawer: a chart per channel with a 24h / 7d / 30d switch.
- "Add tank", "Add cold room" and "Edit" on those cards, for managers only.
- Devices screen: the attach form offers tank, cold room, pen, warehouse and pump besides zone and irrigation line.
- Built with the shared components in `components/ui` and the existing colour tokens.

### 3. Phone

- A **Sensors** tile on Home opens the same list of cards; a card opens its charts. View only.
- The last loaded list is saved locally and shown offline with its load time. Charts need a connection.
- Charts use `fl_chart` (new dependency).

### 4. Errors and empty states

Loading, failed load with retry, no places yet, place without a sensor, and a chart range with no data each say so in
words.

### 5. Tests

- Backend: access rules per role and farm, stale and summed-channel values, each warning limit on both sides, gaps in
  history, duplicate codes.
- Web and phone: card states (ok, warning, critical, stale, no sensor), manager-only buttons, both languages complete,
  offline list on phone.

## Left to the builder

Class and component layout, payload field names, chart styling, which channels a card shows first.
