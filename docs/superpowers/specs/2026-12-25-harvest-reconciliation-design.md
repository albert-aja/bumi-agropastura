# Harvest reconciliation: design

Date: 2026-12-25. Status: **approved 2026-12-25**; items marked *(plan)* were corrected while
planning, after approval. No product code changed.
Items marked *(my call)* were not discussed with the product owner.

## Intent

Compare three counts of the same fruit (field count, truck load, mill weighbridge ticket) so a supervisor can see
where fruit goes missing through loss or theft. Oil palm fresh fruit bunches first.

## Goals

- Record truck loads and mill tickets from the field, offline.
- Show, per block, fruit harvested but not yet loaded.
- Show, per trip, the difference between expected and weighed kilograms.
- Raise alerts for gaps, with every calculation stored and explainable.

## Non-goals and anti-goals

- No price, pay, mill grading analysis, GPS route check, live scale link or own weighbridge.
- The app never says "theft" or names a suspect. It reports a gap; a person decides the reason.
- The average bunch weight is never learned from tickets: steady theft would become the new normal.
- A missing number is never treated as zero.

## Approaches

| Approach | For | Against |
|---|---|---|
| A. Records, compare when a ticket is saved | Small | Little audit detail |
| **B. Calculation engine (chosen by the product owner)** | Stored runs with working shown, reruns on late data | More work |
| C. Lot tracing with `trace_lots` | Ticket traceable to blocks | Harvest makes no lot today; edges cannot be edited; allocation guesswork |

A was recommended. B was chosen for the audit trail. C can be added later from the same records.

## Current state

- `harvest_reports` (019): `zone_id`, `quantity`, `uom` (`kg|t|bunch|crate|piece`), `observed_at`, `recorded_by`.
  Append-only through `POST /harvest-reports`; no way to correct a wrong entry. No web screen.
- No truck load, mill, ticket or bunch weight anywhere.
- Engine: `ModuleRunner` + `ModuleRunRecorder` run one subject for one farm-local day, store `calculation_runs` and
  `calculation_results` (trace v2), and apply alerts. `calc_jobs` + `JobWorker` execute them.
- Alerts may be farm-level (`zone_id` null) and already support acknowledge and resolve with a reason.
- `attachments.subject_type` allows `work_order` and `field_report` only.

## Data (migration `052_harvest_reconciliation.sql`)

039 to 041 are used by unmerged branches. All new tables: client-made UUID where the phone creates the row,
`farm_id`, `recorded_by`, `created_at`, append-only (`forbid_mutation`), RLS as set out under "Who sees gaps".

| Table | Columns |
|---|---|
| `mills` | `name`; unique `(farm_id, lower(name))` *(my call: a list, so typos cannot dodge the duplicate check)* |
| `truck_loads` | `plate`, `driver_name`, `loaded_at`, `corrects_id`, `voided` |
| `truck_load_lines` | `load_id`, `zone_id`, `bunches int > 0`; one line per zone per load |
| `mill_tickets` | `load_id`, `mill_id`, `ticket_no`, `gross_kg`, `tare_kg`, `net_kg = gross - tare > 0`, `deduction_kg` null, `weighed_at`, `corrects_id`, `voided` |
| `bunch_weights` | `zone_id`, `avg_kg > 0`, `sample_bunches > 0`, `effective_from` |
| `harvest_write_offs` | `zone_id`, `bunches > 0`, `reason`, `note`; bunches that will never be loaded (supervisor+) |
| `harvest_settings` | `start_date`; the newest row applies; records before the start date are ignored |

- `harvest_reports` gains `corrects_id` and `voided`.
- **Corrections:** a new row points at the one it replaces (`corrects_id`, unique, same farm). The current record is
  the one nothing points at. `voided = true` cancels it. Nothing is updated or deleted.
- A current load has at most one current ticket, and `(mill_id, ticket_no)` appears once among current tickets
  (`409`). A trip split over two tickets is out of scope *(my call)*. Correcting a load moves its ticket with it:
  the ticket follows the correction chain.
- `effective_from` of a bunch weight may not be in the past, except for a zone's first one, so old results do not
  change when a new sample is entered.
- Add `truck_load` to the three `subject_type` constraints; add `mill_ticket` to `attachments.subject_type`.

## Calculations

Thresholds live in `calc_config_versions` (placeholders, need field review).

### `harvest.trip@1`, subject `truck_load`, date = farm-local load date

- `expected_kg = Σ bunches × avg_kg`, using each zone's weight in force on the load date.
- `gap_pct = (net_kg - expected_kg) / expected_kg × 100`. Net is before the mill deduction, so poor fruit does not
  look like lost fruit.
- *(plan)* A zone without a bunch weight, or a load without a ticket, is stored as `no_bunch_weight` or `no_ticket`
  with no number. The run itself counts as accepted, because the engine never closes alerts from an incomplete run.

| Code | When | Severity |
|---|---|---|
| `HARVEST_WEIGHT_GAP` | `abs(gap_pct) > gap_pct_limit` (3) | WARNING; CRITICAL above `critical_pct` (10) *(my call)* |
| `HARVEST_TICKET_MISSING` | no ticket `ticket_hours` (24) after loading | WARNING |
| `HARVEST_NOT_INDEPENDENT` | the load's recorder also recorded a harvest report for one of its zones in the `independence_days` (2) before loading | INFO |

A positive gap (mill heavier than expected) also alerts: it points to a miscount or a stale bunch weight.

### `harvest.block@1`, subject `zone`, date = today

