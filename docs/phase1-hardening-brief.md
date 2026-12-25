# Bumi Agropastura: Phase 1 hardening

Java 21 + Spring Boot + MyBatis-Plus modular monolith, PostgreSQL/Supabase with RLS, React + TypeScript web, Flutter mobile.

This is **three separate runs**. Give one agent one run. Do them in order (1, 2, 3), each merged before the next starts, and finish all three before new feature work such as the Weather Bundle.

## Rules for every run

**Where to work**
- Own git worktree and branch from the latest local `main`. Never edit `C:\D\Project\bumi-agropastura` directly.
- Commit on your branch. Do not push, and do not merge into `main` without the owner's approval.
- If the work needs a change outside this brief, write it down and report it; don't make it.

**Do not start until** the salinity/hydraulics fixes from branch `feat/f2-water-balance-v2` are on `main`. Those 9 findings and the "full line flow" change are **not part of this brief**. If they are not on `main`, stop and say so.

**Guardrails**
- Advisory only: no pump, valve or actuator control endpoints.
- Append-only history: never delete or change in place `calculation_runs`, `water_balance_snapshots`, `calculation_results`, `inv_ledger`, `telemetry_readings` or `*_profile_versions` rows.
- Missing stays `NULL` with `quality = 'missing'`; never `0`, `NaN` or `Infinity`.
- Farm endpoints live under `/api/v1/farms/{farmId}/...`, enforce `FarmAccessGuard` and role checks in Java (the backend database role bypasses RLS), and keep read-only RLS policies on backend-owned tables.
- `ContractTest` stays green; mirror new endpoints and DTOs in `frontend/src/types/api.ts` and `frontend/src/api/client.ts`. The web app was recently redesigned, so read the current files first.
- `about_project.md`: merge latest `main` first, add one section with the next free number, and remove only your own todo items.

**Before editing:** read the live schema in `supabase/migrations/` and the code named in your run, then list the files you plan to change. Migration numbers: take the next free one after the highest on `main` (`036` when this was written).

**Tests:** write the failing test first. Tests need a scratch database (`scripts/scratch-db.sh`); use your own container name and port so parallel runs don't collide.

---

## Run 1: inventory idempotency and reference checks

Do this first. The mobile app already queues `/inventory/issues` and sends an `Idempotency-Key`, which the inventory endpoints ignore, so a network retry can deduct stock twice.

No migration expected: **reuse** the `api_idempotency_keys` table (`009`) and `IdempotencyService`. Do not create another table.

1. Accept an optional `Idempotency-Key` header (1 to 128 characters) on `POST .../inventory/issues`, `receipts`, `transfers`, `adjustments` and `reservations`.
2. Make the key and the ledger write **one transaction**. Today `IdempotencyService.execute` runs the action and saves the key afterwards, without a transaction of its own. Claim the key first (insert before the action), so two concurrent retries cannot both post. In Postgres a unique violation aborts the transaction, so catching `DuplicateKeyException` and reading again in the same transaction does not work.
3. The same key with the same payload replays the original response. With a different payload it returns `409`. A failed action must not leave the key used up.
4. The service is shared with readings, irrigation events, plans and storage baselines. Keep their behaviour; if you change the shared code, test them too.
5. When `reference_type` is `work_order`, `zone` or `herd` on an issue or reservation, `reference_id` must exist and belong to `{farmId}`; otherwise `400` or `404`. The ledger types `reservation` and `manual` keep their current behaviour.
6. Tests in `InventoryApiTest`: replay gives exactly one ledger deduction, concurrent same-key requests give one, payload mismatch gives `409`, a failed request can be retried, and cross-farm and missing references are rejected.
7. Check that the web and mobile callers send a key that stays the same across retries. Report gaps; change client code only if it is small.

---

## Run 2: database hardening, batch ingest, test isolation

**One hardening migration.** Before adding each constraint, query the dev seeds and a migrated database for rows that would violate it, and report the result. Do not rewrite history to make a constraint fit; if old rows violate it, use `NOT VALID` and tell the owner.

- `calc_config_versions`: unique index on `(module, coalesce(organization_id, '00000000-0000-0000-0000-000000000000'::uuid), effective_from)`. The column is `module`, not `module_key`. Tests insert config rows here (for example `AggregationTest`, `ApiFlowTest`), so check them for collisions.
- `calc_jobs.run_id`: foreign key to `calculation_runs(id)`.
- `calculation_results.subject_type` and `calc_jobs.subject_type`: `CHECK` with the same list `calculation_runs` already uses in `002`: `zone, batch, herd, lot, cold_room, device, irrigation_line, pump, farm`. Confirm no module writes any other value.
- `telemetry_features`: `CHECK` that `quality = 'missing'` implies `min_value`, `max_value`, `mean_value`, `sum_value` and `time_above_min` are all null. Check what `AggregationService` writes first.
- `telemetry_readings`: index on `(received_at, id)` for the late-data slice walk. There is already an index on `(received_at)` alone; say whether it is still needed.

**Batch ingest** (`iot/ingest/IngestService`): replace one insert per reading with multi-row inserts, inside the existing `@Transactional(timeout = 30)`. Keep: duplicate handling on `(device_id, channel, ts, seq)` including duplicates within one batch, NFC unit normalization, stored-missing rows for rejected values, and the exact `accepted` / `duplicates` / `rejected` counts. Test those counts on a mixed batch.

**Test isolation:** `AggregationTest` commits `telemetry_features` and `aggregation_state` rows. Clean them up or give the test its own subjects and time range, so a full `mvn test` cannot collide with `IotSchemaTest` or `SimulatorE2ETest`.

---

## Run 3: cancel an irrigation plan

`irrigation_plans.status` already allows `planned`, `cancelled` and `superseded`. There is no cancel endpoint and nowhere to record who cancelled, when or why.

1. Migration: add `cancelled_by`, `cancelled_at` and `cancel_reason` (all nullable).
2. `POST /api/v1/farms/{farmId}/irrigation-plans/{planId}/cancel`, supervisor or higher, optional `reason`. Only `planned -> cancelled`. An already cancelled or superseded plan returns `409`; a plan from another farm returns `404`.
3. No supersede endpoint in this run. To replace a plan, cancel it and create a new one.
4. Queue a `hydraulics.capacity@1` recalculation for the plan's date, so stale `PUMP_CAPACITY_EXCEEDED`, `POWER_CAP_EXCEEDED` and `CAPACITY_UNCHECKED` alerts clear. Check how the module treats past dates: it currently skips them.
5. If a `water_balance` run already exists for that zone and date, queue it again too.
6. Every reader of plans must ignore cancelled ones; check each query.
7. Tests (unit and database API): cancelling clears the capacity alert, the plan row stays, roles and cross-farm access are enforced, a second cancel is rejected.
8. Web: add the client call and types. A cancel button is optional; say if you skip it.

---

## Exit criteria and report

Report exact pass and fail counts for:
1. A fresh scratch database build (`scripts/scratch-db.sh`) with all migrations and dev seeds, no errors.
2. The full backend suite (`mvn test`, including the simulator tests).
3. If web files changed: `npm test` and `npm run build`.

Then summarize what changed, any new constraints or indexes, what existing data would violate them, and anything left undone.
