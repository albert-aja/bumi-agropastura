# Mobile Phase 3: Core Agricultural Operations

## Data (`012_core_operations.sql`; 011 is taken by fertilizer work)
- `crop_observations` (scouting, EC/pH/DO/water temperature) and `harvest_reports`: append-only.
- `livestock_pens`, `animal_groups`, `livestock_events` (append-only; head count is derived), `quarantine_holds`.

## API (`/api/v1/farms/{farmId}`)
- Crop: `POST /crop-observations`, `/harvest-reports`; `GET /irrigation-lines`.
- Livestock: `GET|POST /pens`, `/animal-groups`; `POST /animal-groups/{id}/events`,
  `/quarantine`, `/quarantine/release`.
- Daily readings, irrigation events and plans reuse the existing endpoints (plans stay supervisor+).

## Rules
- Output (milk, egg, live animal) during withdrawal or quarantine: `409` with the reason.
- Quarantined group may only move to a quarantine pen: `409`.
- Head count may not go below zero: `409`.
- Device timestamps decide whether a hold applied. Events are idempotent on a client UUID.

## Mobile
One form screen driven by a field list per action. Actions queue offline, ordered per group or zone.
Held groups show a warning; the server's refusal appears in the sync list with its reason.

## Not in this phase
Individual animal registry, crop pre-harvest interval locks, mobile quarantine management, web UI.