- Loaded bunches consume the oldest harvest reports first. Only `uom = 'bunch'` counts. Other units are listed as
  "not compared".
- `waiting = harvested - loaded - written off` since the start date. *(my call)* Closing a not-collected alert writes
  off its overdue bunches with the reason, so they leave the waiting list and are not raised again.
- *(my call)* Surplus loaded bunches are not carried forward against later harvests, so they cannot hide later
  uncollected fruit. They stay on the day's result.
- *(my call)* Harvest in other units is shown as "not compared". A zone with such a report on a day is not judged
  for overload that day.

| Code | When |
|---|---|
| `HARVEST_NOT_COLLECTED` | waiting bunches are older than `uncollected_days` (2) |
| `HARVEST_OVERLOADED` | more bunches loaded than harvested up to the end of yesterday *(my call: one day for late phone records)*; *(plan)* every surplus day counts until corrected or reviewed |

All codes use farm-level or zone alerts keyed `subject:code`, so loads and blocks never close each other's alerts.
Messages say "gap" or "not collected".

### When runs happen

- Saving or correcting a load, ticket, harvest report or bunch weight enqueues the affected trip and block jobs.
- The nightly scheduler enqueues every block with records since the start date, and loads without a ticket.
- A correction that voids a load resolves its alerts.

### Reviewed gaps

A supervisor resolves an alert with a reason: `miscount`, `spill`, `rotten`, `theft_suspected`, `other`, plus a
note. A later rerun must not raise the same alert again while its inputs (expected, net, or waiting bunches) are
unchanged. The resolve reason is stored on the alert transition; the module reads it before raising.
*(plan)* The phone's free-text reason is stored as `other: ...`.

## API (`/api/v1/farms/{farmId}`, module `crop_plantation`, scope `crop`)

| Endpoint | Role |
|---|---|
| `POST /truck-loads`, `POST /mill-tickets`, `POST /harvest-reports` (with `correctsId`, `voided`) | field_operator+ to create; supervisor+ to correct or void *(my call)* |
| `GET /truck-loads` (current loads; for field_operator only whether a ticket exists, never weights or gaps) | field_operator+ |
| `GET /harvest-reconciliation?from&to` (trips, gaps, block waiting, history) | supervisor+ |
| `POST /alerts/{id}/resolve` (existing) with a reason; on a not-collected alert it also writes off *(plan: no separate endpoint)* | supervisor+ |
| `GET|POST /mills`, `/bunch-weights`, `PUT /harvest-settings` (adds a row) | supervisor+ to write |

## Who sees gaps

Product owner's choice: field operators are blocked from harvest gaps at screen, server **and database** level.

- Server: every path that exposes alerts or results must leave out harvest rows for `field_operator`: the alert
  list, the alert transitions endpoint, acknowledge/resolve, map zone alert counts (`SpatialQueryDao`), counts and
  result reads in `QueryService`, and any other reader the plan finds.
- Database: field operators can currently read `anomaly_alerts`, `calculation_runs` and `calculation_results`
  directly. The migration tightens these policies, and those of their child tables (`alert_transitions`, run input
  refs), so harvest rows (`module` `harvest.%`, `code` `HARVEST_%`) need supervisor+. Other modules keep today's
  access.
- New tables `mill_tickets`, `bunch_weights`, `harvest_write_offs` and `harvest_settings` are readable by
  supervisor+ only in RLS.
- Field operators still type ticket weights in; without bunch weights they cannot see the expected figure.

## Screens

All text in EN and Bahasa Indonesia localization files.

**Mobile (offline queue):** "Truck load" (plate, driver, block and bunches, repeated) and "Weighbridge ticket"
(pick an open load, mill, ticket number, gross, tare, optional deduction, photo). Blank numbers stay blank.

**Web, "Harvest check" (supervisor+):**

Corrections and cancellations are made here only, online (product owner's choice). The phone has no edit screen;
the crew reports a mistake to a supervisor.

- Trips: date, truck, mill, bunches, expected kg, net kg, gap %, status. A row opens the working (trace), ticket
  photo, correction history and alert actions.
- Blocks: harvested, loaded, waiting, oldest waiting date.
- Field counts: list of harvest reports with correct and cancel.
- Correct and cancel on each load and ticket; close a not-collected block with a reason (writes off).
- Setup: mills, bunch weights, start date.

Photo viewing needs `GET /attachments/{id}/content` from `feat/unify-ops`, which must land first.

## Errors

- Duplicate ticket, second ticket for a load, or a correction of an already corrected row: `409`.
- Ticket for a load that has not synced yet: the queue sends the load first; a refused load holds its ticket.
- Unknown zone or load, or another farm's record: `403`.

## Tests

- Golden tests for both modules: exact gap, limit edges, missing weight, no ticket, FIFO, mixed units.
- Database tests: corrections and voids, duplicate ticket, late load or harvest reruns, reviewed gap not re-raised,
  alerts isolated between subjects, `field_operator` cannot read gaps through any API path or directly under RLS,
  and still reads other modules' alerts and results as before.
- Web and mobile form tests; EN/ID key parity.

## Known limits

- Thresholds are global: `ConfigResolver` ignores organization configs, so a farm cannot tune 3 % by itself.
- Average bunch weight varies with palm age and season; a stale sample causes false gaps.
- One person, or two working together, can still under-report both counts. The mill weight only tests what was
  counted on the truck against the scale.
- Fruit never counted in the field is invisible.

## Left to the builder

Class names, table layout details, page layout within the existing components, trace step wording.
