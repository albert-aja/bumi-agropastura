# IoT simulator, part 3: moving things

## Intent

There is no real IoT hardware. The simulator must act like real animal collars and tractor GPS trackers, so the app
can be built, tested and shown without them: positions go in over HTTP like from a device, the backend keeps them,
the web and phone maps show them, and the farm is warned when an animal leaves its paddock.

Builds on part 1 (`2026-12-24-iot-simulator-part1-design.md`) and part 2 (`...-part2-screens-design.md`).

## Goals

- Simulated cow collars and one tractor tracker that move believably and behave like devices (own key, send
  interval, battery, lost connection with later resend, faults).
- A position ingest endpoint and a positions table.
- Web and phone maps: where each animal and tractor is now, and today's trail.
- Paddock alarm for animals, shown in the existing alert lists.
- English and Indonesian text in the localization files.

## Non-goals

- No MQTT or LoRaWAN. HTTP only. No commands to devices.
- No drawing of new fences: the paddock is the block the herd is grazing.
- No alarm for tractors. No push notification, SMS or e-mail.
- No screen to assign a tracker (the existing device attach API does it).
- No distance, engine-hour or grazing-time analytics. No clean-up of old positions.

## Anti-goals

- Existing sensor screens, aggregation, irrigation numbers and the existing scenarios must not change.
- No false alarms from ordinary GPS wobble.
- The simulator must not need the database or Spring.

## Approaches

| Way | Trade-off |
|---|---|
| **A. Separate position endpoint and table** | Matches real trackers (one fix = time, lat, lon, accuracy); map and alarm queries are simple; more new code |
| B. `lat` and `lon` as two readings on the existing ingest | Little new code; pairs must be glued back, half can be lost, hourly averages of coordinates mean nothing |

**Picked by the user: A.** The user also picked "dot, trail and paddock alarm" over a dot only, or dot and trail.

## Design

Choices below are the writer's unless said otherwise.

### 1. Database (migration `030_iot_positions.sql`)

Numbers up to `040` are taken on other branches. Check all branches again before adding the file.

- `device_positions(farm_id, device_id, ts, received_at, lat, lon, accuracy_m, source)`, unique `(device_id, ts)`,
  lat in -90..90, lon in -180..180, append-only, row level security like the other farm tables.
- `device_attachments.target_type` gains `animal` (`lvs_animals`) and `equipment` (`equipment`).
- Device types `ANIMAL_COLLAR` (fix every 60 s) and `TRACTOR_TRACKER` (every 30 s). Their only reading channel is
  `battery_v` (hourly), sent through the existing ingest.

### 2. Backend

**Ingest:** `POST /api/v1/ingest/positions`, body
`{"positions":[{"deviceSerial","ts","lat","lon","accuracyM"}]}`.
Same device key check, body size cap and batch limit as `/api/v1/ingest` (the filter and interceptor are registered
for one path today, so the new path must be added to both, and to the open-route list in `SecurityConfig`). Same response shape. A repeated `(device, ts)` counts as
a duplicate. Rejected and not stored: other device's serial, missing time, missing or out-of-range lat/lon, time too
far in the future, a device type that is not a tracker.

**Attach:** `DeviceService.attach` accepts `animal` and `equipment` of the same farm, and only for tracker types.
Every place that lists or switches on `target_type` (health, sensor views, aggregation) must be checked so trackers
neither break it nor show up as a place sensor.

**Read** (same farm role as the other map reads):

- `GET /api/v1/farms/{farmId}/positions`: per attached tracker: kind (animal or tractor), id, label (ear tag or
  equipment name), latest fix, battery, stale flag (no fix for 15 minutes), outside-paddock flag.
- `GET /api/v1/farms/{farmId}/positions/{deviceId}/track`: today's fixes (farm time zone), oldest first.

A fix belongs to whatever the tracker was attached to at the fix time, so moving a collar to another cow does not
move its history.

### 3. Paddock alarm

- The paddock is the block of the animal's group's open `lvs_grazing` row, using that block's current map shape.
  No open row or no shape: no alarm.
- A fix is outside when it is farther from the shape than the larger of its accuracy and 5 m.
- An animal is **armed** once it has 3 inside fixes in a row, counted since the grazing row was recorded and since
  its last alert was resolved. So cows still walking to a new paddock raise nothing, and a person resolving an alert
  is not alerted again until the cow has been back. A cow that never arrives raises nothing.
- An armed animal's alert opens after 3 outside fixes in a row. It resolves after 3 inside fixes in a row.
- It also resolves when the herd leaves the paddock, the collar is detached, the animal is no longer active or
  changes group, or the paddock shape is gone. A scheduled sweep does this, so no fix is needed. A silent collar
  leaves the alert open.
- Checked when positions arrive. Only fixes newer than 15 minutes count, so a late upload of old data raises nothing.
- One live alert per animal: farm-level `anomaly_alerts` row (`zone_id` null), code `PADDOCK_EXIT`, severity
  `WARNING`, details with animal tag and paddock name. It uses the existing alert lifecycle (acknowledge, resolve,
  history).
- Title and message are shown in the user's language on web and phone, built from the code and details.
- Shown where farm-level alerts already show (web action queue, phone alert list). No new alert history screen on
  web, whose alert panel lists zone alerts only.

### 4. Simulator

- A scenario device of a tracker type carries its area in `params` (corner coordinates); the simulator knows nothing
  from the database, like a real tracker.
- Collars: graze with short walks and rests, stay close to the herd, lie still more at night. Tractor: parked at the
  shed, on work hours drives back and forth over a field in rows, then returns. Small GPS noise and a reported
  accuracy. Movement depends only on seed and time, so a restart continues the same path.
- Device behaviour is the existing one: battery drain, buffering and late resend, silence.
- Escape: a cow walks out of the paddock and back. By scenario event, by rare random chance in live mode (fault rate
  0 turns it off), or on demand with `--escape=<serial>` for demos.
- `full_farm.yaml` gains 5 collars and 1 tractor tracker. Live and backfill modes send their positions.

### 5. Maps

Web `FarmMapView` and phone farm map screen:

- A cow marker per collar and a tractor marker per tracker, on top of the farm shapes. Grey when stale, warning
  colour when outside its paddock.
- Tapping one shows label, last seen, battery, and draws today's trail. One trail at a time, so the map stays
  readable.
- A toggle hides the markers.
- Refreshes every 15 seconds while the map is visible.
- Phone: online only. Offline shows no markers and says so.

### 6. Dev seed (never for production)

A pasture block with a map shape on farm `ALPHA`, 5 cows of group `DAIRY-A` grazing it, and the simulated trackers
with public dev keys (tractor tracker on `TR-01`).

### 7. Tests

- Position ingest: stored once, duplicates, each rejection, wrong key, oversize body.
- Attach: other farm refused, wrong device type refused. Read endpoints: farm isolation.
- Alarm: wobble raises nothing, 3 outside opens one alert, more outside adds none, back inside resolves, old data and
  no paddock raise nothing.
- Simulator: stays inside its area unless escaping, same seed and time give the same path, restart adds no
  duplicates, existing scenario output unchanged.
- Web and phone: markers, trail, stale and outside states.
- `about_project.md` updated.

## Left to the builder

Class layout, movement model details, marker artwork, exact paddock coordinates, and how the alert lists get the
localized message.
