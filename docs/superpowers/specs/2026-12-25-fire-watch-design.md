# Fire watch: design

Date: 2026-12-25. Status: waiting for approval.
Branch `feat/fire-watch` (worktree `bumi-fire`), based on `feat/weather-bundle`, which is not yet in `main`.
Build order: merge `feat/unify-ops` into this branch before the build starts (my call). Merge to `main`: weather, unify ops, then this.

## Intent

Catch dry-season fire risk early. A farm sees nearby satellite hot spots, knows how long it has been without rain,
and has crews record patrol rounds with proof (checklist, photo, GPS).

## Goals

- Hot spot feed per farm from NASA FIRMS, with distance and direction, and an alert for new nearby ones.
- Dry-day counter per farm with a risk level.
- Own patrol screens: a patrol is a round made of stops; each stop has a checklist, GPS and photos.
- Web and phone, English and Bahasa Indonesia (localization files only). The phone patrol works offline.

## Not in this round

Push/WhatsApp notifications, a fire-danger index (FWI), peat water table, patrol route planning or
live tracking, ISPO/RSPO export, per-organization threshold settings.

Never: present a satellite hot spot as a confirmed fire. Never count missing rain data as dry.

## Approaches

| | What | Trade-off |
|---|---|---|
| A | Patrol is a work order with a fire checklist | Least code; photo and GPS belong to the whole order, not to each stop |
| **B (picked)** | Own patrol tables and screens with photo and GPS per stop | Better proof of the round; much more code |
| C | Link out to the FIRMS website | Almost free; no alerts, no history. Rejected |

The user picked B on 2026-12-25.

## How it behaves

### Hot spots
- Server job every 3 hours, per farm with coordinates. Sources: VIIRS S-NPP, NOAA-20, NOAA-21 near-real-time.
  Area CSV API, bounding box around the farm point, day range 2, then filtered to a 10 km radius (`bumi.fire.radius-km`).
- API: `/api/area/csv/{key}/{source}/{west,south,east,north}/{days}`; max 5 days; 5000 transactions per 10 minutes.
  CSV columns are not on the API page: check the VIIRS attribute table before writing the parser.
- Key `bumi.fire.firms.map-key` (free, by email). The key never appears in logs, errors or responses.
  Without a key or coordinates the screen says which is missing; the rest of fire watch still works.
- Duplicates are ignored (farm, source, time, position). Screens show the last 7 days and the time of the last good fetch.
- Alert: a new hot spot inside the radius, confidence not "low", raises one farm-level alert per farm per day.

### Dry days
- Server job stores daily rain per farm from Open-Meteo (first run backfills 60 days).
- A measured field reading of 1 mm or more in any zone that day makes the day wet, whatever Open-Meteo says.
- A dry day has less than 1 mm. A measured reading counts as data, so a measured value under 1 mm makes a day
  dry even without Open-Meteo, and farms without coordinates still get a count from readings. The count runs back from yesterday (farm time zone).
  A day with no data stops the count and the screen says "at least N days".
- Level: normal below 7, watch from 7, high from 14. These are our defaults, not an official standard,
  and the screen says so. Reaching "high" raises one alert per dry spell.

### Patrols
- A field operator or higher starts a patrol on the phone. There is no setup of patrol points:
  the crew adds a stop wherever they are.
- Each stop: GPS (with accuracy) and time captured automatically, yes/no answers, a note, up to 3 photos.
  Questions: smoke or fire seen; dry fuel piled up; fire break clear; water source usable; people burning nearby.
- "Smoke or fire seen" = yes requires a photo or a note, and raises a critical alert once synced.
- If GPS is unavailable the stop can still be saved and is marked "no location".
- Finishing a patrol locks it. Offline: patrols, stops and photos queue on the phone with client-made ids;
  resending never creates duplicates.

### Screens
- Web, new "Fire watch" menu: dry-day tile with level, hot spot map and list (distance, direction, time,
  confidence), patrol list by date, patrol detail with stops on the map, answers and photos.
- Phone: Home card (dry days, level, hot spot count, last fetch), and a Fire watch screen with cached
  hot spots, "Start patrol", add stop, finish.
- The web does not create patrols.

## Constraints and what exists

- Migration `043` or higher (`042` is used on two branches); re-check before merging. RLS as in `036`: users read, only the backend writes.
- Photos reuse the resumable upload (`AttachmentService`); add subject `fire_stop`.
  `feat/unify-ops` already has the download endpoint (`GET /farms/{farmId}/attachments/{id}/content`) and
  local/S3 storage; reuse both and only add the `fire_stop` subject and its access check.
- Offline reuses the phone's existing sync queue and attachment queue.
- Alerts reuse farm-level `anomaly_alerts` (`031`).
- Open-Meteo's free tier is for non-commercial use; the existing `bumi.weather.open-meteo.api-key` covers paid use.
- Tests never call NASA or Open-Meteo.

## Left to the builder

Table and class names, the sync payload shape, card layout within the existing web and phone design systems.
