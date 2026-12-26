# Mobile Phase 4 (part 1): Equipment and Facilities

## Scope
In: equipment/facility lookup, engine hours, fuel, maintenance, breakdown and repair logs.
Deferred: stock lookup, consumption intents, material/transfer requests. They need the inventory
ledger (`012_inventory_ledger.sql`, in progress elsewhere).

## Data (`016_equipment_operations.sql`)
`equipment`, append-only `equipment_logs`. Hour meter and status are derived from the logs.

## API (`/api/v1/farms/{farmId}`, module `field_ops`, scope `equipment`)
`GET /equipment` (operator), `POST /equipment` (supervisor), `GET|POST /equipment/{id}/logs` (operator).

## Rules
- An hour reading must fit between the readings before and after it in time, else `409`.
- A breakdown marks the unit under repair until a repair says it is back in service.
- Facilities have no hour meter or fuel. Logs are idempotent on a client UUID.

## Mobile
Searchable equipment list; four actions on the shared Phase 3 form; all queued offline.
