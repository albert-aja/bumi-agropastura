# Bumi Agropastura

> **Snapshot:** `main` at commit `46528e2` (25 December 2026). Written from a read of the code on that commit; tests were not run for this review. Work on unmerged branches is listed in §3.4 and is **not** counted as implemented.
>
> **Important date:** `water_balance@2` (§2.40) takes over on **1 January 2027**, and every agronomic number it uses is still a placeholder (§3.3).
>
> **How this file is laid out:** §1 what the product is, §2 what is built (detailed), §3 what is half-built or broken, §4 what to do next.

## 1. Project Overview & Core Principles

**Bumi Agropastura** is an advisory-only farm operations platform for plantation and livestock companies in Indonesia. It collects what happens in the field (by hand, from a phone without signal, or from IoT sensors), runs versioned scientific calculations on it, and tells people what needs attention. It never controls equipment and it is not an accounting system.

### Who uses it
| Role | Typical person | Main place | What they do |
|---|---|---|---|
| `field_operator` | field or pen crew | phone app | record readings, irrigation, animal and crop events, photos, stock usage; do work orders |
| `supervisor` | block or section head | phone and web | the above, plus run calculations, acknowledge and resolve alerts, hold stock, plan irrigation |
| `manager` | estate manager | web | the above, plus devices, setup values, inventory items, fertilizer, map editing |
| `owner` | company owner | web | everything in every farm of the organization |

### What the platform covers today
| Area | What is there | Where |
|---|---|---|
| Water and irrigation | daily water balance, stress and drainage alerts, irrigation advice, salinity, line and pump capacity checks | §2.4, §2.40, §2.41 |
| IoT | device registry, ingestion, hourly and daily summaries, health, dew point, sensor bias, simulator, sensor charts | §2.7, §2.8, §2.25, §2.31, §2.45, §2.50 |
| Map and geospatial | zones and assets on a map, import and export, irrigation network, terrain, satellite indices, digital twin, benchmark | §2.11 to §2.17, §2.23 |
| Field operations | work orders, inspection and issue reports with photos, offline capture | §2.20, §2.44 |
| Crops and livestock | crop observations, harvest reports, herds, pens, animals, breeding, weighing, rations, grazing, quarantine | §2.26, §2.30 |
| Resources | inventory ledger, holds, equipment and facility logs, homemade and purchased fertilizer from batch to sale | §2.21, §2.27, §2.29, §2.38 |
| Apps | React web app, Flutter offline-first phone app, English and Bahasa Indonesia | §2.42, §2.44, §2.46, §2.47 |

### Core Invariants
1. **Advisory Only (No Equipment Control):** Zero pump, valve, or actuator command endpoints exist anywhere in the backend, schema, or simulator.
2. **Never Guess / No Silent Defaults:** Missing inputs stay `NULL` with quality `'missing'`. Required missing data halts calculation runs as `incomplete` (`DATA_INCOMPLETE`); calculations never substitute `0`, `NaN`, or `Infinity`.
3. **Append-Only & Ledger Discipline:** Raw telemetry (`telemetry_readings`), calculation runs (`calculation_runs`), snapshots (`water_balance_snapshots`), generic results (`calculation_results`), input lineage (`run_input_refs`), and alert transitions (`alert_transitions`) are immutable/append-only. Operational readings (`field_readings`) and aggregated features (`telemetry_features`) use revisioning with a single `is_current` row.
4. **Versioned Immutable Rules:** Crop, soil, species, product, device-type, zone-attribute, and calculation-config versions are protected by PostgreSQL `forbid_mutation()` triggers (`UPDATE`/`DELETE` forbidden).
5. **Three-Way Irrigation Accounting:** Planned (schedule), actual (logged/metered), and effective (delivered to root zone after efficiency and cutoff rules) quantities stay strictly separate.
6. **Defense-in-Depth Farm Tenancy:** Every user API route is farm-scoped under `/api/v1/farms/{farmId}/...` and gated in Java by `FarmAccessGuard` (because the backend DB role bypasses RLS), backed by PostgreSQL Row-Level Security (RLS) policies for direct Supabase/PostgREST access.

### Tech Stack
- **Backend:** Java 21, Spring Boot 3.3.5, MyBatis-Plus 3.5.7, Spring Security OAuth2 Resource Server (Supabase JWT via `SUPABASE_JWKS_URI` or `SUPABASE_JWT_SECRET`), PostgreSQL JDBC (`?stringtype=unspecified` for `jsonb`), Flyway (off unless `BUMI_FLYWAY_ENABLED`), `sqlite-jdbc` for GeoPackage, Maven (`exec-maven-plugin` 3.5.0 for the simulator CLI).
- **Database:** PostgreSQL 16 + **PostGIS 3.4** / Supabase. Migrations in `supabase/migrations/` (`001` to `012`, `019` to `023`, `030` to `035`), dev seeds in `supabase/seed/` (`001` to `011`), throwaway Docker database via `scripts/scratch-db.sh` on `127.0.0.1:55432`.
- **Backend Geospatial:** JTS (`jts-core`, `jts-io-common` 1.20.0) for GeoJSON/WKT validation, PostGIS SQL for transforms, validity, overlap and vector tiles.
- **Web:** React 18.3.1, TypeScript 5.6.3, Vite 5.4.10, Tailwind 4, MapLibre GL 4.7, Recharts, lucide-react, `@supabase/supabase-js` 2.45.4, Vitest 2.1.4.
- **Phone:** Flutter (Dart ^3.12) with Riverpod, go_router, dio, sqflite, flutter_secure_storage, supabase_flutter, connectivity_plus, maplibre_gl.

### Repository layout
| Folder | Content |
|---|---|
| `backend/` | Spring Boot API, calculation engine, background jobs, device simulator |
| `frontend/` | React web app |
| `mobile/` | Flutter app (`android/`, `ios/`, `lib/`, `test/`) |
| `supabase/` | SQL migrations and dev seeds |
| `scripts/` | local database script |
| `docs/` | design specs, plans and briefs |
| `assets/` | brand logo |

---

## 2. Implemented Features (Detailed Breakdown)

### 2.1 Tenancy, Authentication & RBAC
- **Tables:** `organizations`, `organization_memberships`, `farms`, `farm_memberships`, `blocks`, `zones` (`001_v1_schema.sql`).
- **Role Hierarchy:** `owner` (4) > `manager` (3) > `supervisor` (2) > `field_operator` (1), mapped via `role_rank()` in SQL and `Role` enum in Java.
  - Org-level `owner` and `manager` automatically see and act on every farm in their organization.
  - `supervisor` and `field_operator` require an explicit `farm_memberships` row for each farm.
- **Auth Pipeline (`SecurityConfig.java`, `SecurityProperties.java`):**
  - Stateless JWT resource server verifying signature, expiry, and audience `aud=authenticated`.
  - Refuses to start if neither `SUPABASE_JWKS_URI` nor `SUPABASE_JWT_SECRET` is configured.
  - Only `/actuator/health` and `POST /api/v1/ingest` (device-key auth) bypass user JWT auth. The health path is allowed by the security rules, but the Actuator library is not installed, so it does not answer yet.
- **Authorization (`FarmAccessGuard.java`):**
  - Controllers check caller role on `{farmId}` first, then verify from the DB that every referenced `zoneId`, `snapshotId`, `alertId`, `deviceId`, `irrigationLineId`, or `planId` actually belongs to that farm.
- **RLS Policies:** `SECURITY DEFINER` helpers `auth_farm_role_rank()`, `auth_has_farm_role()`, and `auth_has_org_role()` avoid recursive RLS evaluation. Calculated tables and IoT tables (`devices`, `device_attachments`, `telemetry_readings`, `telemetry_features`) are read-only to authenticated users via RLS; the backend is the sole writer. `aggregation_state` and `aggregation_requests` have RLS enabled with zero user policies (backend-only).

### 2.2 Master Data, Immutable Profile Versions & Hydraulic Topology
- **Global Versioned Profiles** (protected by `forbid_mutation()` triggers):
  - `crop_profiles` / `crop_profile_versions` — seeded with `OIL_PALM`, `CORN`, `NAPIER_GRASS` (`kc`, `irrigation_cutoff`, `stages`, `heat_threshold_c`).
  - `soil_profiles` / `soil_profile_versions` — seeded with `clay`, `loam`, `sandy` (`field_capacity_mm`, `wilting_point_mm`, `max_daily_drainage_rate_mm`, `readily_available_fraction`, `runoff_factor`).
  - `species_profiles` / `species_profile_versions` — schema-ready, seeded with `CATTLE`, `GOAT` (no calculations yet).
  - `product_profiles` / `product_profile_versions` — schema-ready (F0), unseeded (for F6 cold chain/carcass).
  - `calc_config_versions` — extended in F0 (`002_calc_platform.sql`) with `effective_from` (`1970-01-01` for initial v1 rows, default `2026-01-01` for new rows) and `module_version`.
- **Shared N:M Hydraulic Topology:**
  - `pumps` ↔ `manifolds` ↔ `irrigation_lines` ↔ `zones` via `pump_manifold_links`, `manifold_line_links`, and `zone_irrigation_lines`.
  - Constraint trigger `trg_line_allocation` enforces that `SUM(allocation_fraction)` across zones sharing an `irrigation_line_id` never exceeds `1.0` (with `1.0001` rounding margin).
  - Composite foreign keys `(entity_id, farm_id)` prevent cross-farm links at the database level.
- **Time-Bound Crop Batches:**
  - `batches` attaches a `crop_profile_version_id` and `stage` to `(zone_id, subarea_key)` over a generated `daterange(start_date, end_date, '[)')`.
  - GiST exclusion constraint `batches_no_overlap` prevents overlapping `planned` or `active` batches on the same zone/subarea.
- **Farm Geolocation & Versioned Zone Attributes (F0, `ZoneAttributeService.java`):**
  - `farms` gained `latitude` (`[-90, 90]`), `longitude` (`[-180, 180]`), and `elevation_m`. Endpoint: `POST /api/v1/farms/{farmId}/location` (`manager+`).
  - `zone_attribute_versions` stores immutable effective-dated `exposure_index` (`> 0`) and `f_cover` (`[0, 1]`). Endpoints: `POST /api/v1/farms/{farmId}/zone-attributes` (`manager+`), `GET /api/v1/farms/{farmId}/zones/{zoneId}/attributes` (`field_operator+`).

### 2.3 Operational Inputs & Late-Data Detection (`InputService.java`)
- **Tables:**
  - `field_readings`: revisioned daily readings (`rainfall_mm`, `temp_max_c`, `et0_mm`, optional `soil_moisture_mm`), each carrying `source` (`manual | weather_api | simulated | iot_sensor`) and `quality` (`measured | imported | estimated | carried_forward | missing`). Partial unique index `ux_field_readings_current` guarantees one current revision per `(zone_id, reading_date)`. SQL check constraints enforce `(quality = 'missing') = (value IS NULL)`.
  - `storage_baselines`: opening soil-water baseline as of a specific date (`source`, `quality`).
  - `irrigation_plans`: advisory planned depth per zone/date (`status`: `planned | cancelled | superseded`; `044` adds `cancelled_by`, `cancelled_at`, `cancel_reason`).
  - `irrigation_events`: logged actual irrigation with `duration_min`, optional `volume_l` (metered `volume_l` takes precedence over $\text{flow rate (L/min)} \times \text{duration (min)} \times \text{allocation fraction}$), `is_voided`, `source`, `quality`.
- **Endpoints (`ApiController.java`):**
  - `POST /api/v1/farms/{farmId}/readings` (`field_operator+`)
  - `POST /api/v1/farms/{farmId}/irrigation-events` (`field_operator+`)
  - `POST /api/v1/farms/{farmId}/irrigation-plans` (`supervisor+`)
  - `POST /api/v1/farms/{farmId}/storage-baselines` (`supervisor+`)
- **Automatic Late-Data Queueing:** Saving a reading, irrigation event, plan, or storage baseline on or before any existing `calculation_runs.calc_date` for that zone automatically enqueues a `late_data` job into `calc_jobs`.

### 2.4 Pure Calculation Engine & Water Balance v1 (`water_balance@1`)
- **Pure Engine (`engine/`):**
  - `CalculationEngine`, `CalculationModule`, `FormulaStep`, `CalculationContext` have zero DB, clock, network, or random dependencies. Identical inputs + versions always yield identical outputs and traces.
- **`WaterBalanceModule` (`engine/modules/water/WaterBalanceModule.java`, 11 steps):**
  1. `input_completeness`: checks required inputs (`rainfall_mm`, `et0_mm`, `opening_storage`) and planned-but-unlogged irrigation. Missing required input halts run as `incomplete` (`DATA_INCOMPLETE`). Missing optional `temp_max_c` is noted and downstream check skipped. Opening gap > `max_opening_gap_days` raises `OPENING_STALE`.
  2. `irrigation_three_way`: computes $\text{effective} = 0$ during cutoff, else $\text{actual} \times \text{efficiency}$; raises `IRRIGATION_AFTER_CUTOFF` if water was logged during a cutoff stage, and `IRRIGATION_DEVIATES_FROM_PLAN` if actual diverges from plan beyond `plan_deviation_fraction` (default `0.2`).
  3. `effective_rain`: $R_{\text{runoff}} = R \times f_{\text{runoff}}$, $R_{\text{eff}} = R - R_{\text{runoff}}$.
  4. `crop_et`: $ET_c = ET_0 \times K_c$.
  5. `heat_check`: skipped when `temp_max_c` or `heat_threshold_c` is missing; raises `HEAT_STRESS` if `temp_max_c > heat_threshold_c`.
  6. `water_budget`: $W_{\text{avail}} = S_{\text{open}} + R_{\text{eff}} + I_{\text{eff}} - ET_c$.
  7. `drainage`: $E = \max(0,\ W_{\text{avail}} - FC)$, $D = \min(E,\ D_{\max})$, $W_{\text{surplus}} = E - D$; raises `WATERLOGGING_RISK` when $W_{\text{surplus}} > 0$.
  8. `closing_storage`: $S_{\text{close}} = \max(0,\ W_{\text{avail}} - D - W_{\text{surplus}})$ (clamped within $[0, FC]$).
  9. `stress_check`: $T = FC - RAF \times (FC - WP)$; $S_{\text{close}} < WP$ → `CRITICAL` (`BELOW_WILTING_POINT`), $S_{\text{close}} < T$ → `STRESS` (`WATER_STRESS`), else `OK`.
  10. `irrigation_recommendation`: advisory refill to `FC` when stressed and not at cutoff; else `0`.
  11. `sensor_reconcile`: compares end-of-day sensor moisture against model `closing`; raises `SENSOR_DRIFT` when `|measured - closing| > sensor_drift_mm` (default `20`).
- **Persistence & Idempotency (`RunService.java`):**
  - Endpoint: `POST /api/v1/farms/{farmId}/runs` (`supervisor+`, mandatory `Idempotency-Key` header, 1–128 chars). Replays identical `(farm_id, idempotency_key)` requests without creating new rows.
  - Serializes concurrent runs per zone via PostgreSQL advisory lock (`LockMapper`).
  - Chains revisions with `supersedes_run_id` (trigger `check_run_supersedes` verifies matching subject & date).
  - Records full input lineage in `run_input_refs` (`field_reading`, `irrigation_plan`, `irrigation_event`, `batch`, `storage_baseline`, `prior_snapshot`, `soil_profile_version`, `crop_profile_version`, `calc_config_version`).
  - Writes typed results to `water_balance_snapshots`: triggers `trg_snapshot_latest` (auto-demotes prior `is_latest_accepted` only on `accepted` insert; `incomplete` never touches it) and `trg_snapshot_guard` (immutable except `is_latest_accepted: true -> false`).
  - Generic table `calculation_results` (F0) exists with matching latest-accepted/immutability triggers and unique index `ux_results_latest` keyed on `(module_key, subject_type, subject_id, period_start, period_end)` (version-independent).
- **Trace Formats:**
  - Trace v1 (`TraceEntry`, `outputs` map) is currently emitted by `water_balance@1`.
  - Trace v2 (`engine/trace/TraceStep.java`, `TraceValue.java`) is implemented with single `outputValue`, `unit`, per-input `source`/`quality`, and `flagsApplied`, tested in `TraceV2Test.java`, ready for F2+.

### 2.5 Calculation Platform — Config Resolution, Job Queue, Cascades & Scheduler (F0)
> **Update:** the module registry now holds `water_balance@1` and `@2`, `telemetry.health`, `telemetry.dewpoint`, `telemetry.residual`, `hydraulics.line`, `hydraulics.capacity` and `flora.salinity`, and there are eight scheduled jobs (§2.48).

- **`ConfigResolver.java`:** Resolves the active `calc_config_versions` row with the latest `effective_from <= calcDate` (tie-breaking on highest `version`), so historical re-runs use the config in force on that date.
- **`ModuleRegistry.java` & `ModuleDescriptor.java`:** Central registry exposing `find(key, version)`, `dependentsOf(key)`, and `consumersOf(channel)`. Currently registers `water_balance@1` (zone subject, no dependencies, no consumed telemetry channels).
- **Job Queue (`calc_jobs`, `JobQueue.java`, `JobRequest.java`):**
  - Supports reasons: `nightly`, `late_data`, `cascade`, `dependency`, `manual`.
  - Partial unique index `ux_calc_jobs_live` deduplicates only `status = 'pending'` jobs per `(module_key, subject_type, subject_id, period_date)`, ensuring a running job cannot swallow a newer late-data enqueue.
- **Worker (`JobWorker.java`):**
  - Scheduled every 30s (`PT30S`, gated by `bumi.jobs.enabled`, runs on a dedicated 3-thread scheduling pool in `application.yml`).
  - Reclaims orphaned `running` jobs older than `bumi.jobs.lease` (`PT15M`) before claiming up to 50 jobs.
  - Sorts claimed jobs oldest `period_date` first; executes each in a `PROPAGATION_NESTED` transaction (savepoint) with max 3 attempts (`MAX_ATTEMPTS = 3`).
  - Handles `water_balance/zone` runs; records `run_id`, `status='done'`, or marks retry/`failed`.
- **Cascades (`CascadePlanner.java`, `CascadeService.java`):**
  - Captures `latestAcceptedBefore(job)` before execution so same-transaction `created_at` ties cannot confuse change detection.
  - Compares closing moisture, water status, and outputs; enqueues next day and dependent modules when outputs change, or propagates through `incomplete` days within `late_data`/`cascade` chains.
  - Enforces `bumi.jobs.max-cascade-days` (default `60`). Beyond the cap, halts propagation and raises/updates system alert `RECALC_WINDOW_EXCEEDED`, preserving the earliest `staleFrom`/`originDate`.
- **Nightly Scheduler (`NightlyScheduler.java`):**
  - Runs every 15 min (`0 */15 * * * *`).
  - For each farm whose local time (`farms.timezone`) is past `01:00`, enqueues yesterday's `water_balance` job for every active zone that has an active whole-zone batch (`subarea_key = ''`) and no existing nightly job for that date.

### 2.6 Alert Lifecycle & Audited Transitions
- **Tables:** `anomaly_alerts` (`OPEN -> ACKNOWLEDGED -> RESOLVED`) with partial unique index `ux_alerts_live` on `dedup_key = zone_id || ':' || code` (`where status in ('OPEN', 'ACKNOWLEDGED')`), and append-only `alert_transitions`.
- **DB-Enforced State Machine:** `apply_alert_transition()` trigger validates every move on insert into `alert_transitions` and atomically updates `anomaly_alerts.status` and `resolved_at`. Only `actor_type = 'system'` may reopen `ACKNOWLEDGED -> OPEN`.
- **Pure Diff Engine (`AlertLifecycle.java`) & `AlertService.java`:**
  - Accepted/incomplete runs upsert active alerts, bump `occurrence_count`/`last_seen_date`, escalate severity (reopening acknowledged alerts as system), and auto-resolve only alerts opened by a run (`opened_by_run_id IS NOT NULL`). System alerts (such as `RECALC_WINDOW_EXCEEDED`) stay open until a supervisor resolves them.
  - Alert dates use farm-local timezone.
- **Endpoints:**
  - `GET /api/v1/farms/{farmId}/alerts?zoneId=&includeResolved=` (`field_operator+`)
  - `POST /api/v1/farms/{farmId}/alerts/{id}/acknowledge` (`supervisor+`)
  - `POST /api/v1/farms/{farmId}/alerts/{id}/resolve` (`supervisor+`)

### 2.7 IoT Device Registry, Ingestion & Telemetry Aggregation (F1)
> **Update:** `cold_room`, `tank`, `herd_pen` and `warehouse` attachments are now accepted. Any sentence below that says they are rejected is history.

- **Versioned Device Types (`003_iot.sql`):** `device_types` and immutable `device_type_versions` seeded with:
  - `WEATHER_STATION` (`sample_interval_s: 300`, `stale_after_min: 30`): `temp_c`, `rh_pct`, `rain_mm`, `leaf_wetness_pct` (`time_above` threshold `50`), `battery_v` (`interval_s: 3600`).
  - `SOIL_PROBE` (`sample_interval_s: 900`, `stale_after_min: 60`): `soil_moisture_mm`, `soil_ec_ds_m`, `battery_v` (`interval_s: 3600`).
  - `FLOW_METER` (`sample_interval_s: 60`, `stale_after_min: 15`): `flow_l_min`, `volume_l`, `pressure_kpa`, `battery_v` (`interval_s: 3600`).
- **Devices & Time-Bound Attachments (`DeviceController.java`, `DeviceService.java`, `DeviceKeys.java`):**
  - `devices`: farm-scoped, unique `serial`, `status` (`active | retired`), `is_simulated`, SHA-256 hex `key_hash`, `key_rotated_at`.
  - `device_attachments`: non-overlapping `tstzrange` (`exclude using gist (device_id with =, valid_during with &&)`). Supports `zone`, `irrigation_line` (with optional `meter_role`: `line_meter | zone_meter`), and `pump`. Targets `cold_room`, `tank`, and `herd_pen` are allowed by schema check but rejected with 400 (`"attachment target not available yet"`) until F5/F6/M4/M10.
  - Endpoints: `GET /api/v1/farms/{farmId}/devices` (`field_operator+`, returns `lastSeenAt` from `max(received_at)` and `lastBatteryV`), `POST /farms/{farmId}/devices`, `POST .../devices/{id}/rotate-key`, `POST .../devices/{id}/attachments`, `POST .../devices/{id}/retire` (`manager+`).
  - The device list is one SQL query with lateral joins (type code, last seen, latest measured `battery_v`, current attachment and its target name), so its cost no longer grows with the number of devices (see §2.22).
  - "Current attachment" means the attachment valid right now (`valid_during @> now()`); a planned future move is not shown as current until it starts.
  - Retiring a device closes every attachment still open past "now" and empties attachments that had not started yet, so a retired device never keeps a live or planned target.
  - Back-dated attachment changes (`from < last_hour_end`) insert rows into `aggregation_requests` so both old and new subjects are re-aggregated.
- **Ingestion API (`POST /api/v1/ingest`, `iot/ingest/`):**
  - `IngestBodyLimitFilter` caps request body at **2 MiB** (413 on overflow, both `Content-Length` and chunked).
  - `IngestAuthInterceptor` / `DeviceAuthService` validates `X-Device-Serial` and `X-Device-Key` (hashed, active device) **before** JSON body parsing.
  - `IngestService` (`@Transactional(timeout = 30)`, max `1000` readings/batch from `telemetry_aggregation` config):
    - Idempotent on `(device_id, channel, ts, seq)` (`seq` defaults to `0`). Rows are written with multi-row inserts, 500 rows per statement (§2.50).
    - Rejected and **not stored**: `device_mismatch`, `unknown_channel`, `missing_timestamp`.
    - Stored in append-only `telemetry_readings` with `quality = 'missing'`, `value = null`, `raw_value` preserved, `reject_reason` set, and listed in `rejected`: `null_value`, `unit_mismatch`, `out_of_range`, `future_timestamp` (> 5 min skew).
    - Units are compared after Unicode NFC normalisation of both sides, so the same unit written in composed or decomposed form (e.g. `°C`) is not a `unit_mismatch`. The stored `unit` is still the sender's original string.
    - Sets `source` from device (`simulated` or `iot_sensor`).
    - Returns `{ accepted, duplicates, rejected: [{ index, reason }] }`. Resent stored-missing readings increment `duplicates` and remain listed in `rejected`.
- **Telemetry Aggregation (`AggregationService.java`, `FeatureMath.java`):**
  - Runs every 5 min (`PT5M`, own scheduler thread), locking singleton `aggregation_state` (`id = 1 FOR UPDATE`).
  - Processes closed UTC hours and closed farm-local days in **72-hour transactional chunks** (`MAX_CHUNK = PT72H`) until caught up or `bumi.aggregation.time-budget` (`PT60S`) is spent.
  - **Late-data pass first, every run (see §2.24):** before catching up, each run re-checks readings received since the `last_received_at` bookmark (minus a **2-minute overlap**, `OVERLAP = PT2M`, longer than the 30 s ingest timeout) and recomputes every already-closed hour/day they touch, even while catch-up is still behind. It walks readings in `(received_at, id)` order in bounded slices, one transaction per slice, and moves the bookmark forward after each committed slice, so no run repeats finished work.
  - Drains `aggregation_requests` (from back-dated attachment changes), writing `missing` revisions if a channel no longer has attached devices.
  - Computes `min`, `max`, `mean`, `sum`, `time_above_min`, `sample_count`, `expected_count` (using per-channel `interval_s` when set, else device type `sample_interval_s`), `completeness`, and `device_ids` lineage. Features below `min_completeness` (`0.8`) are marked `quality = 'missing'`.
  - Appends revisioned rows to `telemetry_features` (immutable except `is_current: true -> false`, unique index scoped by `farm_id`) only when values change; enqueues `late_data` jobs for modules consuming changed daily channels via `ModuleRegistry.consumersOf(channel)`.

### 2.8 Standalone IoT Device Simulator & CSV Replay (`simulator/`)
> **Update:** tanks, cold rooms and other sensors now have web and phone screens (§2.45).

- Plain Java CLI (`SimulatorMain.java`) with **zero Spring or database dependencies** — communicates strictly via HTTP `POST /api/v1/ingest` using device keys (`HttpIngestSink.java`).
- Flags: `--scenario=<classpath or file>`, `--ingest-url=<url>` (default `http://localhost:8080/api/v1/ingest`), `--mode=fast|realtime|live`, `--replay=<csv>` (`CsvReplay.java`), and for live mode `--backfill-days`, `--fault-rate`.
- Exit codes: `0` all accepted, `1` any rejected (including stored as missing), `2` usage or endpoint error (also a missing/unreadable `--replay` file or a malformed scenario path, reported as a clean message instead of a stack trace), `3` any duplicates (takes precedence over `1`).
- Reading `seq` is the index among readings sharing the same `(channel, ts)`, so re-running a scenario hits the ingest idempotency key and reports duplicates (exit `3`) instead of doubling data. Reset the scratch DB (`bash scripts/scratch-db.sh`) between scenario runs.
- Batches up to 500 readings per device in `deliverAt` order.
- Deterministic physics-plausible generators (`WeatherGenerator`, `SoilProbeGenerator` coupled to rain, `FlowMeterGenerator` with scheduled windows and clog/burst faults).
- 8 built-in YAML scenarios in `backend/src/main/resources/sim/scenarios/`: `normal_week`, `heatwave`, `clogged_line`, `pipe_burst`, `battery_drain`, `sensor_silent`, `sensor_bias`, `late_data`.

#### Farm engine and live mode (`simulator/farm/`)
- **16 device types** (`023_iot_devices.sql` + `sim/types/<CODE>.yaml`; `DeviceTypeFilesTest` keeps the two equal): weather station, soil probe, flow meter, rain gauge, water quality, pump monitor, tank level, water meter, cold room, silo, pen climate, animal scale, wind, sunlight, fuel tank, egg counter. All sensors only read; nothing is controlled.
- **Where they sit:** zones, irrigation lines, pumps, and the new `tanks` (`contents` water or fuel) and `cold_rooms` records, livestock pens and inventory warehouses (new attachment target `warehouse`). `DeviceService.attach` checks every target belongs to the farm; `meterRole` stays limited to zones and lines. There is no screen or API to manage tanks and cold rooms yet.
- **Three layers:** a shared `World` (sun, wind, temperature, humidity, rain, pump schedule; pure in seed and time), sensors (own code for linked ones, a YAML recipe for the others, so a simple new sensor is a type row plus a recipe file), and `VirtualDevice` (send interval, battery that drains, dies and is replaced a day later, lost connection with later delivery, stuck/spike/drift/silence faults).
- **Linked behaviour:** rain wets soil and fills the water tank; the pump raises line flow and pump power and drains the tank; outside heat warms pens and silo; an open cold room door warms the room.
- **Separate rain channel:** rain gauges send `gauge_rain_mm`, not `rain_mm`, so a zone with a weather station is not counted twice (aggregation merges by channel name).
- **Scenarios with `engine: farm`** use this engine (`full_farm.yaml` lists every dev device); the 8 older scenarios are unchanged.
- **Live mode** (`LiveRunner`): timestamps are now, aligned to each device's interval, so a restart creates no duplicate rows. While the backend is unreachable readings are kept (20 000 per device) and sent later; a refused key stops that device only.
- **Dev seed** `011_iot_devices_seed.sql` (never production; applied by `scratch-db.sh` only with `BUMI_SIM_FARM=1`): tanks, cold rooms, a warehouse and the devices, attached from 30 days before seeding.

### 2.9 Frontend Web Application (`frontend/src/`)
> **Update:** the screens described here were replaced by §2.42 and §2.46. Read those for how the web app works now.

- **`Login.tsx`:** Supabase email/password sign-in.
- **`App.tsx`:** Header with view switcher (`Zones` | `Devices`), user email, sign-out. Loads all accessible farms, zones, and open alerts on mount; loads devices per farm when viewing `Devices`.
- **`ActionQueue.tsx`:** Cross-farm live alert queue sorted by severity (`CRITICAL` → `WARNING` → `INFO`), then `OPEN` before `ACKNOWLEDGED`, then latest `lastSeenDate`. Click selects zone; `supervisor+` gets inline Acknowledge/Resolve buttons.
- **`ZoneList.tsx`:** Zone list cards displaying code, name, water status badge, open alert count badge, farm, active crop/stage, soil code, area, and latest closing storage vs FC/WP.
- **`TraceViewer.tsx`:** Snapshot detail card with acceptance/water status badges, missing/optional/non-measured summaries, active flag badges, 3-way irrigation cards (planned/actual/effective), balance metrics (opening, ETc, R_eff, drainage, advisory refill, closing), and expandable step-by-step calculation trace supporting **both Trace v1 and Trace v2**.
- **`DailyInputForm.tsx`:** Daily reading entry (`rainfall_mm`, `temp_max_c`, `et0_mm`, `soil_moisture_mm`) with per-field source and quality selectors; empty values are explicitly sent as `null` + `'missing'`. Save-only for `field_operator`; save-and-run (with `crypto.randomUUID()` `Idempotency-Key`) for `supervisor+`.
- **`AlertsPanel.tsx`:** Zone-scoped alert table with "include resolved" toggle, occurrence count/date range, and `supervisor+` Ack/Resolve buttons.
- **`DevicesPanel.tsx`:** Per-farm table showing serial, type code, attachment target (+ `meterRole`), relative `lastSeenAt` (flagged `stale` after 30 min), battery voltage, and `simulated` badge.
- **`api/client.ts`, `lib/roles.ts`, `lib/supabase.ts`, `types/api.ts`:** Typed fetch client attaching Supabase JWT, role-rank helper, and shared TypeScript DTOs (audited against Java DTOs by `ContractTest.java`).

### 2.10 Testing, Dev Seeds & Local Tooling
- **Backend Tests (`backend/src/test/java/`):**
  - Pure unit/contract tests: `WaterBalanceGoldenTest` (GT-01..06 + incomplete), `TraceV2Test`, `ContractTest` (Java↔TS DTO & SQL alignment), `FarmAccessGuardTest`, `SecurityConfigTest`, `ApplicationConfigTest`, `DeviceKeysTest`, `FeatureMathTest`, `IngestBodyLimitFilterTest`, `IngestUnitNormalizationTest`, `CascadePlannerTest`, `ModuleRegistryTest`, `DigitalTwinBenchmarkTest`, `CsvReplayTest`, `HttpIngestSinkTest`, `SimulationTest`, `SimulatorMainTest`.
  - Fast run without the slow simulator end-to-end test: `mvn test -DexcludedGroups=e2e` (`SimulatorE2ETest` is tagged `e2e`).
  - DB-backed integration tests (using `BUMI_IT_DB_URL` / `_USER` / `_PASSWORD`, `BUMI_IT_SEEDED=1`): `ApiFlowTest`, `MapperSmokeTest`, `SeedSmokeTest`, `CalcPlatformSchemaTest`, `ConfigResolverTest`, `JobQueueTest`, `CascadeServiceTest`, `TriggersTest`, `IotSchemaTest`, `DeviceApiTest`, `IngestTest`, `AggregationTest`, `SimulatorE2ETest`.
- **Frontend Tests (`frontend/src/components/`):** `ActionQueue.test.ts`, `TraceViewer.test.tsx`, `DevicesPanel.test.tsx`, `map/DigitalTwinBenchmark.test.tsx` (Vitest) + `tsc -b && vite build`.
- **Dev Seeds & Scripts:**
  - `supabase/seed/001_v1_dev_seed.sql`: repeatable org, 2 farms (`ALPHA`, `BRAVO`), 4 dev users (`owner@bumi.test`, `manager@bumi.test`, `supervisor@bumi.test`, `operator@bumi.test`, password `bumi-dev-123`; supervisor/operator restricted to `ALPHA`), blocks, zones, shared N:M irrigation topology, batches, baselines, readings, plans, events.
  - `supabase/seed/002_iot_dev_seed.sql`: 3 simulated devices on Farm `ALPHA` (`SIM-WS-01`, `SIM-SP-CORN-01`, `SIM-FM-LA-01`) with public dev keys attached from `2026-03-01 00:00+07`.
  - `DevSeedRunner.java`: optional `--spring.profiles.active=dev-seed` runner to compute seeded days.
  - `scripts/scratch-db.sh` & `scripts/scratch-db.env`: clean Docker Postgres 16 container `bumi-pg` on port `55432`, creates minimal `auth` schema, applies all migrations and seeds in order.

### 2.11 Geospatial Intelligence — Phase 1A Spatial Foundation (`004_gis_foundation.sql`, `gis/`)
- **PostGIS & Multi-UTM Indonesia Strategy:**
  - Enables `postgis` extension (compatible with both Docker `postgis/postgis:16-3.4` and Supabase Cloud `extensions` schema).
  - `farms` gained `utm_srid` (`32601..32760`) and `enforce_non_overlapping_zones` (default `true`).
  - Canonical geometry storage is `EPSG:4326` (`geometry(Geometry, 4326)`); `source_srid` is preserved on every version.
  - Helper function `utm_srid_for_point(lon, lat)` (SQL + Java `GeoMath.utmSridForPoint`) derives exact UTM zone across Indonesia (zones 46–54 N/S, e.g., West Java `EPSG:32748`, Central Kalimantan `EPSG:32749`). Metric area/perimeter/length are calculated in UTM (never raw degrees), falling back to `::geography` when geometry spans > 6°.
- **Configurable Hierarchy & Spatial Assets:**
  - `spatial_hierarchy_nodes`: optional parent-child nodes (`farm`, `estate`, `sub_estate`, `division`, `block`, `plot`, `zone`, `agricultural_zone`) with optional 1:1 links to existing `farms`, `blocks`, `zones` via unique partial index `ux_shn_linked`.
  - `spatial_assets`: physical non-plot assets (`warehouse`, `water_source`, `reservoir`, `water_storage`, `irrigation_canal`, `pipeline`, `pump_station`, `manifold_node`, `irrigation_line`, `irrigation_outlet`, `irrigation_zone`, `drainage_channel`, `road`, `sensor_station`, `custom`) with optional links to `pumps`, `manifolds`, `irrigation_lines`, `devices`, or `zones`.
- **Append-Only Versioned Geometries (`spatial_feature_versions`):**
  - Supports `farm`, `block`, `zone`, `hierarchy_node`, `spatial_asset` with contiguous non-overlapping `tstzrange` (`exclude using gist`).
  - DB constraints enforce `ST_IsValid(geom)`, `not ST_IsEmpty(geom)`, and `not isempty(valid_during)`.
  - Guard trigger `trg_sfv_guard` forbids `DELETE` and allows `UPDATE` only for demoting `is_current: true -> false` and closing `valid_during` upper bound.
  - Non-overlapping zone validation (`ST_Relate(..., '2********')`) rejects interior overlap while permitting shared touching borders when `farms.enforce_non_overlapping_zones = true`.
- **Flora Spatial Integration (Non-Duplicating):**
  - `run_input_refs.ref_type` extended to allow `'spatial_feature_version'`. `RunService.resolve(...)` records the active polygon version ID in force on `calc_date` when present (100% backward compatible if a zone has no polygon).
  - Saving a zone polygon **never silently overwrites** `zones.area_m2`; the API returns `areaDiscrepancyPct` and exposes explicit `POST /api/v1/farms/{farmId}/gis/zones/{zoneId}/sync-area` (`manager+`).
- **Native PostGIS Vector Tiles & Map Layers:**
  - `spatial_layers` stores per-farm layer definitions, groups, source kinds, zoom bounds, and styles (`name_key` ready for EN/ID i18n).
  - `GisMvtService` serves `GET /api/v1/farms/{farmId}/gis/tiles/{layerCode}/{z}/{x}/{y}.mvt` (`application/vnd.mapbox-vector-tile`) via `ST_AsMVT` + `ST_TileEnvelope`, filtered strictly by `farm_id` inside the subquery and returned with `Cache-Control: private, max-age=60` (no GeoServer needed for Phases 1–3).
- **Staged Import / Export (`spatial_imports`, `ImportFileParser.java`, `GisImportExportService.java`):**
  - Supports Phase 1A formats **GeoJSON** (RFC 7946 `FeatureCollection`, `Feature`, raw `Geometry`, optional CRS detection) and **CSV** (lat/lon columns or WKT column, UTF-8 BOM + RFC-4180 quote handling).
  - Enforces safety caps: `25 MiB` max file, `10,000` features max, `50,000` vertices/feature max.
  - Workflow: upload & validate (JTS + PostGIS `ST_IsValid`) → preview → idempotent commit (`Idempotency-Key`) → append-only revert (demotes imported versions and re-appends prior geometry without `DELETE`).
  - Export supports GeoJSON and CSV (with WKT + SRID + metric attributes).
- **Security, RLS & Contract Compliance:**
  - All routes under `/api/v1/farms/{farmId}/gis/...` are RBAC-gated via `FarmAccessGuard` (`field_operator+` read/tile/measure/search, `supervisor+` export/import list, `manager+` write/import commit/revert/sync-area) and pass `ContractTest` (zero actuator-like URLs, all 10 new GIS DTOs mirrored in `frontend/src/types/api.ts`).
  - PostgreSQL RLS enabled on all 5 spatial tables; `spatial_feature_versions` and `spatial_imports` are read-only via RLS (backend is sole writer).
  - Bonus F1 security fix included in `004_gis_foundation.sql`: `revoke select (key_hash) on devices from authenticated;`.
  - `scripts/scratch-db.sh` hardened to bind `127.0.0.1:55432`, fail loudly on empty migrations dir, and wait on TCP readiness (avoiding Postgres Docker entrypoint initdb restart race).
- **Dev Seed (`003_gis_dev_seed.sql`) & Tests:**
  - Seeds realistic polygons for Farm `ALPHA` (West Java, `EPSG:32748`) and Farm `BRAVO` (Central Kalimantan, `EPSG:32749`), matching `zones.area_m2` exactly.
  - Added `GeoMathTest`, `ImportFileParserTest`, `GisSchemaTest` (PostGIS + triggers + RLS), and `GisApiTest` (CRUD, UTM accuracy, overlap rules, MVT tiles, measure/search, import/commit/idempotency/revert/export, Flora provenance, cross-farm isolation).

### 2.12 Geospatial Intelligence — Phase 1B Extended Import/Export Formats & Default Layers (`005_gis_default_layers.sql`, `gis/format/`)
- **Automatic Default Spatial Layers (`005_gis_default_layers.sql`):**
  - Adds `seed_default_spatial_layers()` trigger function (`SECURITY DEFINER`, `set search_path = public`) attached via `trg_farms_default_spatial_layers` (`after insert on farms`), inserting 4 default layers (`farms`, `blocks`, `zones`, `assets`) with `on conflict (farm_id, code) do nothing`.
  - Backfills existing farms missing any of the 4 default layers so new and seeded farms behave identically.
- **Zero-GeoTools Vector Codecs (`backend/src/main/java/com/bumi/agropastura/gis/format/`):**
  - Added lightweight `org.xerial:sqlite-jdbc:3.46.1.3` (no GeoTools/GDAL dependency bloat).
  - `ExportFeatureRow`: shared projection record (`subjectType`, `subjectId`, `code`, `name`, `version`, `sourceSrid`, `calcSrid`, `areaM2`, `perimeterM`, `lengthM`, `centroidLon`, `centroidLat`, `wkt`) for CSV, GeoPackage, and KML exports.
  - `KmlCodec`: pure JDK XML DOM + JTS KML 2.2 codec supporting `Point`, `LineString`, `Polygon` (with `innerBoundaryIs` holes), `MultiGeometry`, `ExtendedData` (`<Data>`), and `SchemaData` (`<SimpleData>`). XXE-hardened (`disallow-doctype-decl`, external entities/DTDs disabled, `FEATURE_SECURE_PROCESSING`, `XInclude`/`expandEntityReferences` off, namespace-aware DOM).
  - `GeoPackageCodec`: OGC GeoPackage 1.3 vector codec (`sqlite-jdbc` + JTS WKB/GPB). Validates SQLite magic header, opens uploaded `.gpkg` strictly read-only on a temp file deleted immediately in `finally` (closing JDBC `Connection` before reading/deleting on Windows), discovers first vector layer, detects SRID from `gpkg_geometry_columns`/GPB header, and exports full GeoPackage 1.3 schema (`PRAGMA application_id = 0x47504B47`, `user_version = 10300`, `gpkg_spatial_ref_sys`, `gpkg_contents`, `gpkg_geometry_columns`, `features`).
  - `ShapefileCodec`: pure JDK `ZipInputStream` + `ByteBuffer` + JTS ESRI Shapefile (`.zip`) reader. Extracts strictly in memory (never writes zip entries to disk), hardened against Zip-Slip (`..`, leading `/` `\`, `:`) and zip bombs (max 100 entries, 100 MiB uncompressed, max 50x ratio above 1 MiB). Parses `.prj` (`AUTHORITY["EPSG",...]` and `UTM_Zone_NN[NS]`), `.cpg` charset, `.dbf` attributes (skipping deleted rows), and `.shp` types `0,1,3,5,8,11,13,15,18,21,23,25,28` stripped to 2D with ESRI winding order (CW outer shell, CCW hole).
- **Parser & Export Service Wiring:**
  - `ImportFileParser`: detects `.gpkg` (`geopackage`), `.kml` (`kml`), `.zip` (`shapefile`), rejects bare `.shp` with clear guidance to upload a `.zip` containing `.shp`, `.dbf`, and `.prj`, and decodes UTF-8/BOM only for text formats (`geojson`, `csv`) so binary payloads stay intact.
  - `GisImportExportService`: extended `exportFeatures` to support `gpkg`/`geopackage` (`application/geopackage+sqlite3`, `farm-<farmId>.gpkg`) and `kml` (`application/vnd.google-earth.kml+xml`, `farm-<farmId>.kml`) with defensive JDBC type conversion (`toExportRows`). Reuses existing `/api/v1/farms/{farmId}/gis/imports`, `.../commit`, `.../revert`, and `/export` endpoints (no URL changes).
- **Verification & Tests:**
  - Added `KmlCodecTest` (geometries, holes, `ExtendedData`/`SchemaData`, XXE rejection, round-trip), `GeoPackageCodecTest` (`GPKG` app_id header, non-SQLite rejection, custom UTM `32748` detection, round-trip), and `ShapefileCodecTest` (synthetic `.shp`/`.dbf`/`.prj` mixed geometries + CW shell/CCW hole, `.prj` EPSG/UTM detection, Zip-Slip/zip-bomb/missing-`.shp` rejection).
  - Extended `ImportFileParserTest` (`.gpkg`/`.kml`/`.zip` detection + `.shp` guidance), `GisSchemaTest` (`newFarm_autoSeedsDefaultSpatialLayers`), and `GisApiTest` (end-to-end MockMvc upload/commit/revert for `.gpkg`, `.kml`, and UTM `32748` `.zip` verifying canonical `EPSG:4326` reprojection plus `?format=gpkg` and `?format=kml` export round-trips).

### 2.13 Geospatial Intelligence — Phase 2 Interactive Farm Map UI (`MapLibre GL JS` & EN/ID i18n)
> **Update:** satellite imagery from Esri is now the default basemap (§2.42).

- **Open-Source Web Mapping (`frontend/package.json`, `frontend/src/components/map/`):**
  - Installed `maplibre-gl@^4.7.1`, dynamically imported inside `FarmMapView.tsx` so Vite code-splits MapLibre into its own chunk (`802 kB` raw / `218 kB` gzip) and Vitest stays fast in `node` environment.
  - Supports 3 zero-cost open-source basemaps (`OSM`, `OpenTopoMap`, `Blank` canvas) with zero ArcGIS/paid API key dependencies and zero external glyph URL requirement.
  - **JWT-scoped `transformRequest`:** attaches `Authorization: Bearer <token>` strictly when `url.startsWith(API_BASE)` so tokens never leak to public basemap tile hosts.
- **Bilingual i18n Module (`frontend/src/i18n/`):**
  - Added `en.ts`, `id.ts`, and `index.ts` covering header navigation, all GIS layer names/groups, basemaps, search, inspector, measure/draw tools, asset categories, and Import Wizard copy with 100% EN/ID key parity.
  - `defaultLocaleForRole` defaults `field_operator` to Bahasa Indonesia (`id`) and supervisory/management roles to English (`en`), persisted in `localStorage` (`bumi.locale`) and toggled via compact `EN | ID` switch in `App.tsx`.
- **Typed GIS Client & Contract Compliance (`frontend/src/api/client.ts`, `frontend/src/types/api.ts`):**
  - Added `gisSummary`, `gisLayers`, `gisHierarchy`, `gisAssets`, `gisCreateAsset`, `gisFeatures`, `gisFeatureHistory`, `gisAddFeatureVersion`, `gisSyncZoneArea`, `gisMeasure`, `gisSearch`, `gisImports`, `gisUploadImport` (`postMultipart`), `gisCommitImport` (`Idempotency-Key`), `gisRevertImport`, `gisExport` (`downloadBlob`), and `gisTileUrl`.
  - Audited against `GisController.java` and Java DTOs by `ContractTest` (4/4 passing).
- **Interactive Map Components (`frontend/src/components/map/`):**
  - `mapGeometry.ts`: pure TS helpers (`buildMapStyle`, `layerStyleProps`, `parseCoordSearch`, `buildDraftGeometry`, `buildDraftFeatureCollection`, Haversine `estimateDistanceM`, spherical `estimateAreaM2`, locale-aware `formatArea`/`formatDistance`/`formatCoords`).
  - `MapLayerPanel.tsx`: basemap switcher, grouped MVT layers with visibility toggles, opacity sliders, color swatch legends, feature count badges, and asset category filter (15 categories).
  - `MapSearchBar.tsx`: code/name text search and `lat, lon` point-in-polygon coordinate search with fly-to navigation.
  - `FeatureInspector.tsx`: displays UTM metrics (`calcSrid`, area/ha, perimeter, length, centroid, `sourceSrid`, `sourceType`), clickable version history with map preview, Flora zone water-balance card with **"View Flora water balance"** link to `TraceViewer`, area discrepancy warning + `manager+` **"Sync zone area"** action, and `manager+` **"Edit geometry"** action.
  - `MeasureDrawToolbar.tsx`: distance/area measurement with live client preview and PostGIS UTM verification (`gisMeasure`), plus `manager+` Point/LineString/Polygon creation (`gisCreateAsset`) and geometry version editing (`gisAddFeatureVersion`).
  - `ImportWizardModal.tsx`: 3-step staged import UI (`.geojson`, `.json`, `.csv`, `.gpkg`, `.kml`, `.zip`) with validation summary, issues list, feature preview table, attribute mapping, idempotent commit (`crypto.randomUUID()`), import history table, and append-only revert for `manager+`.
  - `FarmMapView.tsx`: integrates toolbar (farm selector, UTM badge, mode switcher, Fit Farm, Import, Export `geojson`/`csv`/`gpkg`/`kml`), collapsible layer panel, MVT vector layers with dynamic visibility/opacity/category filters, highlight & draft GeoJSON overlays, `NavigationControl`, metric `ScaleControl`, and pointer coordinate/zoom HUD.
- **Verification & Tests:**
  - Added `frontend/src/i18n/i18n.test.ts` (3 tests: EN/ID parity, interpolation, role default), `mapGeometry.test.ts` (5 tests: coord parser, draft auto-close, geodesic estimates, zero-ArcGIS styles, formatters), and `MapPanels.test.tsx` (4 SSR tests: `MapLayerPanel`, `FeatureInspector` RBAC, `MeasureDrawToolbar`, `ImportWizardModal`).
  - Vitest: 27/27 pass; `tsc -b && vite build`: exit 0; Backend `ContractTest`: 4/4 pass.

### 2.14 Geospatial Intelligence — Phase 3 Irrigation & Flora Spatial Integration (`006_gis_hydraulics.sql`)
- **Explicit Hydraulic Topology Schema (`006_gis_hydraulics.sql`, `004_gis_hydraulics_seed.sql`):**
  - Adds `water_sources`, `hydraulic_nodes`, and `hydraulic_edges` with farm-scoped composite FKs, `from_node_id <> to_node_id` check, indexes (`ix_ws_farm`, `ix_hn_farm_kind`, `ix_he_farm_from`, `ix_he_farm_to`), and RLS (`field_operator` select, `manager` write).
  - Enforces strict architectural invariant: **hydraulic connectivity is modeled strictly via explicit `hydraulic_edges`, never inferred from geometric proximity**.
  - Updates `seed_default_spatial_layers()` and backfills existing farms with `flora_water` (`geojson`, z-order `32`, default hidden) and `irrigation` (`mvt_vector`, z-order `35`, default visible).
  - Repeatable dev seed `004_gis_hydraulics_seed.sql` wires `WS-01 -> P-1/P-2 -> M-1/M-2 -> L-A/L-B/L-C -> Z-CORN-01/Z-NAPIER-01/Z-CORN-02` on ALPHA (`EPSG:32748`, where `M-1` feeds `Z-CORN-01` & `Z-NAPIER-01` only — NOT geometrically adjacent `Z-CORN-02`) and `WS-B1 -> P-9 -> M-9 -> L-9 -> Z-PALM-01` on BRAVO (`EPSG:32749`).
- **Backend Graph Tracer, MVT Layer & Flora Aggregator (`gis/`):**
  - Entities & mappers: `WaterSource`, `HydraulicNode`, `HydraulicEdge` + `WaterSourceMapper`, `HydraulicNodeMapper`, `HydraulicEdgeMapper`.
  - `HydraulicGraph.java`: pure cycle-safe BFS (`downstream`, `upstream`, `both`) returning deduplicated upstream/downstream node IDs, traversed edge IDs, reached zone IDs, and `connectedWaterSourceCountForZone(zoneId)`.
  - `GisMvtService` & `SpatialQueryDao`: adds `irrigation` MVT tile layer, `queryCurrentGeometriesForSubjects`, `existsInFarmTable`, and `queryFloraZoneSpatialRows` (reads existing `water_balance_snapshots` with `is_latest_accepted = true` — **never duplicates Flora calculation math**).
  - `GisHydraulicsService` & `GisController`: adds farm-scoped, RBAC-gated endpoints (`ContractTest`-compliant, zero actuator keywords):
    - `GET/POST /farms/{farmId}/gis/water-sources`
    - `GET /farms/{farmId}/gis/hydraulics/network`
    - `POST /farms/{farmId}/gis/hydraulics/nodes`
    - `POST /farms/{farmId}/gis/hydraulics/edges`
    - `GET /farms/{farmId}/gis/hydraulics/trace/{nodeId}?direction=both|downstream|upstream`
    - `GET /farms/{farmId}/gis/flora-water-balance?date=YYYY-MM-DD`
- **Frontend Choropleth & Hydraulics UI (`frontend/src/components/map/`, `frontend/src/i18n/`):**
  - Extended `api.ts`, `client.ts`, and EN/ID dictionaries (`en.ts`, `id.ts`) with full 100% key parity for Phase 3.
  - `mapGeometry.ts`: adds `floraColorForZone` (neutral `#90a4ae` for missing snapshots so unavailable data is never mistaken for stress/healthy), `floraLegendStops`, `buildFloraChoroplethGeoJson`, and `buildHydraulicTraceGeoJson`.
  - `IrrigationNetworkPanel.tsx`: 3-tab drawer (`Topology & trace` with node BFS tracing + coverage gap counts, `Flora comparison` with choropleth metric selector + optional snapshot date + zone comparison table & Flora link, `Manage` forms gated to `manager+`).
  - `FarmMapView.tsx`: adds `Hydraulics & Flora` toggle button and MapLibre GeoJSON overlays `bumi-flora-choropleth` and `bumi-hydraulic-trace`.
- **Verification & Tests:**
  - Added `HydraulicGraphTest.java` (diamond DAG directionality, dedup, cycle termination, invalid direction), extended `GisSchemaTest.java` (6 default layers + self-loop/cross-farm FK + RLS), extended `GisApiTest.java` (full E2E hydraulics + M-1 vs Z-CORN-02 isolation + `irrigation` MVT + Flora spatial integration), extended `mapGeometry.test.ts` and `MapPanels.test.tsx`.
  - Verified green against live PostGIS 3.4 (`scripts/scratch-db.sh` applied `001`–`006` + seeds `001`–`004` cleanly):
    - Backend unit/contract + PostGIS IT suite (`ContractTest`, `HydraulicGraphTest`, `GeoMathTest`, `ImportFileParserTest`, `KmlCodecTest`, `GeoPackageCodecTest`, `ShapefileCodecTest`, `WaterBalanceGoldenTest`, `ApiFlowTest`, `MapperSmokeTest`, `SeedSmokeTest`, `GisApiTest`, `GisSchemaTest`): **100/100 pass**, `BUILD SUCCESS` (after splitting `GisSchemaTest.hydraulics_rlsIsolatesBetweenFarms` from aborted tx and running Flora check on `Z-NAPIER-01` which has seeded `2026-03-01` plan + metered event).
    - Frontend `npm test`: **29/29 pass**; `tsc -b && vite build`: **exit 0**.

### 2.15 Geospatial Intelligence — Phase 4 Terrain & Environmental Intelligence (`007_gis_terrain.sql`, `gis/terrain/`)
- **Separated Source / Run / Derived Schema (`007_gis_terrain.sql`, `005_gis_terrain_seed.sql`):**
  - `terrain_datasets`: farm-scoped DEM registry (`copernicus_glo30`, `srtm_30m`, `demnas_id`, `drone_photogrammetry`, `lidar`, `geotiff_upload`, `ascii_grid_upload`, `survey_points`, `other`) with `bbox_geom` GiST index, optional `tile_url_template` (COG/XYZ/TiTiler), SHA-256 checksum, and inline `grid_payload` for `.asc`/`.csv` grids.
  - `spatial_processing_runs`: versioned async job ledger (`terrain_zonal_v1`, `sentinel2_indices_v1`, `hydrology_export_v1`), idempotent on `(farm_id, idempotency_key)`, with `trg_spr_no_delete` forbidding deletion.
  - `zone_terrain_stats`: append-only derived zonal stats referencing exact `spatial_feature_version_id`, `run_id`, and `terrain_dataset_id`, partial unique `ux_zts_current`, and `trg_zts_guard` allowing only `is_current: true -> false`.
  - RLS enabled on all 3 tables (`terrain_datasets`: `field_operator` select / `manager` write; `spatial_processing_runs` & `zone_terrain_stats`: read-only via RLS, backend worker is sole writer).
  - Updated `seed_default_spatial_layers()` and backfilled farms with `'terrain'` (`geojson`, z-order `33`, default hidden) → **7 default layers/farm**.
  - Repeatable seed `005_gis_terrain_seed.sql`: seeds `DEM-ALPHA-GLO30` (West Java highland `760–782 m`) and `DEM-BRAVO-DEMNAS` (Central Kalimantan lowland `22–26 m`), baseline completed runs, and initial `zone_terrain_stats`.
- **Pure Java DEM Parser & Terrain Analyzer (`backend/src/main/java/com/bumi/agropastura/gis/terrain/`):**
  - `DemGrid.java`: Esri ASCII Grid (`.asc`) and regular `lon,lat,elevation_m` CSV parser (`MAX_CELLS = 250_000`), bilinear interpolation, `cos(lat)` metric spacing for `EPSG:4326`, JSON payload round-trip.
  - `TerrainAnalyzer.java`: Horn (1981) 3×3 finite-difference slope (deg/pct) and aspect (0–360° clockwise from N, `-1` flat), D8 steepest-descent flow accumulation, Topographic Wetness Index ($TWI = \ln\left(\dfrac{a}{\tan(\max(\beta,\ 0.005))}\right)$), FAO/agronomic slope/aspect/drainage/runoff classifiers, and `centroid_bilinear` fallback for tiny plots. Explicitly documented as **DEM terrain heuristics, separate from advanced hydrodynamic modeling**.
- **Async Worker & REST API (`GisTerrainService`, `TerrainWorker`, `GisController`):**
  - `POST /farms/{farmId}/gis/terrain/runs` returns `202 Accepted` and **only enqueues** a `queued` run (idempotent on `Idempotency-Key`, zero raster math in HTTP request thread).
  - `TerrainWorker` (`@Scheduled`, toggleable via `bumi.gis.terrain-worker-enabled`) claims queued jobs via `FOR UPDATE SKIP LOCKED` and executes `GisTerrainService.executeRun(...)`.
  - Endpoints (`ContractTest`-compliant, RBAC-gated):
    - `GET/POST /farms/{farmId}/gis/terrain/datasets` & `POST .../datasets/upload` (`.asc`/`.csv`)
    - `GET/POST /farms/{farmId}/gis/terrain/runs` & `POST .../runs/{runId}/retry`
    - `GET /farms/{farmId}/gis/terrain/zones` & `GET .../zones/{zoneId}/history`
- **Frontend Choropleth & Terrain Panel (`frontend/src/components/map/`, `frontend/src/i18n/`):**
  - Extended `api.ts`, `client.ts`, `en.ts`/`id.ts` (100% EN/ID key parity), and `mapGeometry.ts` (`terrainColorForZone`, `buildTerrainChoroplethGeoJson` with neutral grey `#90a4ae` for missing data).
  - Added `TerrainIntelligencePanel.tsx` (3 tabs: `Overview`, `Datasets & runs`, `Manage` gated to `manager+`) with explicit advisory hydrology separation disclaimer.
  - Wired `Terrain` toggle button and mutually-exclusive `bumi-terrain-choropleth` layer into `FarmMapView.tsx`.
- **Verification & Tests:**
  - Added `TerrainAnalyzerTest.java` (4 unit tests), extended `GisSchemaTest.java` (7 default layers + `no_delete` + RLS), extended `GisApiTest.java` (end-to-end upload `.asc` → queue `202` → idempotent replay → `executeRun` → zonal stats & history), extended `mapGeometry.test.ts` and `MapPanels.test.tsx`.
  - Verified green against live PostGIS 3.4 (`scripts/scratch-db.sh` applied `001`–`007` + seeds `001`–`005`):
    - Backend suite (14 classes: `ContractTest`, `TerrainAnalyzerTest`, `HydraulicGraphTest`, `GeoMathTest`, `ImportFileParserTest`, `KmlCodecTest`, `GeoPackageCodecTest`, `ShapefileCodecTest`, `GisSchemaTest`, `GisApiTest`, `ApiFlowTest`, `WaterBalanceGoldenTest`, `SeedSmokeTest`, `MapperSmokeTest`): **107/107 pass**, `BUILD SUCCESS`.
    - Frontend `npm test`: **31/31 pass**; `tsc -b && vite build`: **exit 0**.

### 2.16 Geospatial Intelligence — Phase 5 Satellite & Remote Sensing Intelligence (`008_gis_satellite.sql`, `gis/satellite/`)
- **Cloud-Safe Schema & Seed (`008_gis_satellite.sql`, `006_gis_satellite_seed.sql`):**
  - `satellite_observations`: farm-scoped scene metadata (`sentinel_2a/2b/2c`, `landsat_8/9`, `planet_scope`, `drone_multispectral`, `other`), `L2A`/`L1C`/`SR`/`ortho`, cloud %, 10 m default resolution, STAC/URI refs, `footprint_geom` GiST index, and inline `band_samples_json`.
  - `vegetation_index_results`: append-only zonal `NDVI`, `NDWI`, `EVI` stats linked to `observation_id`, `run_id` (`spatial_processing_runs`), and `spatial_feature_version_id`. Enforces DB invariant **`(observation_quality in ('cloudy_masked','missing','out_of_footprint')) = (ndvi_mean is null and ndwi_mean is null and evi_mean is null)`** so unavailable/cloudy pixels are never conflated with stressed or healthy crops. Guard trigger `trg_vir_guard` forbids `DELETE` and allows only `is_latest: true -> false`.
  - RLS enabled (`satellite_observations`: `field_operator` select / `manager` write; `vegetation_index_results`: read-only via RLS, backend worker is sole writer).
  - Updated `seed_default_spatial_layers()` and backfilled farms with `'vegetation'` (`geojson`, z-order `34`, default hidden) → **8 default layers/farm**.
  - Repeatable seed `006_gis_satellite_seed.sql`: seeds 3 Sentinel-2 L2A scenes on ALPHA (`2026-02-15` clear, `2026-02-25` heavy cloud with NULL indices on `Z-NAPIER-01`/`Z-CORN-02`, `2026-03-01` clear growth) and 2 scenes on BRAVO.
- **Pure Java Index & Cloud-Masking Engine (`VegetationIndexCalculator.java`):**
  - Masks Sentinel-2 L2A SCL classes (valid: `{2,4,5,6,7}`; invalid cloud/shadow: `{0,1,3,8,9,10,11}`), auto-scales integer DN (`> 1.5` divided by `10000`), computes `NDVI`, `NDWI`, `EVI` clamped to `[-1, 1]`, emits `null` indices when `validRatio < 0.30` (`cloudy_masked`) or `total == 0` (`missing`), and outputs advisory `suggestedFCover` only on valid/partial-cloud observations.
  - Parses uploaded CSV band samples (`zone_code,b02,b03,b04,b08,scl`, max `100,000` rows).
- **Async Worker & REST API (`GisSatelliteService`, `SatelliteWorker`, `GisController`):**
  - `POST /farms/{farmId}/gis/satellite/runs` returns `202 Accepted` and **only enqueues** a `queued` run (`sentinel2_indices_v1`, idempotent on `Idempotency-Key`). `SatelliteWorker` (`@Scheduled`, toggleable via `bumi.gis.satellite-worker-enabled`) executes runs asynchronously via `FOR UPDATE SKIP LOCKED`.
  - Endpoints (`ContractTest`-compliant, RBAC-gated):
    - `GET/POST /farms/{farmId}/gis/satellite/observations` & `POST .../observations/upload`
    - `GET/POST /farms/{farmId}/gis/satellite/runs` & `POST .../runs/{runId}/retry`
    - `GET /farms/{farmId}/gis/satellite/indices?date=YYYY-MM-DD`
    - `GET /farms/{farmId}/gis/satellite/compare?dateA=YYYY-MM-DD&dateB=YYYY-MM-DD`
    - `GET /farms/{farmId}/gis/satellite/zones/{zoneId}/history`
- **Frontend Panel & Non-Diagnostic Choropleth (`frontend/src/components/map/`, `frontend/src/i18n/`):**
  - Extended `api.ts`, `client.ts`, `en.ts`/`id.ts` (100% EN/ID parity), and `mapGeometry.ts` (`satelliteColorForZone`, `satelliteDeltaColor`, `buildSatelliteChoroplethGeoJson`, `buildSatelliteDeltaChoroplethGeoJson` — always neutral `#90a4ae` for cloudy/missing/non-comparable zones).
  - Added `SatelliteIntelligencePanel.tsx` (3 tabs: `Indices`, `Compare`, `Scenes` w/ `manager+` upload/queue) displaying an explicit non-diagnostic disclaimer (`NOT definitive crop-health diagnoses` / `BUKAN diagnosis definitif`).
  - Wired `Satellite` toggle button and mutually-exclusive `bumi-satellite-choropleth` layer into `FarmMapView.tsx`.
- **Verification & Tests:**
  - Added `VegetationIndexCalculatorTest.java` (4 unit tests), extended `GisSchemaTest.java` (8 default layers, cloudy null CHECK, `no_delete`, RLS), extended `GisApiTest.java` (end-to-end CSV upload → queue `202` → idempotent replay → `executeRun` → `valid` vs `cloudy_masked` NULL check → date compare → zone history), extended `mapGeometry.test.ts` and `MapPanels.test.tsx`.
  - Verified green against live PostGIS 3.4 (`scripts/scratch-db.sh` applied `001`–`008` + seeds `001`–`006`):
    - Backend suite (15 classes): **115/115 pass**, `BUILD SUCCESS`.
    - Frontend `npm test`: **33/33 pass**; `tsc -b && vite build`: **exit 0**.

### 2.17 Geospatial Intelligence — Phase 6 Farm Digital Twin (`gis/twin/`, `DigitalTwinPanel.tsx`)
- **Unified Temporal Read-Model (Zero Schema or Flora Duplication):**
  - Synthesizes every operational & spatial domain at any historical `asOf` date strictly from existing tables: `zones`, `blocks`, `spatial_feature_versions` (`valid_during @> asOfEndTs`), `batches`/`crop_profiles` (`period @> asOfDate`), `water_balance_snapshots` (`is_latest_accepted = true`), `field_readings` (rainfall/`temp_max`/`et0`), `anomaly_alerts`, `hydraulic_nodes`/`hydraulic_edges` (via `HydraulicGraph`), `zone_terrain_stats` (joined on `coalesce(run.finished_at, stat.created_at) <= asOfEndTs`), `vegetation_index_results` (cloud-safe), and active `device_attachments`.
  - No new DB migration required; reuses `001`–`008` cleanly.
- **Pure Cross-Domain Insight Engine (`DigitalTwinAnalyzer.java`):**
  - Classifies each zone's condition band: `attention` (STRESS/CRITICAL or active alerts), `watch` (unconnected hydraulics, waterlogging-prone, or high/very_high runoff), `no_data` (no Flora snapshot & no valid satellite NDVI), or `optimal`.
  - Emits severity-sorted advisory insights: `WATER_DEFICIT_HOTSPOT`, `HYDRAULIC_COVERAGE_GAP`, `RUNOFF_IRRIGATION_RISK`, `WATERLOGGING_COMPOUND_RISK`, `CANOPY_CLOUD_BLIND` (informational only — never crop stress), and `IOT_COVERAGE_GAP`.
- **REST API (`GisDigitalTwinService`, `GisController`, `SpatialQueryDao`):**
  - `GET /farms/{farmId}/gis/digital-twin/state?asOf=YYYY-MM-DD`: unified zone state, KPIs, condition counts, and cross-domain insights.
  - `GET /farms/{farmId}/gis/digital-twin/timeline`: chronological event feed across geometry, crop, Flora, satellite, terrain, and alert domains (limit 60) plus selectable `availableDates`.
  - `GET /farms/{farmId}/gis/digital-twin/compare?dateA=YYYY-MM-DD&dateB=YYYY-MM-DD`: zone-by-zone historical deltas (geometry version change, area delta, crop stage shift, Flora closing mm delta, NDVI delta, alert delta).
  - All endpoints RBAC-gated (`FIELD_OPERATOR+`), tenant-isolated, and `ContractTest`-verified.
- **Frontend Panel & Condition Overlay (`frontend/src/components/map/`, `frontend/src/i18n/`):**
  - Extended `api.ts`, `client.ts`, `en.ts`/`id.ts` (100% EN/ID key parity), and `mapGeometry.ts` (`twinConditionColor`, `buildDigitalTwinChoroplethGeoJson`).
  - Added `DigitalTwinPanel.tsx` (3 tabs: `State` with `asOf` date picker + KPI pills + insights + unified zone table & Flora link, `Timeline` jumping `asOf` date on click, `Compare` delta table) with explicit advisory/missing-data disclaimer.
  - Wired `Digital twin` toggle button and mutually-exclusive `bumi-twin-choropleth` layer into `FarmMapView.tsx`.
  - A 4th `Benchmark` tab compares this farm with the other farms of the same organization (see §2.23).
- **Verification & Tests:**
  - Added `DigitalTwinAnalyzerTest.java` (2 unit tests covering all 6 insights + severity sort + condition bands), extended `GisApiTest.java` (`phase6DigitalTwin_endToEnd`), extended `mapGeometry.test.ts` and `MapPanels.test.tsx`.
  - Verified green against live PostGIS 3.4:
    - Backend suite (16 classes: `ContractTest`, `DigitalTwinAnalyzerTest`, `VegetationIndexCalculatorTest`, `TerrainAnalyzerTest`, `HydraulicGraphTest`, `GeoMathTest`, `ImportFileParserTest`, `KmlCodecTest`, `GeoPackageCodecTest`, `ShapefileCodecTest`, `GisSchemaTest`, `GisApiTest`, `ApiFlowTest`, `WaterBalanceGoldenTest`, `SeedSmokeTest`, `MapperSmokeTest`): **118/118 pass**, `BUILD SUCCESS` (after joining `zone_terrain_stats` with `spatial_processing_runs.finished_at` for accurate historical `asOf` lookup).
    - Frontend `npm test`: **35/35 pass**; `tsc -b && vite build`: **exit 0**.

### 2.18 H1 Foundation Hooks & Mobile Phase 1 Scaffold (`009_h1_foundation_hooks.sql`, `mobile/`)
> **Update:** the four-tab phone navigation was replaced (§2.44, §2.47). Offline PIN unlock is described in §2.53.

- **Scheduler Thread Pool (`application.yml`):** Increased `spring.task.scheduling.pool.size` from `3` to `6` to accommodate all 5 `@Scheduled` workers (`JobWorker`, `NightlyScheduler`, `AggregationService`, `TerrainWorker`, `SatelliteWorker`) plus headroom.
- **Database Migration & Dev Seed (`009_h1_foundation_hooks.sql`, `007_h1_foundation_seed.sql`):**
  - **Universal Plant Systems & Soilless/Hydroponics:** Extended `crop_profiles.category` CHECK constraint to cover `perennial_tree`, `annual_row`, `forage_grass`, `vegetable`, `fruit_orchard`, `berry_vine`, `herb_spice`, `hydroponic_leafy`, `hydroponic_fruiting`, `ornamental_nursery`, `other`. Added `growing_medium_profiles` & immutable `growing_medium_profile_versions` (`forbid_mutation()` trigger). Made `zones.soil_profile_version_id` nullable with `ck_zones_soil_or_soilless` CHECK allowing null only for `hydroponic`, `aeroponic`, `substrate`, `greenhouse_soilless`, `nursery_tray`, plus `growing_medium_profile_version_id` FK. Seeded `TOMATO_GARDEN`, `MANGO_ORCHARD`, `LETTUCE_NFT`, `NFT_SOLUTION`, and `COCO_COIR`.
  - **Extended GIS Spatial Taxonomy:** Extended `spatial_hierarchy_nodes.node_type` CHECK (`pasture`, `paddock`, `barn`, `pen`, `greenhouse`, `polyhouse`, `hydroponic_bay`, `nursery`, `processing_facility`) and `spatial_assets.asset_category` CHECK (`livestock_barn`, `milking_parlor`, `feedlot_pen`, `quarantine_pen`, `cold_room`, `silo`, `weighbridge`, `processing_plant`, `greenhouse_structure`, `nutrient_tank`).
  - **Tenant Module Feature Flags (`org_module_configs`):** Tracks 10 module keys per org (`crop_plantation`, `horticulture_hydroponics`, `livestock`, `water_iot`, `field_ops`, `inventory`, `health_biosecurity`, `ag_business` default `true`; `post_production` & `commerce_b2b` default `false`) via `trg_orgs_default_modules` + backfill.
  - **Org-Scoped Master Profiles:** Added nullable `organization_id` (`NULL` = global template) to `crop_profiles`, `soil_profiles`, `species_profiles`, `product_profiles`, and `calc_config_versions` with partial unique indexes (`ux_*_code_global`, `ux_*_code_org`) and updated SELECT RLS policies.
  - **RBAC Domain Scopes:** Added `farm_memberships.scopes text[]` (`all`, `crop`, `livestock`, `inventory`, `equipment`, `post_production`, `commerce`, default `['all']`) and SQL helper `auth_has_farm_scope(p_farm_id, p_scope)`.
  - **Shared Kernel Hooks:** Added `uom_definitions` (seeded standard units), `trace_lots`, append-only `trace_lot_edges`, append-only `internal_transfers` (crop↔livestock residue/manure/by-product/shared-resource ledger), `domain_events_outbox` (backend-only), and `api_idempotency_keys` (backend-only). **RLS enabled on all 9 new tables** with explicit policies (`domain_events_outbox` and `api_idempotency_keys` intentionally deny-all for PostgREST).
- **Backend Java Services & Mobile-Ready REST APIs:**
  - `StringArrayTypeHandler` (scoped outside global `config/` scan) bound to `FarmMembership.scopes`.
  - `FarmAccessGuard.effectiveScopes(userId, farmId)` and `requireScope(userId, farmId, minRole, scope)` (org `owner`/`manager` always hold `{"all"}`).
  - `ModuleConfigService` (`enabledModules`, `isEnabled`, `requireEnabled`) & `IdempotencyService` (optional SHA-256 request-hash dedup; replay on match, `409 Conflict` on payload mismatch).
  - `GET /api/v1/me/bootstrap` (`BootstrapDto` with userId, `defaultLocale` = `id` for `field_operator`, `serverTime`, farms with `role`, `scopes`, `enabledModules`).
  - `GET /api/v1/farms/{farmId}/alerts/{id}/transitions` (`AlertTransitionDto` audit timeline).
  - Optional `?updatedSince=` delta filter on `GET /farms/{farmId}/alerts` and `GET /farms/{farmId}/devices`.
  - Optional `Idempotency-Key` header wired on `POST /readings`, `/irrigation-events`, `/irrigation-plans`, and `/storage-baselines`.
  - Mandatory non-blank `reason` enforced on `POST /farms/{farmId}/alerts/{id}/resolve` when `X-Client-Platform: mobile` (`400 Bad Request`).
  - Weak SHA-256 `ETag`, `Cache-Control: private, max-age=60`, and `If-None-Match` → `304 Not Modified` on `GisController.tile` (`.mvt`).
  - **Tests:** `H1FoundationSchemaTest.java`, `H1MobileApiTest.java`, and domain-scope tests in `FarmAccessGuardTest.java`.
- **Flutter Mobile App — Phase 1 Foundation (`mobile/`):**
  - Flutter scaffold (`android`, `ios`) with `flutter_riverpod`, `go_router`, `dio`, `sqflite` (SQLite), `flutter_secure_storage`, `supabase_flutter`, `connectivity_plus`, `crypto`, `uuid`. The Material and Cupertino widgets now come from Flutter's `material_ui` and `cupertino_ui` packages, including in widget tests. The locked dependencies require Flutter >=3.47 and Dart >=3.14; Flutter 3.50.1 includes the required Dart version.
  - The app and widget tests share localization delegates from the new UI packages so built-in controls use the same English and Bahasa Indonesia locales as app messages generated from the ARB files.
  - **Bilingual EN/ID Localization:** `l10n.yaml`, `app_en.arb`, `app_id.arb` (100% key parity, zero hardcoded Dart UI copy; `field_operator` defaults to `id`).
  - **Local SQLite (`LocalDatabase`):** `sync_records` with mandatory sync metadata (`local_id`, `server_id`, `tenant_id`, `farm_id`, `record_type`, `payload_json`, `created_at`, `updated_at`, `sync_status`, `last_synced_at`, `conflict_status`, `conflict_detail`, `idempotency_key`, `retry_count`, `next_retry_at`, `last_error`), plus `cached_farms`, `cached_zones`, `cached_alerts`, `sync_cursors`, and `attachment_queue`.
  - **Offline Auth & Sync Safety:** `OfflineSessionManager` (salted SHA-256 shift PIN unlock within 12h grace window, max 24h; logout guard blocking silent discard of unsynced rows; clean wipe on confirmed logout). `SyncEngine` (mandatory JWT refresh gate pausing flush with `authRequired: true` if refresh fails; FIFO queue; exponential backoff `5s..900s`; per-entity conflict policies — zero blanket LWW).
  - **Outdoor UX & Workflow-First Shell:** 4-tab nav (`My Work`, `Tasks`, `Field Ops`, `Alerts`), persistent `SyncStatusPill`, farm switcher, EN/ID toggle, safe logout dialog, module/scope-filtered `FieldOpsLauncherScreen`, `TriStateNumberField` (distinguishes blank `null / missing` from explicit `0 / measured`), and role-aware `AlertsScreen` (`field_operator` view-only; `supervisor+` ack/resolve with mandatory reason).
  - **Mobile Verification:** `flutter analyze` **0 issues**; `flutter test` **9/9 pass** (`l10n_parity_test`, `local_database_test`, `sync_engine_test`, `offline_session_manager_test`, `tri_state_number_field_test`, `alerts_role_widget_test`).

### 2.19 H1 Security Hardening, Flyway & Complete Web EN/ID Localization
- **Flyway Migration Runner (`backend/pom.xml`, `application.yml`):** Added `org.flywaydb:flyway-core` and `flyway-database-postgresql` (versions managed by Spring Boot 3.3.5). Configured opt-in `spring.flyway` (`enabled: ${BUMI_FLYWAY_ENABLED:false}`) baselined at version `009` pointing directly at `filesystem:../supabase/migrations` (`sql-migration-prefix: ""`, `sql-migration-separator: "_"`) so Supabase CLI / `scratch-db.sh` continue working unchanged while standalone deployments can migrate via Flyway.
- **Defense-in-Depth DB `SET LOCAL` Tenant Context:**
  - Added `TenantContext` (`ThreadLocal<UUID>`), `TenantContextFilter` (`OncePerRequestFilter` registered after `BearerTokenAuthenticationFilter`), and `TenantAwareDataSourceConfig` (`BeanPostProcessor` wrapping `DataSource` to apply `set_config('request.jwt.claim.sub', ...)` + optional `bumi.security.db-rls-role` with `SET LOCAL ROLE` inside transactions and guaranteed reset on `Connection.close()` for HikariCP pool safety).
  - Extended `SecurityProperties` with optional `dbRlsRole` (backward-compatible 3-arg constructor preserved) and added `X-Client-Platform` to CORS allowed headers.
  - Added `H1HardeningTest.java` verifying Flyway discovery of all 9 migrations (`001`–`009`), `DataSource` proxy `auth.uid()` propagation + cleanup, Postgres RLS isolation under `authenticated`, and `MockMvc` filter cleanup.
- **Complete Web EN/ID Localization:** Localized all 6 remaining legacy web panels (`Login.tsx` w/ login language toggle, `ZoneList.tsx`, `AlertsPanel.tsx`, `DevicesPanel.tsx`, `DailyInputForm.tsx`, `TraceViewer.tsx` + defensive `flagsApplied ?? []` / `inputs ?? {}` guards) and remaining hardcoded strings in `App.tsx`. Added 94 matching EN/ID keys in `en.ts`/`id.ts` (compile-time parity enforced) and Bahasa Indonesia assertions in `DevicesPanel.test.tsx` and `TraceViewer.test.tsx`.

### 2.20 Mobile Phase 2 — Field Operations (`010_field_operations.sql`, `mobile/lib/features/work/`)
> **Update:** queued photos now show as thumbnails on the phone. Uploaded photos still cannot be viewed (the download endpoint is on an unmerged branch).

**Data**
- `work_orders` + `work_order_checklist_items`: status `assigned -> in_progress -> completed` (or `cancelled`), priority, due date, assignee, start/completion time and note.
- `field_report_templates`: append-only versions, global or per organization; fields are JSON (`text`, `number`, `boolean`, `choice`). `field_reports`: append-only, with optional GPS position and accuracy.
- `attachments`: metadata only; bytes on local disk under `bumi.attachments.dir` (default `data/attachments`). RLS is read-only for `authenticated`. Seed `008_field_operations_seed.sql`.

**API** (`/api/v1/farms/{farmId}`, module `field_ops`)
- `GET|POST /work-orders` (create: supervisor+), `POST /work-orders/{id}/begin`, `/complete`, `/checklist/{itemId}`. Operators act only on their own or unassigned orders.
- `GET|POST /report-templates` (publish: manager+), `GET|POST /field-reports` (answers validated against the template).
- Resumable upload: `POST /attachments/init` (idempotent on a client UUID, returns bytes received), `PUT /attachments/{id}/chunks?offset=` (256 KiB), `POST /attachments/{id}/complete` (size and SHA-256 check). JPEG/PNG up to 10 MB.
- State only moves forward; a repeated action is a no-op; a contradiction returns `409` with the reason. Device timestamps are kept, rejected if more than 5 minutes in the future. Required checklist items must be done before completion.

**Mobile**
- `My Work` (own open orders: overdue, then high priority, then due date), `Tasks`, work order screen (start, checklist, photo, note, complete, report a problem), report/inspection form built from the template.
- GPS is read only when the user taps the button. Photos are resized to 1600 px / quality 70, queued apart from data, and resumed by offset.
- The sync engine is wired to the network: flush on reconnect and after each action, order kept within one work order or report, refused changes listed with reason and discard.

**Limits:** no web UI for work orders or templates; no screen shows photos yet (the API does, §2.51); a photo is lost if Android kills the app while the camera is open; not tried on a physical device.
**Plan:** `docs/superpowers/plans/2026-12-23-mobile-phase2-field-ops.md`.

### 2.21 Dual-Track Homemade Fertilizer (`011_fertilizer_dual_track.sql`, `backend/.../fertilizer/`)
> **Update:** a web screen (§2.34) and sale dispatch (§2.38) now exist. Dispatch has no web button yet.

Backend and database only; there is no web or mobile screen yet. The migration is `011` because `002` was already taken.

- **Two tracks:** an internal circular loop (manure/residue -> fertilizer -> estate block) and an optional surplus sale track (B2B/retail). The internal loop needs module `inventory`; anything touching a customer also needs module `commerce_b2b` (off by default) and the `commerce` farm scope.
- **Batches and BOM:** a batch lists its inputs (`internal_manure`, `internal_residue`, `purchased_booster`) with quantity, cost and N/P/K %, plus output quantity, labor and inbound freight. Yield % is stored. $\text{Unit cost} = \dfrac{\text{inputs} + \text{labor} + \text{freight}}{\text{output}}$. The batch is also a `trace_lots` row, linked to source lots when given. Solid batches are in kg, liquid in L.
- **Lot states:** `CURING`, `QA_HOLD`, `INTERNAL_READY`, `SELLABLE`, `DEPLETED`, enforced in Java and by a database trigger, each change audited in `fertilizer_lot_transitions`. A batch becomes `DEPLETED` by itself when nothing is left.
- **QA release rules (`QaPolicy`, outside the calculation engine):** judged on the latest QA log. Solid: cured >= 21 days, temperature <= 40 C, moisture <= 50 %, C:N <= 25. Liquid: cured >= 14 days. Sale also needs a lab certificate, lab N-P-K and a future expiry date. **These thresholds are starting defaults; an agronomist must confirm them.** An optional weighed quantity on release posts curing loss and raises the unit cost.
- **Estimated vs lab NPK:** block nutrient credits (`fertilizer_nutrient_credits`, always `ESTIMATED`) come from the BOM; buyers only ever see lab values. The estimate assumes no nutrient is lost during curing, so nitrogen is likely overstated.
- **Internal transfer:** posts an append-only `internal_transfers` row ($\text{cost} = \text{quantity} \times \text{unit cost} + \text{freight}$) and the block's N/P/K credit. Safe to retry with `Idempotency-Key`.
- **Packaging:** SKUs (`bulk`, `tote`, `bag`) with bagging loss % and per-pack material/labor costs. Packing draws $\text{bulk} = \dfrac{\text{packs} \times \text{net}}{1 - \text{loss}}$, and gives a cost per pack. Packs stay traceable to their batch; availability is listed first-expiry-first.
- **Reservations:** bulk or packed holds. Stock held for a block cannot be taken by a sale, by packing or by another transfer (`409`). Customer holds need a `SELLABLE`, in-date batch. Holds can be released.
- **Stock ledger:** `fertilizer_stock_movements` is append-only; $\text{on hand} = \sum \text{movements}$. Historical calculation runs, harvest records and earlier ledger rows are not changed.
- **Security:** RLS is read-only for app users on every new table; customer holds are hidden without the `commerce` scope; all writes go through the API with role checks.
- **API (`/api/v1/farms/{farmId}/fertilizer`):** `batches`, `batches/{id}`, `batches/{id}/qa-logs`, `batches/{id}/disposition`, `internal-transfers`, `nutrient-credits`, `skus`, `packing-runs`, `reservations`, `reservations/{id}/release`, `commercial/availability`.
- **Tests:** `FertilizerApiTest` (DB-backed, 11 cases) and `FertilizerMathTest`.
- **Not done:** web/mobile UI, sale dispatch (packed or reserved stock never leaves), soil NPK balance that reads the credits.

### 2.22 Backend Hardening Follow-Ups from the F0/F1 Review (commit `1f4b08e`)
Small correctness and robustness fixes that were left over from the F0/F1 whole-branch review. No schema change.

- **Module version check (`RunService`, `ModuleRegistry`):**
  - Before a run row is created, `RunService` looks up the resolved config's `module_version` with `ModuleRegistry.find(key, version)`. A config that points at a version no module implements fails with `IllegalStateException("unregistered module version: water_balance@N")` and **no run row is written**. Replays of an existing idempotency key are unaffected.
  - `ModuleRegistry` refuses to start when two descriptors register the same `key@version`, so a duplicate registration can never silently shadow another.
  - `POST /runs` answers `409` and a calc job fails on its first attempt (see §2.44).
- **Immutable trace steps (`TraceStep`, `CalculationContext.step`):** a recorded Trace v2 step now keeps its own copies of `inputs` (ordered, null values allowed) and `flagsApplied`, so a caller changing its map or list afterwards cannot alter a step already in the trace. Null `inputs`/`flags` are treated as empty instead of throwing.
- **Devices (`DeviceService`):**
  - `list` is a single query (constant number of queries regardless of device count), returning the same fields as before: type code, `lastSeenAt` (`max(received_at)`), latest measured battery voltage, current attachment and target name. Tenant scoping is unchanged (`farm_id` filter plus the `(device_id, farm_id)` foreign key).
  - Current attachment = the row whose `valid_during` contains "now"; a planned future attachment is no longer reported as current. `attach` returns the row it just created.
  - `retire` closes at "now" every attachment that has started and is still open (open-ended, or ending later through a scheduled move) and sets not-yet-started attachments to an empty range. The target and creation time are kept for audit, but the planned start time of an emptied attachment is lost (Postgres normalises `[x, x)` to empty).
- **Ingest units (`IngestService`):** both the sent unit and the channel's unit are NFC-normalised before comparing (`java.text.Normalizer`), so composed vs decomposed Unicode spellings of the same unit are accepted. Only the comparison changes; the stored `unit` is the raw string.
- **Simulator CLI (`SimulatorMain`, `ScenarioLoader`, `CsvReplay`):** an unreadable `--replay` file and a malformed scenario path (`InvalidPathException`, including NUL characters) now print a clear message and exit `2`.
- **Fast test runs:** `SimulatorE2ETest` is tagged `@Tag("e2e")`. `mvn test -DexcludedGroups=e2e` skips it (it takes 2–5 min); the default `mvn test` still runs everything. No `pom.xml` change was needed.
- **Already done earlier and only re-confirmed:** farm location partial updates (`ZoneAttributeService.updateLocation` keeps omitted fields, requires latitude and longitude together, rejects an empty body) and the simulator `seq`/exit-code-3 documentation in `README.md`.
- **Tests:** `ModuleRegistryTest` (duplicate rejection), `ApiFlowTest.run_withUnregisteredModuleVersion_…` (no run row), `TraceV2Test` (copy, immutability, nulls), `DeviceApiTest` (future-dated attachments, retire, constant query count), `IngestUnitNormalizationTest`, `SimulatorMainTest` (exit `2` cases). Full backend suite on the branch: 318 run, 0 failures, 0 skipped.

### 2.23 Digital Twin — Same-Organization Benchmark (commits `1e76494`, `055751a`)
Compares one farm with the other farms of the same organization on the same date, using the existing twin state. No new table or migration.

- **API:** `GET /api/v1/farms/{farmId}/gis/digital-twin/benchmark?asOf=YYYY-MM-DD`.
  - Needs `FIELD_OPERATOR+` on `{farmId}`.
  - Compared farms = the farms the caller can access (`FarmAccessGuard.accessibleFarmsInSameOrganization`) that belong to the **same organization** as `{farmId}`. The organization comes from the caller's own access list, never from the request. Farms of another organization never appear. The service also checks every compared farm's organization itself and refuses (`403`) if any differs, so a future caller cannot leak across organizations.
  - When `asOf` is omitted it uses the same default as the `State` tab: the reference farm's latest twin event date, otherwise today (UTC). Every farm is evaluated at that one date for a like-for-like comparison.
  - **Cap:** at most **25 farms** per request: the reference farm first, then the others by farm code. The response carries `totalPeerFarms` and `truncated`.
- **Metrics per farm (pure class `gis/twin/DigitalTwinBenchmark.java`):**
  - `zones`; $\text{mappedAreaHa} = \dfrac{\sum \text{zone area}}{10000}$ (GIS area, else recorded area).
  - `attentionShare`, `watchShare`, `optimalShare`, `noDataShare`: each is $\dfrac{\text{zones in that condition band}}{\text{total zones}}$.
  - $\text{waterStressShare} = \dfrac{\text{zones in STRESS or CRITICAL}}{\text{zones with a known water status}}$.
  - `meanNdvi` = mean NDVI over zones with **valid** satellite data (same validity rule as the twin, now shared as `DigitalTwinAnalyzer.isValidSatellite`).
  - $\text{alertsPer100Ha} = \dfrac{\text{active alerts}}{\text{mapped area (ha)}} \times 100$.
  - $\text{hydraulicCoverage} = \dfrac{\text{hydraulically connected zones}}{\text{total zones}}$; $\text{floraCoverage} = \dfrac{\text{zones with a Flora snapshot}}{\text{total zones}}$.
  - **Missing stays missing:** a zero denominator or absent input gives `null`, never `0` or `NaN`.
  - Rounding: shares 4 decimals, hectares and per-100-ha 2 decimals, NDVI 3 decimals.
- **Medians and ranks:** each metric gets the organization **median** over non-null values and a **rank** per farm (1 = best, ties share a rank: 1, 1, 3). Lower is better for `attention`/`watch`/`noData`/`waterStress` shares and `alertsPer100Ha`; higher is better for `optimalShare`, `meanNdvi`, `hydraulicCoverage`, `floraCoverage`; `zones` and `mappedAreaHa` are informational and unranked. Null values get no rank.
- **Web UI (`DigitalTwinPanel.tsx` → `Benchmark` tab, `DigitalTwinBenchmarkTable.tsx`):** one row per farm with the reference farm highlighted, a medians row, each cell as `value (#rank)`. Shares and coverages show as percentages with 2 decimals (`25.00%`) so what is shown matches the precision used for ranking. Unknown values show `—`. A "Showing N of M farms" note appears when capped. Out-of-date responses (when the date changes quickly) are dropped. All strings are in both `en.ts` and `id.ts`.
- **Tests:** `DigitalTwinBenchmarkTest` (metric math, nulls, medians, competition ranks, cap), `GisApiTest` (owner sees all org farms, farm-scoped operator only their farms, another organization never, stranger/unknown farm `403`, cross-organization peers refused, cap), `ContractTest` pairs, `DigitalTwinBenchmark.test.tsx`.
- **Known limits:** each compared farm costs one full twin state computation (bounded by the 25-farm cap); shares are ranked on 4-decimal values.

### 2.24 Telemetry Late-Data Catch-Up Fix (commits `02a6b31`, `819aef5`)
Fixes a gap seen in a live simulator run: if the aggregation job closed an hour or day **before** its readings arrived (for example the backend starts, then a past week is backfilled), those periods stayed `missing` until the chunked catch-up reached "now" — hours with a long backlog.

- **Late-data pass runs first, every run:** before chunk catch-up, `AggregationService.runOnce` re-checks readings received since the `last_received_at` bookmark minus the 2-minute overlap, finds the closed hours and farm-local days they touch (only periods already processed, i.e. ending at or before `last_hour_end`; later periods are built by the normal chunks), and recomputes them with the usual rules (new revision only when values change; changed daily features enqueue `late_data` jobs).
- **Progress in slices (no stall):** readings are walked in `(received_at, id)` order, one bounded slice per transaction. After each committed slice the bookmark moves to that slice's end — but only while the slice end is at least 2 minutes older than the moment the pass started, so a still-committing ingest (30 s timeout) can never be skipped. Readings that share one `received_at` (one ingest batch) are never split across slices. Each run continues where the last one stopped, so a backlog larger than one run's 60 s budget converges over several runs instead of repeating the same work forever. Memory is bounded to one slice.
- **Failure isolation:** if the late pass fails, the error is logged, the bookmark stays at the last committed slice, and the normal chunk catch-up still runs.
- **No migration:** reuses `aggregation_state.last_received_at`.
- **Verified live:** with the backend started first and March 1–9 already closed with no readings, a 7-day simulator backfill (40 152 readings) was corrected to `measured` for zone `Z-CORN-01` and line `L-A` within about 1.5 minutes, while catch-up was still at March 15.
- **Tests (`AggregationTest`):** late readings for an already-closed period fixed on the next run while still catching up; null bookmark with existing history advances slice by slice and converges; a backlog bigger than one run's budget converges with no slice redone; one ingest batch larger than a slice is never split; a failing slice keeps earlier slices and chunks still run.
- **Known limits:** on a brand-new install the pass walks every reading once with nothing to recompute; there is no `(received_at, id)` index yet; the "latest 2 minutes" branch is checked by reasoning, not by a test.

### 2.25 F3 Telemetry Analytics (`020_telemetry_analytics.sql`, `engine/modules/telemetry/`, `TelemetryAnalyticsService`)
Three advisory calculation modules that turn raw sensor data into device-health and sensor-trust signals. They are the first modules to write the generic `calculation_results` table and the first that are not `water_balance`. Results and alerts show in the alert screens; device health also has its own web screen (§2.31).

- **`telemetry.health@1` (subject: device):**
  - Runs for the farm-local "today" every 15 minutes for each active device.
  - **Stale:** minutes since the device's last received reading. `TELEMETRY_STALE` when that exceeds the device type's `stale_after_min`, or when the device has never sent anything.
  - **Battery runway:** least-squares straight line through the device's hourly `battery_v` readings over the last 7 days (slope in V/day, rounded to 1 µV/day). $\text{Runway days} = \dfrac{V_{\text{latest}} - V_{\min}}{\text{discharge rate}}$ ($V_{\min}$ = type `v_min`), counted from now, clamped at 0 once below `v_min`. Only when the battery is actually draining (slope < 0) and there are at least 24 points; otherwise runway is `null` (charging, flat or too little data is never shown as a number). `BATTERY_SERVICE_DUE` when runway < 14 days.
  - Alerts go on the zone the device is attached to **right now**, keyed per device (`zone:code:device`), so two devices on one zone never close each other's alerts. An unattached device gets a stored result but no alert. When a device moves zone, its alerts follow it.
- **`telemetry.dewpoint@1` (subject: zone with an air temperature + humidity sensor):**
  - Per hour of the day: Magnus dew point $T_d = \dfrac{c \cdot \gamma}{b - \gamma}$, $\gamma = \ln\left(\dfrac{RH}{100}\right) + \dfrac{b \cdot T}{c + T}$, $b = 17.62$, $c = 243.12$ °C, from the hour's mean temperature and mean RH.
  - `CONDENSATION_RISK` when an hour's **minimum** air temperature $- \ T_d \le 1.0$ °C. No leaf/surface temperature sensor exists, so minimum air temperature stands in for surface temperature (may under-warn on clear cold nights).
  - Outputs: hourly Td series, smallest depression, number of risk hours, hours skipped for missing data.
  - Runs for "today" every 15 minutes (partial day) and once for yesterday after 01:00 farm time (full day). **A partial-day run can raise or update an alert but never close it** — only a full closed day can show the risk has passed.
- **`telemetry.residual@1` (subject: zone with a soil moisture probe):**
  - For each of the last 7 days: $\text{residual} = \overline{\theta}_{\text{day}} - S_{\text{close}}$, where $\overline{\theta}_{\text{day}}$ is the daily mean soil moisture (`measured` quality only) and $S_{\text{close}}$ is that day's latest accepted water-balance closing storage.
  - Needs at least 5 paired days, else `incomplete` with no verdict.
  - `SENSOR_BIAS_SUSPECT` when $|\overline{r}| > 15$ mm **and** the bias is persistent: $|\overline{r}| > 3 \times \dfrac{s}{\sqrt{n}}$ ($\overline{r}$ = mean residual, $s$ = standard deviation). A noisy but unbiased sensor is not flagged.
  - Declared as depending on `water_balance`, so a water-balance recalculation (late data, edits) re-runs it. Zones without a soil probe are skipped and record nothing.
- **Stored results:** every run writes a `calculation_runs` row (subject device or zone, farm-local date, idempotency key, supersedes chain) and one `calculation_results` row with outputs, flags, completeness and a Trace v2 trace. Input provenance is kept in `outputs.provenance`. The database keeps exactly one latest accepted result per module/subject/period.
- **Alert safety rules:**
  - A telemetry run only touches its own module's alerts, for its own subject, and only codes it actually evaluated (e.g. a run that skipped the battery fit cannot close a battery alert).
  - A run for an older day never updates, closes, re-opens or duplicates an alert last seen on a newer day, and does not override a code already decided by a newer fully closed day. Re-runs keep acknowledgements (the occurrence count goes up instead of a new alert opening).
  - Water-balance runs were changed to only supersede and auto-resolve `water_balance` runs/alerts, so they can no longer close telemetry alerts (and vice versa). Shared alert-writing code moved to `AlertPlanApplier`.
- **Scheduling (`TelemetryAnalyticsScheduler`, every 15 min, off when `bumi.jobs.enabled=false`):** enqueues health for active devices (today), dewpoint for zones with temp + RH sensors attached now (today), and after 01:00 farm time the closed-day dewpoint and residual jobs for yesterday — once per zone and day, counting only jobs queued after that day ended. New job reason `scheduled`. `JobWorker` now dispatches by module key (`water_balance` → `RunService`, `telemetry.*` → `TelemetryAnalyticsService`).
- **Config (migration `020`):** `telemetry.health` (`battery_window_days` 7, `battery_min_points` 24, `battery_service_days` 14), `telemetry.dewpoint` (`magnus_b`, `magnus_c`, `condensation_margin_c` 1.0, `min_valid_hours` 1), `telemetry.residual` (`window_days` 7, `min_days` 5, `bias_mm` 15, `persistence_k` 3). **Placeholder defaults — need agronomy / hardware review.** `stale_after_min` and `v_min` come from the device type. The migration is numbered `020` to leave room for the in-flight H2 migrations.
- **Tests:** `TelemetryModulesGoldenTest` (22: Magnus reference 20 °C / 50 % → Td ≈ 9.26 °C, risk margin, discharge fit and runway, charging/flat/too-few points → no runway, bias vs noise, < 5 days incomplete, no NaN/Infinity), `TelemetryAnalyticsServiceTest` (20 DB tests: stale raised then auto-resolved, battery due, unattached device, two devices per zone, device moved/detached, dewpoint and residual end-to-end, older-vs-newer day in both orders, partial day never resolves, acknowledgement kept on re-run, water/telemetry isolation both ways, JobWorker dispatch, scheduler exact job counts). Full backend suite (excluding e2e): **368 run, 0 failures**.
- **Known limits:** health and today's dewpoint re-run every 15 minutes, about 96 stored rows per device/zone per day (no retention yet); `ConfigResolver` ignores organization-specific configs (pre-existing, affects water balance too); whole-hour UTC offsets assumed for farm-local day bounds.

### 2.26 Mobile Phase 3 — Core Agricultural Operations (`019_core_operations.sql`, `mobile/lib/features/ops/`)
**Data**
- Append-only `crop_observations` (EC, pH, dissolved oxygen, water temperature, pest/disease, severity), `harvest_reports` (kg, t, bunch, crate, piece; grade) and `livestock_events`.
- `livestock_pens` (with quarantine pens), `animal_groups` ($\text{head count} = \text{initial} + \text{births} - \text{deaths} - \text{live output}$), `quarantine_holds`. Seed `009_core_operations_seed.sql`.

**API** (`/api/v1/farms/{farmId}`; scopes `crop` / `livestock` and matching tenant modules)
- `POST /crop-observations`, `/harvest-reports`; `GET /irrigation-lines`.
- `GET|POST /pens`, `/animal-groups` (create: supervisor+); `POST /animal-groups/{id}/events` (feeding, weighing, health, treatment, vaccination, birth, mortality, movement, output); `POST .../quarantine` and `.../quarantine/release` (supervisor+).
- `409` with reason: milk/egg/live output during a withdrawal period or quarantine, moving a quarantined group out of quarantine pens, head count below zero. Holds are judged by the time the event happened. Events are idempotent on a client UUID.
- Irrigation plans (supervisor+) and actual irrigation events stay separate endpoints and screens.

**Mobile**
- One field-driven form for: daily reading, actual irrigation, irrigation plan, scouting, harvest, feeding, weighing, health/treatment/vaccination, output, birth/death, movement. All queued offline.
- Blank numbers stay missing, never `0`. Held herds show a warning. A refused treatment, movement, birth or death holds that herd's later records; a refused output or crop record does not.
- Saving a daily reading replaces the zone's entry for that day (form says so).

**Limits:** no individual animal registry; no crop pre-harvest interval lock; quarantine is API-only; a treatment synced after an accepted output does not flag that output; not tried on a physical device.
**Plan:** `docs/superpowers/plans/2026-12-23-mobile-phase3-core-ops.md`.

### 2.27 Mobile Phase 4 (part 1) — Equipment & Facilities (`021_equipment_operations.sql`)
**Data and API**
- `equipment` (tractor, vehicle, pump, generator, implement, facility, other) and append-only `equipment_logs`. Seed `010_equipment_seed.sql`.
- `GET /equipment`, `POST /equipment` (supervisor+), `GET|POST /equipment/{id}/logs`. Module `field_ops`, scope `equipment`. Records only; nothing commands a machine.
- Log types: engine hours, fuel, maintenance, breakdown, repair. Current hours and status (operational / under repair / retired) are derived. A reading that does not fit between earlier and later ones returns `409`. A breakdown stays open until a repair says "back in service". Facilities take no hours or fuel.

**Mobile**
- Offline equipment list searchable by code, name or place; four actions on the shared Phase 3 form.

**Limits:** no log history view on mobile (API exists); no web UI to register or retire equipment (API in §2.51).
**Plan:** `docs/superpowers/plans/2026-12-23-mobile-phase4-equipment.md`.

### 2.28 Mobile Phase 5 (part 1) — Offline Map, QR Labels & Conflict Compare (`mobile/lib/features/map/`, `scan/`)
> **Update:** labels can be printed from the web (§2.32) and the phone map has online basemaps (§2.44).

**Offline farm map (Field Ops > Farm Map)**
- `maplibre_gl` draws the farm's current GeoJSON (`GET /farms/{farmId}/gis/features`), cached in SQLite on every sync. No base tiles and no tile server, so it works with no connection.
- Farm, block, zone and asset shapes are coloured by type; the view fits the data; tapping a shape shows name, code and area; `My location` reads GPS only on tap.

**QR labels (Field Ops > Scan QR Label)**
- `mobile_scanner` reads `bumi://v1/{type}/{id}` with type `work_order`, `equipment`, `group` or `zone`. Any other content is rejected and never opened.
- A work order opens directly; equipment, herd or zone offer their actions with the record pre-filled. Only records cached for the active farm and inside the user's scope are offered.

**Conflict compare (Sync sheet > tap a refused change)**
- Shows the values the user sent (names instead of ids, translated) next to what the server holds now (work order status; herd head count, quarantine, withdrawal; equipment hour meter). Discard stays a separate, explicit action.

**Limits:** no basemap imagery; no way to print labels yet; herd/equipment/zone compare uses the last download; map and camera not tried on a physical device.

### 2.29 H2 / D6 Resource & Inventory Intelligence (`012_inventory_ledger.sql`, `backend/.../inventory/`)
> **Update:** web (§2.33) and phone (§2.35) screens exist, and consumer references are checked (§2.43).

First slice of the H2 domain set. Covers the generic stock of feed, seed, crop protection, veterinary, fuel, spare parts, packaging and other items. Fertilizer keeps its own batch ledger from `011`; this module does not replace it.
- **Data:** `inv_warehouses` and `inv_bins` belong to one farm. `inv_items` is the organization-wide catalog (category check, `uom_code` FK to `uom_definitions`). `inv_lots` is per farm and item, with an optional `expires_on`. `inv_ledger` is the append-only stock ledger: one signed row per lot and bin, with check constraints per movement type (receipt and transfer-in positive, issue and transfer-out negative, adjustment needs a reason). `inv_reservations` fixes its quantity at creation; only `fulfilled_quantity` and `status` move, forward only (`active` to `fulfilled` or `released`).
- **Immutability:** ledger, warehouse, bin, item and lot rows use the `forbid_mutation` trigger. Expiry of an existing lot cannot change; a receipt with a different expiry gets `409`.
- **On hand and availability:** $\text{on hand} = \sum \text{ledger}$. Lots with `expires_on` before today are *expired*: they are counted separately and never issued or promised. $\text{Available} = \text{usable on hand} - \text{remaining quantity of active holds}$.
- **FEFO (`FefoAllocator`, pure logic):** earliest expiry first, lots without expiry last, then lot and bin id for a stable order. Stock can be split across bins. Expired lots are skipped.
- **Reservations hold stock:** a hold can only be drawn by its own reservation. Other consumers see the stock as taken. Issuing against a reservation fulfils it; the status becomes `fulfilled` when the full quantity is drawn.
- **Concurrency:** every stock-changing call locks the item row (`select ... for update`), so two issues of one item run one after another.
- **API (`/api/v1/farms/{farmId}/inventory`):** catalog (`warehouses`, `bins`, `items`), movements (`receipts`, `issues`, `transfers`, `adjustments`), holds (`reservations`, `reservations/{id}/release`), reads (`stock`, `items/{itemId}/lots`, `reservations`). Reads need `field_operator`. Catalog, receipts, adjustments and holds need `supervisor`. Issues and transfers need `field_operator`. Every write needs the `inventory` scope, and the `inventory` module must be enabled for the organization.
- **Reference fields:** issues and holds carry `reference_type` (`work_order`, `zone`, `herd`) and `reference_id`. The ids are stored but not yet checked against those tables.
- **Tests:** `FefoAllocatorTest` (5 pure unit tests, always run). `InventoryApiTest` (6 DB-backed tests, env-gated like the fertilizer suite): FEFO order, over-issue refused, reservation holds stock from others, release gives stock back, expiry lock, transfer and negative-adjustment guard. Verified on a fresh scratch DB with all migrations applied.
- **Not done:** procurement intake / goods receipt note (GRN), costing and valuation, automatic consumption from work orders (only the reference fields exist), checking reference ids, web and mobile screens, cycle counting, and linking to fertilizer stock.
- **Plan / context:** `about_project.md` section 4 (H2 to H6 roadmap). D6 is the root dependency for D3, D5, D8 and D9.

### 2.30 H2 / D3 Livestock Intelligence (`022_livestock.sql`, `backend/.../livestock/`)
Individual animals, head changes, weighing and ADG/FCR, rations, feeding, breeding and grazing. Backend and database only.
- **One herd registry and one ledger:** herds are the `animal_groups` of §2.26, created and listed through `/animal-groups`. Every head change, weighing and feeding is a `livestock_events` row, so the mobile app and the livestock API see the same head count.
- **Head count:** `initial_head` plus every event. The sign of each event is defined once, in the SQL function `livestock_head_delta`. New event types: `purchase`, `sale`, `cull`, `adjustment` (signed, needs a reason), `transfer_in`, `transfer_out`. A death is stored as `mortality`.
- **Head count rules (both APIs):** never negative on any day, and never below the number of registered active animals. So on a fully tagged herd a death or live-animal sale must name the animal (see below), otherwise it is refused with `409`.
- **Mobile animal picking:** the app downloads the tagged animals with the herds, so it works offline. On a death or a live-animal sale the crew can pick a tag; the head count is then fixed at 1 and the animal becomes `dead` or `sold`. "Not a tagged animal" keeps the old count-only report. Animals already named in a report waiting to sync are not offered again. The server refuses an animal that is in another herd or already gone, and it shows in the conflict list with its tag (EN and ID).
- **Quarantine and withdrawal:** sales are refused under a quarantine hold or a treatment withdrawal period. Moving heads out of such a herd is refused too, so a lock cannot be avoided by moving animals to a clean herd. Culling is refused during a withdrawal period but allowed under quarantine (disease control). A backdated event is refused if a lock overlaps any part of that day.
- **Dates:** the day of an event is the farm's calendar day (`farms.timezone`), for both APIs.
- **Animal registry (`lvs_animals`):** ear tag (unique per farm), optional RFID (unique per organization), sex, birth date, dam and sire. Only the current herd and status (`active`, `sold`, `dead`, `culled`) can change. Registering identifies a head already counted.
- **Movements:** heads or one named animal move between herds of the same species as a paired `transfer_out` / `transfer_in`. This differs from the mobile `movement` event, which moves a whole herd to another pen.
- **Breeding and calving:** matings (natural or AI) store an expected due date from species gestation (cattle 283, buffalo 310, goat 150, sheep 147, pig 114 days). A birth adds the live born to the dam's herd and registers tagged offspring with lineage.
- **Weighing, ADG and FCR:** stored as average kg per head, like the mobile weighing form, so both sources count. Mobile weighings carry no sample size: on a day that has sized samples only those are used. ADG compares the first and last weighing days; $FCR = \dfrac{\text{feed (kg)}}{\text{gain per head} \times \text{mean head count of those days}}$, and is an estimate.
- **Rations and feeding:** ration plans give kg per head per day per feed item and the herd's daily need. A feeding through this API also draws the quantity from D6 inventory (FEFO) in the same transaction and needs a mass unit. Mobile feedings in kg count toward FCR but do not draw stock. The same feed logged in both places counts twice; record it once.
- **Grazing rotation:** enter and exit a paddock (`blocks`), one at a time per herd. Pens (§2.26) are housing.
- **Aquaculture:** `fish` herds are refused unless `bumi.livestock.aquaculture-enabled=true` (default off), on both APIs.
- **Safety of retries:** head events, movements, births, weighings and feedings accept an `Idempotency-Key` header.
- **API (`/api/v1/farms/{farmId}/livestock`):** `animals`, `head-events`, `movements`, `matings`, `births`, `weighings`, `rations`, `feedings`, `grazing` (and `grazing/{id}/exit`), `groups/{groupId}/ration`, `groups/{groupId}/performance`. Reads need `field_operator`; writes need the `livestock` scope and module; feeding also needs `inventory`. Registry, rations, matings and purchase/sale/cull/adjustment need `supervisor`.
- **Tests:** `LivestockMathTest` (pure) and `LivestockApiTest` (DB-backed), including shared head count between both APIs and the quarantine and withdrawal locks.
- **Changed from the first D3 design:** species are those of §2.26 (chickens, ducks and quail are `poultry`; no shrimp) and herds have no purpose field. A local database that ran the old `013` migration must be rebuilt.
- **Not done:** web and mobile screens for these features, herd purpose (meat, dairy, ...), vet records (D8), milk/egg/wool output lots (D4), and grazing capacity rules.

### 2.31 Device Health Screen (web, `DeviceHealthService`, `DevicesPanel.tsx`)
The web Devices page now shows what the F3 health calculation (§2.25) finds, so a manager can see which devices need attention without waiting for an alert.

- **API:** `GET /api/v1/farms/{farmId}/devices/health` (`field_operator+`, farm-scoped). Returns every non-retired device with its attachment, last seen, last battery voltage, health status and the last 7 days of battery readings (hourly average of measured `battery_v`). The number of queries does not grow with the number of devices, and only the latest health result per device is read.
- **Columns:** serial, type, attached to, last seen, battery volts, days left, a 7-day battery line and status badges (needs battery service, gone quiet, simulated).
- **Order:** needs battery service first, then gone quiet, then fewest days left; unknown days last; ties by serial.
- **"Gone quiet" is worked out on every page load** from last seen and the device type's `stale_after_min`, so it stays correct even if the background health job stops.
- **Days left is only shown when checked within the last hour.** Older results show "—" with a "not checked since" note; an existing "needs battery service" badge stays. Unknown values are never shown as 0.
- One farm failing to load does not blank the other farms; each shows its own loading and error state. All text is in English and Bahasa Indonesia.
- **Known limits:** not yet checked in a real browser; no mobile version; after a long silence a new result can drop the service badge (the gone-quiet badge still shows).

### 2.32 Web QR Label Printing (`frontend/src/components/LabelsPanel.tsx`)
- **Where:** web app > `Labels` tab, EN/ID. Pick a farm and a kind (zone, animal group, equipment, work order), untick what is not needed, print.
- **Content:** each label carries a QR with `bumi://v1/{type}/{id}` (the format the mobile scanner accepts), the name, the code and the kind, 50 mm wide. Page header and controls are hidden in print.
- **Rules:** retired equipment and completed or cancelled work orders get no label. Data comes from the existing APIs, so module and scope access rules apply.
- **Library:** `qrcode-generator` (in-browser; nothing is sent to any outside service).
- **Limits:** no pen labels (the scanner has no pen type); one fixed label size.

### 2.33 Web Inventory Page (`frontend/src/components/InventoryPanel.tsx`)
- **Where:** web app > `Inventory` tab, EN/ID, per farm.
- **Stock table:** on hand, expired (highlighted), held and available per item; click an item to see its lots and expiry dates.
- **Actions:** receive, issue, hold, move between bins, correct (reason required, may be negative), and create item, warehouse or bin. Issue and hold are tied to a work order, zone or animal group picked from a list.
- **Roles:** operators see only issue and move; supervisors and above see everything. The server enforces module, scope and role; most refusals show only a short status such as `Conflict` (§2.43).
- **Input rules:** a blank quantity is never sent as `0`; save stays disabled until required fields are filled and while saving.
- **Holds:** active holds are listed with a release button.
- **Limits:** no movement history view, no stock per bin, no CSV export. Stock movements and holds carry an idempotency key (§2.43); creating an item, warehouse or bin does not.

### 2.34 Web Field Setup, Device Management & Fertilizer Pages (`SetupPanel.tsx`, `DeviceAdmin.tsx`, `FertilizerPanel.tsx`, `ApiForm.tsx`)
> **Update:** pumps can be listed and used when attaching a device, and seven attachment target types are offered. The sidebar shows every page to every role; only the actions inside are limited by role.

Web forms for backend APIs that until now could only be called directly. No backend change. All text is in English and Bahasa Indonesia. A button or tab is shown only when the person's farm role allows it; the server still checks every request.

**Field setup tab**
- **Irrigation done** (field operator+): zone, irrigation line of that zone, date, duration, optional volume, source and quality.
- **Irrigation plan** (supervisor+): zone, optional line, plan date, planned depth in mm, note. A plan never counts as water applied.
- **Soil water baseline** (supervisor+): zone, date, stored water in mm, source and quality.
- **Zone attributes** (manager+): effective date, exposure index, crop cover 0 to 1, notes. The saved versions of the chosen zone are listed under the form.
- **Farm location** (manager+): shows the current values; latitude and longitude must be given together; empty fields are left unchanged.

**Devices tab (manager+)**
- **Register:** serial, name, type (weather station, soil probe, flow meter), simulated flag.
- **API key:** shown once after registering or rotating, with Copy, and stays until the person confirms they saved it.
- **Attach / move:** to a zone or an irrigation line, with optional meter role and start time.
- **New key** and **Retire** each ask for confirmation first.

**Fertilizer tab**
- **Batch board:** state, stock on hand, held for farm and for sale, available, unit cost, yield, estimated NPK, expiry.
- **Actions:** new batch with ingredient lines; quality check; release or hold (manager, only the moves the current state allows); send to a block; new pack type with cost items (manager); packing; reserve for a block, business buyer or retail; release a hold.
- **Also shown:** stock available for sale (hidden when the organization or role has no commerce access) and nutrient credits per block.

**Shared behaviour**
- A required number left empty is never sent as 0; Save stays disabled until the form is complete and in range.
- Irrigation, baseline and block transfer writes send an idempotency key, so saving the same, unedited entry again after a lost reply does not post twice. The other writes have no key on the server.
- **Tests:** `SetupPanel.test.tsx`, `DeviceAdmin.test.tsx`, `FertilizerPanel.test.tsx` cover form rules and render each fertilizer form in both languages. None of these pages has been tried in a real browser against a running server.

**Known limits, each needs a backend change**
- No list of SKUs: a new pack type can be picked only until the page is reloaded, or later once it has packed stock for sale.
- No list of reservations: only holds made since the page was opened can be released or used for a transfer.
- No list of blocks: only blocks drawn on the map can be chosen.
- No list of pumps: devices cannot be attached to a pump from the web.
- No list of quality checks or trace lots: past checks are not shown, and a batch ingredient cannot be linked to a source lot.

### 2.35 Mobile Phase 4 (part 2) — Stock Lookup & Usage (`mobile/lib/features/stock/`)
Field crews see warehouse stock offline and record what they used. Mobile only; it uses the inventory API of §2.29.
- **Stock lookup:** balance per item (available, on hand, expired) as last downloaded, searchable by code or name. Shown when the farm has the `inventory` module.
- **Usage:** pick an item, a quantity and what it was used for (work order, zone or herd). Requires the `inventory` scope. A warning shows when the quantity exceeds the last known available stock; the server decides.
- **No local balance:** the cached balance is never changed. Usage still in the queue is shown separately as "Waiting to send".
- **Never sent twice:** the app was written before the server could de-duplicate (§2.43), so it checks the server is reachable, holds the record for review before sending, and resends only when the server certainly did nothing. A lost or server-error answer stays in the sync sheet until the user checks the balance and discards it.
- **Refusals:** appear in the sync sheet and the side-by-side compare, but without the server's reason (§2.43).
- **Languages:** English and Bahasa Indonesia (`stock*` keys in the `.arb` files).
- **Not checked:** on a real device or against a running server.

### 2.36 Brand Logo on Web & Mobile (`assets/logo/logo.png`)
The one source image is `assets/logo/logo.png` (emblem plus "BUMI AGROPASTURA" lettering). Smaller copies were generated from it for each use; if the source changes, they must be regenerated.
- **Web sign-in:** full logo above the form. It replaces the text heading, and is read by screen readers as the app name.
- **Web header:** the emblem, on a white circle so the dark green stays visible, next to the app name.
- **Web browser tab & home screen:** `favicon.png` and `apple-touch-icon.png` in `frontend/public/`.
- **Mobile sign-in:** full logo in place of the tractor icon and app title (`mobile/assets/logo.png`).
- **Mobile app icon:** the emblem on white, all Android densities and iOS sizes.
- **Mobile start screen:** full logo centred on white (Android launch background and iOS launch image), white in dark mode too.
- **Checked:** web tests and build, Flutter analyze and tests, web sign-in and header viewed in a browser. **Not** tried on a phone or emulator. Android has no adaptive icon, so newer launchers may show the icon inside a shape with a margin.

### 2.37 Alert History Popup (web, `AlertHistory.tsx`, `AlertsPanel.tsx`)
Each row of a zone's Alerts table has a **History** button that opens a popup with the alert's audit trail, so a supervisor can see who acknowledged or resolved it, when and why.
- **Content:** oldest first. Each entry shows the old and new status, the local date and time, the actor and the reason (when the server recorded one; reason text is shown as stored, not translated).
- **Actor:** the API returns only a user id, so the popup shows `You`, `System` (no user id) or `User <first 8 characters of the id>`. Real names need a backend change.
- **States:** loading, empty and error. Close with the button or Escape.
- **Languages:** English and Bahasa Indonesia (`alerts.history*` and `alerts.actor*` keys).
- **Data:** existing `GET /api/v1/farms/{farmId}/alerts/{id}/transitions`; no backend change.

### 2.38 Fertilizer Sale Dispatch and Expiry Alerts (`030`, `031`, `backend/.../fertilizer/`)
Ships sold fertilizer and warns before stock goes past its shelf life. Backend and database only.

**Sale dispatch**
- **What it does:** ships a customer (`b2b` or `retail`) hold, all at once or in parts, in bulk or in packs. Block holds are moved with internal transfers, not sold.
- **API:** `POST /api/v1/farms/{farmId}/fertilizer/reservations/{id}/dispatch` (`supervisor+`, `commerce` scope, `commerce_b2b` module) with `dispatchDate`, `unitPrice` (per bulk unit or per pack), optional `quantity` or `packs` (omit to ship what is left), optional `freightCost` and `documentRef`. `GET .../fertilizer/dispatches` lists the latest 500.
- **Recorded:** revenue, cost of goods (batch unit cost, or average pack cost), freight and currency in `fertilizer_dispatches`, which is append-only. Freight left out takes this shipment's share of the freight quoted on the hold.
- **Stock:** a `sale_out` movement is posted. The hold becomes `fulfilled` when fully shipped, and the batch `DEPLETED` when neither bulk nor packs are left. Held packs now count only what is not yet shipped.
- **Refused:** a batch that is not `SELLABLE` (for example on QA hold) or past its shelf life, more than is left on the hold, or a released or fulfilled hold. Retries with the same `Idempotency-Key` post once.

**Expiry alerts**
- **What it does:** raises a `FERTILIZER_EXPIRY` alert for a batch that still has stock and whose latest QA log expiry is 30 days away or less (`bumi.fertilizer.expiry-warning-days`). `WARNING` first, `CRITICAL` in the last 7 days and after expiry.
- **How:** an hourly job (off with `bumi.jobs.enabled=false`) uses the shared alert lifecycle: one live alert per batch, no repeat count inflation within a day, an acknowledged alert reopens when it escalates, and it resolves when the stock is gone or the date moves out.
- **Farm-level alerts:** batches have no zone, so `031` lets `anomaly_alerts.zone_id` be empty. They are returned by `GET /farms/{farmId}/alerts`. The mobile app's `AlertItem.zoneId` is optional, so it lists them like any other alert. On the web, the `farmId` the client adds for the cross-farm action queue lives in `QueueAlert`, so `Alert` stays equal to the backend DTO (`ContractTest`).
- **Tests:** dispatch and expiry cases in `FertilizerApiTest`.
- **Not done:** web screens for dispatch. The web action queue lists these under the farm's name; there is no screen to open from them. Alert wording: §2.55.



### 2.39 Mobile UI Revamp (`mobile/lib/core/theme/`, `mobile/lib/core/widgets/`)
> **Update:** partly replaced by §2.44, for example Field Ops is no longer a bottom tab.

The field app shares the web visual system. Design: `docs/superpowers/specs/2026-12-24-mobile-ui-revamp-design.md`.

- **One colour file.** `core/theme/app_colors.dart` holds every hex code, the same values as the web; `test/theme_test.dart` fails if a colour appears elsewhere.
- **One theme.** `core/theme/app_theme.dart`: bundled Inter font, white 20 dp cards, pill buttons at least 52 dp high, rounded inputs, sheets and dialogs.
- **Shared widgets.** Cards, status chips (colour plus word), headings, list rows, action tiles, number card, buttons with a bottom action bar, empty/error/loading states, sheets and dialogs. Screens are built only from these.
- **Floating bottom bar and sync pill.** The bar shows the name of the selected tab only (others stay readable by screen readers and on long press); the sync pill keeps its five states as tinted chips.
- **Frame.** Dark green top bar (farm selector, sync pill, scan button, menu with language and sign out) over the floating bottom bar.
- **Home.** Photo header running under the top bar with the date, title and role; one card with queued, conflicts, open alerts and zones, each with an icon; then my work and active alerts (severity, message, code) with "See all". The Field Ops shortcut button is gone (the tab does it).
- **Sign-in.** Full-screen farm photo with the logo and the headline "Crops, herds, and field proof — in one place.", form in a rounded panel; PIN unlock uses the same components.
- **Work.** Task cards show status, overdue and priority as worded chips; checklist in one card; start, complete and save sit in a bottom bar above the keyboard.
- **Field Ops.** Tiles two to a row (one with large text) under the same module, scope and role gates; entry forms use shared cards and a bottom Save bar. The measured-value field no longer overflows on a narrow screen.
- **Alerts and sync.** Severity as a coloured chip with its word, shared dialogs for acknowledge, resolve and record comparison, same supervisor-only rule.
- **Stock and equipment.** Expired and waiting-to-send quantities and equipment status are chips; consumption saves from a bottom bar. The old outdoor button is gone.
- **Map and scan.** Full-screen map with layer colours from the colour file, round location button and area sheet; scanner with a viewfinder frame.
- **Photos.** Bundled photos (`mobile/assets/photos/`, see CREDITS.md) for sign-in, Home and the Field Ops section banners; placeholders until the farm has its own. The crop section banner shows the corn seedlings, or the vegetable beds on a farm without the plantation module (horticulture only). The livestock section banner shows the Holstein barn. The resource section keeps the paddy fields.
- **Photo library.** Six farm photos sit in `assets/images/` at the repo root, ready for the web and phone apps: `cattle-jersey-feeding.jpg` and `cattle-holstein-feeding.jpg` (dairy barns), `poultry-chickens.jpg`, `corn-seedlings.jpg`, `vegetable-beds.jpg` and `soil-in-hands.jpg`. Each is a JPEG with a long edge of 1920 px (300-800 KB). `assets/images/CREDITS.md` records photographer and Unsplash id (Unsplash License). Photos of things the app does not cover (horse, vineyards) or of cool-climate Western farms were left out. Where they are shown: see §2.56.

### 2.40 Water Balance v2 (`water_balance@2`, `032`, `WaterBalanceV2Module`)
The daily water calculation of the scientific layer (F2). Dates from **2027-01-01** run version 2; earlier dates keep version 1 unchanged.
- **Crop water use:** FAO-56 dual crop coefficient. Plant transpiration (`Kcb`) and soil surface evaporation (`Ke`, with surface depletion carried from the day before) are worked out separately. A heat multiplier applies to transpiration only. Stress (`Ks`) lowers use on dry soil.
- **Weather:** uses entered ET0, else Hargreaves from min/max temperature and farm latitude (without counting heat twice). Canopy interception reduces effective rain.
- **Irrigation:** zone meter first, then logged events. A broken meter leaves the day incomplete instead of recording zero water. A zone running alone on a shared line gets the full line flow; zones running together split it by their share among those running. Without a start time the full flow counts only if no other zone used the line that day, else the fixed share.
- **Output:** tomorrow's recommended irrigation as millimetres and minutes per line, leaching requirement for salty water, and a comparison with the soil moisture sensor.
- **Alerts:** `LOW_MOISTURE_WARN`, `CRITICAL_DEFICIT`, `SATURATION_RISK`, `SUSPECT_CLOG_OR_LEAK`, `MOISTURE_DROP_ANOMALY`, `ET0_HARGREAVES`, `KE_SINGLE_KC_FALLBACK`. Old version 1 alerts of a zone close on its first version 2 run.
- **Missing inputs:** nothing is filled with zero. Without canopy cover (`f_cover`) or line wetted fraction (`f_w`) the module falls back to single Kc and marks the result `estimated`.
- **API:** new fields `T_min`, RH and forecast ET0 on field readings; `POST /farms/{id}/irrigation-line-attributes`, `GET /farms/{id}/irrigation-lines/{lineId}/attributes`.
- **Clients:** web and phone show F2 alert labels in English and Bahasa Indonesia. They can enter minimum temperature, mean relative humidity and next-day forecast ET0 (§2.62). Crop, soil and threshold values in `032` remain placeholders pending agronomist review.

### 2.41 Salinity and Hydraulics Checks (`033`-`035`, `flora.salinity@1`, `hydraulics.line@1`, `hydraulics.capacity@1`)
> **Verified:** all nine important review findings are fixed and each has a test. The backend suite and the simulator end-to-end tests pass (24 December 2026).
- **Salinity (zone, daily):** soil tests are recorded (`POST /farms/{id}/soil-tests`); when soil salinity is above the crop limit, `SALINITY_LEACHING_REQUIRED` says how much extra water flushes salt.
- **Line check (line, daily):** compares metered flow and pressure with the expected values. The full line flow is expected whenever at least one linked zone runs, however many run together. Low flow with high pressure raises `CLOGGED_LINE`; high flow with low pressure raises `PIPE_BURST_LEAK` (critical). It takes over the clog/leak check from water balance where the line meter covers the event.
- **Capacity check (farm, planned day):** adds up planned irrigation per time window (the full flow of every line in use) against pump flow and power supply limits: `PUMP_CAPACITY_EXCEEDED`, `POWER_CAP_EXCEEDED`, `CAPACITY_UNCHECKED` (plan lacks data).
- **New records:** irrigation event start time, plan start time and duration, line nominal pressure, power supplies and their limits and loads.
- **Schedule:** runs nightly and again after late or back-dated data.
- **Limits:** advisory only; no screen or read endpoint for results, alerts only; thresholds are placeholders.

### 2.42 Web UI/UX Overhaul (`frontend/src/theme/`, `components/ui/`, `components/shell/`)
Visual redesign of the whole web app. API contracts, auth headers, role rules and the advisory-only rule are unchanged. Where an older web section (§2.9, §2.13) describes layout, this section replaces it.
- **Design system:** every colour lives in `theme/colors.ts` (a test rejects hex codes anywhere else); `theme/theme.css` holds component styles; Tailwind 4, Plus Jakarta Sans, Fraunces on the sign-in headline, lucide-react icons, Recharts. Shared parts in `components/ui/`: cards, KPI cards, status badges, tables, empty states, notices, progress bars, segmented tabs, modal, slide-over drawer, skeleton loader.
- **Readable words:** `lib/format.ts` turns backend codes into words in English and Indonesian (`FLOW_METER` shows as `Flow Meter`). API calls keep the raw codes.
- **App shell:** collapsible left sidebar (icons, active state, open-alert count, user, role, sign out); top bar with page title area, one farm selector (remembered; Dashboard, Zones and Devices offer "All farms"), connection status and `EN | ID` switch. The open screen is kept in the address (`#/zones`), so back and refresh work.
- **Sign in:** split screen with a farm photo (§2.56), headline, tagline and three highlights.
- **Dashboard (new):** zones, water stress, open alerts and devices reporting; soil-water table per zone; "Needs action" list. A value with no data shows `—`, never a made-up zero.
- **Zones:** action queue cards with severity stripe; Acknowledge and Resolve open a note dialog (note is optional and sent as `reason`); zone summary strip; closing-moisture chart with field capacity and wilting point lines; result tiles and trace; daily input with source and quality per value, empty stays missing.
- **Map:** full-width map with satellite basemap by default (Esri World Imagery; OSM, Topo, Blank kept), one floating toolbar, floating layer panel, slide-over panels for water network, terrain, satellite and digital twin.
- **Devices:** total, online, stale and simulated counts; type icons; status pills; retire and key change ask in a dialog.
- **Inventory:** summary tiles, search and category filter, available-share bar, lot tags, new entry in a side drawer.
- **Labels, Field setup, Fertilizer:** same card, table, tab and form style; label search.
- **Errors:** a server error with no message now still shows a warning.

### 2.43 Safe Inventory Retries and Consumer Checks (`IdempotencyService.executeAtomic`, `InventoryService`)
A retry that sends the same key cannot move stock twice, and stock can only be booked to something that exists on the farm.
- **Key:** `POST /inventory/issues`, `receipts`, `transfers`, `adjustments` and `reservations` accept an optional `Idempotency-Key` header, 1 to 128 characters; a blank or longer key gets `400`. Without the header they work as before.
- **Same key again:** same content returns the first answer and writes nothing; different content gets `409`. Keys are kept per farm and endpoint in `api_idempotency_keys` (`009`); no migration.
- **One transaction:** the key is claimed first, then stock is written, then the answer is saved, all or nothing. Two retries at the same moment give one deduction: the second waits and gets the first answer. A refused request leaves no key, so it can be sent again with the same key.
- **Other endpoints:** readings, irrigation events, plans, baselines, livestock and fertilizer keep the older handling (key saved after the action).
- **Consumer check:** on an issue or hold, the work order, zone or herd (animal group) must exist on that farm. An unknown id and another farm's id both get `404`. Other types still get `400`.
- **Web:** when a save gets no answer or a server error, the inventory form keeps its key for that farm and action, even if the entry is then edited. Saving again records the entry only if the first one never arrived; otherwise the form says the earlier entry was already recorded. A notice with **Start a new entry** stays until the result is known; use it for a second, real entry, because saving the same content again only repeats the first answer. Leaving or reloading the page loses the key: check the stock first.
- **Key reuse answer:** the `409` carries `code: IDEMPOTENCY_KEY_REUSED`, on every endpoint that takes these keys. Other inventory refusals reach the browser without their reason, so the form shows only `Conflict` or `Not Found`.
- **Mobile:** sends one fixed key per queued usage, but still holds a usage with a lost answer for review and never resends it (§2.35). Entering it again by hand makes a new key.
- **Tests:** `InventoryApiTest` covers replay on all five endpoints, six requests at once, changed content, retry after a refusal, rollback after a ledger write, key length and consumer checks; `InventoryPanel.test.tsx` covers the key rules against a fake server, not the form in a browser.

### 2.44 Mobile Institutional AgTech UI/UX Overhaul (`mobile/lib/theme/`, `mobile/lib/widgets/ui/`, all screens)
- **Design System & Outdoor-First Theme:**
  - `mobile/lib/core/theme/app_colors.dart` aligned 1:1 with web palette (`#F7F7F2` canvas, `#FFFFFF` cards with `1px solid #E5E7EB` hairline border and `16px` radius, `#1B3B2B` Deep Forest Green primary / `#142D20` pressed, `#4E6E58` sage / `#EDF3EF` tint, outdoor high-contrast semantic dots/tints `#16A34A`/`#D97706`/`#DC2626`/`#0284C7`). Zero color literals exist anywhere outside `app_colors.dart` (`theme_test.dart`).
  - `BumiTheme` (`mobile/lib/core/theme/app_theme.dart` + barrel `mobile/lib/theme/bumi_theme.dart`) applies `FontFeature.tabularFigures()` across typography, enforces `48dp×48dp` minimum touch targets (`52dp` buttons & inputs), flat elevation-0 bordered cards, and editorial serif headline reserved strictly for the Login hero (`"Plan the estate. Record the field. Trace every batch."`).
  - `enum_formatter.dart` (`describeEnum` / `formatEnumLabel`) maps raw backend enums (`TELEMETRY_STALE`, `DATA_INCOMPLETE`, `FLOW_METER`, `OIL_PALM`, sources, qualities, statuses) into localized EN/ID human labels with icons and tones, plus Title Case fallback.
- **Reusable UI Kit (`mobile/lib/widgets/ui/`):**
  - `BumiCard` (flat 1px border + optional `3.5px` left status accent bar), `BumiStatusBadge`, `BumiSyncBanner` (`Synced Xm ago` / `Offline · N queued` / `Sync failed · Tap to retry` / `Sign in to sync`), `BumiQuickActionButton`, `BumiNumericField` (explicit Zero-vs-Missing integrity: blank stays `null`/`missing`, typing `0` shows `Recorded` + `"0 is recorded as observed zero"`, inline `Measured`/`Estimated` chips + `Manual` source badge), `BumiBottomSheet` / `showBumiSheet`, `BumiEmptyState`, `BumiSkeleton` / `BumiCardSkeleton`, and `BumiLangToggle` (`EN | ID` segmented pill).
  - Existing `core/widgets/` (`AppCard`, `StatusChip`, `SyncStatusPill`, `TriStateNumberField`, `ActionTile`, `EmptyState`, `ErrorBanner`, `FloatingNavBar`, `KpiCard`, `IconBadge`) now delegate to or mirror these tokens without breaking API compatibility.
- **Navigation Shell, Sync Tracking & Auth:**
  - `MobileShell` updated to 4 workflow-first tabs (`My Work`, `Map`, `Alerts`, `Profile`) inside the dark-forest `FloatingNavBar`, with `Tasks` (`/tasks`) and `Field Ops` (`/field-ops`) cleanly pushed with AppBars & back buttons.
  - Persistent top farm-context switcher + `SyncStatusPill` (`SessionState.lastSyncedAt` / `syncFailed` updated by `FieldWorkController._syncOnce()` and `SessionController.refreshActiveFarmOnline`). Safe sign-out check extracted as shared `confirmAndSignOut`.
  - `LoginScreen` features full-bleed paddy hero with dark-green gradient scrim, crisp logo lockup (decorative image excluded from duplicate screen-reader semantics), top-right `EN | ID` pill, editorial serif headline, password visibility toggle, and `#F7F7F2` bottom card. `OfflinePinScreen` refreshed with centered `BumiCard` and tabular masked PIN input.
- **Screen-by-Screen Overhaul:**
  - **My Work (`home_screen.dart`):** Hero strip with honest field condition/weather badge (never fake numbers), overlapping 4-KPI card, role/module-gated Quick Capture row (`Log Reading`, `Log Irrigation`, `Report Issue`, `Scan QR`, `All Tools`), left-accent `WorkOrderTile` cards with zone pills, horizontal Assigned Zones carousel with status badges & quick-action bottom sheet, and top 3 `AlertSummaryCard` items.
  - **Interactive Map (`farm_map_screen.dart`, `farm_geo.dart`):** Full-bleed MapLibre map defaulting to **Satellite** (Esri World Imagery) when online and **Offline** blank style when offline, with Street/Topo/Offline basemap switcher & layer toggles (Zones/Blocks/Assets), alert-colored polygon fills, floating white circular controls (Layers, Fit Bounds, explicit on-tap GPS Recenter), and `DraggableScrollableSheet` featuring search + zone list + Zone Detail card (`Area`, `Open Alerts`, `Type`, `Log Reading`, `Log Irrigation`, `View Tasks`).
  - **Alerts (`alerts_screen.dart`, `alert_summary_card.dart`):** Filter chips (`All`, `Critical`, `Warning`, `Open`) with counts, `3.5px` colored left border, humanized titles + icons, zone pill (`Farm-wide` when `zoneId == null`), occurrence badge, and `BumiBottomSheet` for Acknowledge/Resolve (`supervisor+`, required non-empty resolution reason preserved). `field_operator` sees read-only details + `Report Issue` CTA.
  - **Contextual Forms & Secondary Screens:** `OpsScreen` displays visually distinct banners for Actual Execution (`irrigation_events`) vs Advisory Schedule (`irrigation_plans`) and groups context fields in `BumiCard`s above individual `TriStateNumberField` cards. `WorkOrderScreen` adds accent header, Required/Optional checklist labels, local photo thumbnail strip (`errorBuilder`-safe, non-blocking `"Queued upload"` badge), and `Log Consumption` shortcut. `ReportScreen` adds explicit GPS coordinates + privacy hint and removable photo thumbnail strip. `StockScreen`/`StockUseScreen` add append-only consumption notice. `TasksScreen` adds filter chips (`All`/`Open`/`Overdue`/`Done`). `EquipmentScreen`, `ScanScreen`, `FieldOpsLauncherScreen`, and `SyncSheet` upgraded with `BumiCard` / `BumiBottomSheet` / live sync sections.
  - **Profile & Sync Queue (`profile_screen.dart`):** Dedicated Tab 4 with live `BumiSyncBanner`, last sync timestamp, Conflicts/Pending/Photos queue previews & compare dialog, `Sync Now`, Account/Role/Shift badge & farm switcher, `EN | ID` toggle, Offline Storage counts + PIN readiness check, and safe Logout button.
- **Localization & Verification:** 100% EN/ID ARB key parity (`flutter gen-l10n`, `l10n_parity_test.dart`), `flutter analyze --no-pub` 0 issues, `flutter test` **92/92 passed** (including new `test/overhaul_ui_test.dart`).

### 2.45 Sensor Screens (IoT simulator part 2)
The **Sensors** page shows what each place measures now and how it has been, so staff can spot a low tank or a warm cold room without reading a database.
- **Places:** every tank and cold room (also those with no sensor yet), plus each pen, warehouse, pump, field and water line that has a sensor attached. Follows the farm filter; refreshes every 60 s, and keeps the last values with a notice if a refresh fails.
- **Cards:** grouped by place type, worst first. Level is shown in words as well as colour. Rain, water volume and eggs show the total for today in the farm's time zone; door and pump show open/closed and on/off. A reading older than the sensor type's limit is greyed with its age and gets no level. With two sensors on one place, the fresh reading with the worst level is shown. A place is never "OK" while a watched value is silent (it shows "No recent data"), and values that could not be refreshed for 3 minutes lose their colour and show their age.
- **Warning limits** are fixed in `iot/SensorLimits.java` (tank below 30/15 %, cold room above 6/8 °C or door open, pen, warehouse and pump limits as in the design doc). Fields and water lines have no colour. No notifications or stored alerts.
- **Charts:** 24 h and 7 days by the hour, 30 days by the day, from `telemetry_features`; a missing period is a gap, never zero.
- **Setup:** managers add and edit tanks and cold rooms on the same page (no deleting; code and tank contents are fixed). The Devices screen can attach a sensor to a field, water line, tank, cold room, pen, warehouse or pump.
- **API:** `GET /farms/{farmId}/sensors` and `.../sensors/{targetType}/{targetId}/history`, `GET/POST/PATCH .../tanks` and `.../cold-rooms`, read-only `GET .../pumps` (the only route allowed to name a pump; nothing commands one).
- **Phone:** a Sensors button on Home opens the same cards, view only (places are set up on the web). Refreshes every 60 s, on pull and when the app comes back to the front. Offline it shows the last saved list with its save time; values older than 3 minutes lose their colour and totals stop saying "today". Losing farm access deletes the saved list. Tapping a card opens one chart per value (24 h, 7 days, 30 days): line for measurements, bars for totals and on/off minutes. Charts need a connection. English and Indonesian.
- **Recent hours first:** after a long pause, or on a fresh demo farm whose devices were attached months ago, the summary job first summarises the last 3 days, then catches up from the oldest data, so 24 h charts fill within minutes. A device moved during the catch-up has those recent hours recomputed. Limits: it helps only when the shared summary position is behind (not for one new farm on an up-to-date server), and soil drift results for those recent days may rest on short history until the catch-up passes them.
- **Chart reading:** the web tooltip is rounded to two decimals and a value with a gap on both sides gets its own dot. On the phone, tapping shows one rounded value, the lowest-to-highest range is shaded, and a door's chart counts "minutes open". A chart that the server refuses says "Could not load this chart"; "need a connection" is only for no connection.
- **Weak signal (phone):** the saved list shows at once with "Updating…", and a slow older refresh that finishes late is ignored.
- **Registering sensors (web):** the Devices screen offers all 16 sensor types, named in English and Indonesian.
- **Checked live** with the simulator: 17 places with fresh values, hourly chart points present. A day with too few readings stays a gap. Not checked: a real phone, and the web page in a browser.

### 2.46 Web App Guide, Screen by Screen
The sidebar has nine pages. The top bar holds the farm picker, connection status, the theme picker (§2.49) and the `EN | ID` switch. The open page is kept in the address, so back and refresh work.

| Page | Who | What you see | What you can do |
|---|---|---|---|
| Sign in | everyone | brand, farm photo, language switch | sign in with email and password. Default language is Indonesian for field operators and English for others |
| Dashboard | all roles | four figures (zones and area, stressed zones, open alerts, devices reporting), soil water per zone with bars, top six alerts | jump to Zones. `—` means unknown, never zero |
| Zones | all roles | action queue and zone cards on the left; zone header and tabs on the right | Snapshots tab: closing-moisture chart with field capacity and wilting point lines, history, calculation trace. Daily input tab: enter rain, temperature, ET0, moisture with source and quality; supervisor+ can save and run. Alerts tab: include resolved, open history. Acknowledge and resolve need supervisor+ |
| Map | all roles | satellite map, layers, feature details with area and history | manager+ draws and edits shapes, imports and exports files. Side panels: irrigation network, terrain, satellite, digital twin (§2.11 to §2.17) |
| Sensors | all roles | cards for the latest values and charts per device (§2.45) | open a chart for one sensor, see alerts linked to it |
| Devices | view all, change manager+ | totals, online, stale, simulated; health and battery | register, attach or move, rotate key (shown once), retire |
| Inventory | view all, act by role | four figures, search, category filter, available-share bar, lots | receive, issue, transfer, adjust, hold and release stock; add items and locations |
| Fertilizer | by role | batches, quality checks, packaging, stock for sale, nutrient credits | record batches and QA, pack, transfer to a block, reserve for a buyer (§2.21, §2.38) |
| Setup | by role | field values | irrigation plans and events, starting soil water, zone values, farm location (§2.34) |
| Labels | all roles | searchable list of items with QR codes | print labels (§2.32) |

### 2.47 Phone App Guide, Screen by Screen
The app works without signal. Records are saved on the phone, shown at once, and sent when a connection returns. The header pill shows the sync state.

| Screen | What it does | Without signal |
|---|---|---|
| Sign in | email and password, then downloads farms and permissions. With a shift PIN, the app opens on the PIN screen instead | yes, with the shift PIN (§2.53) |
| Home (My Work) | counters, my work orders, quick buttons (reading, irrigation, issue, sensors, scan, all tools), zone cards | shows saved data |
| Tasks and work order | filters; start, tick checklist, complete, add photos | yes, queued |
| Report and inspection | form built from a server template, optional GPS point and photos | yes, queued |
| Record forms | 15 kinds of crop, water, livestock and equipment records; dates within 60 days; comma decimals accepted | yes, queued |
| Field Ops launcher | tiles filtered by module and permission scope | yes |
| Map | farm zones coloured by alerts, search, zone actions, location button | saved zones; background map needs signal |
| Alerts | filters; supervisor+ acknowledge and resolve; operators can report an issue | read only |
| Stock and Use | look up stock, record usage (§2.35) | usage needs care after a lost reply (§2.43) |
| Equipment | search and log hours, fuel, maintenance, breakdown, repair | queued |
| Scan | read a QR label and jump to the item | yes for saved items |
| Sensors | latest values and charts (§2.45) | last saved list |
| Profile | sync queue, conflicts, photos, Sync now, farm, language and theme switch (§2.49), sign out | yes |

### 2.48 Background Jobs, API and Data Reference
**Scheduled jobs.** `bumi.jobs.enabled=false` turns the calculation and alert jobs off.

| Job | How often | What it does |
|---|---|---|
| Job worker | 30 s | runs queued calculations |
| Telemetry aggregation | 5 min | builds hourly and daily sensor summaries |
| Nightly scheduler | 15 min | after 01:00 farm time, queues yesterday's water balance |
| Telemetry analytics | 15 min | device health, dew point, sensor bias |
| Field modules | 15 min | pump capacity, irrigation line and salinity checks |
| Fertilizer expiry | hourly | raises and clears expiry alerts |
| Terrain worker | 10 s | processes uploaded elevation files |
| Satellite worker | 10 s | processes satellite scenes |

**Inputs that today exist only through the API** (no screen): soil tests, irrigation line details, power supplies with their limits and loads.

**API: 159 endpoints** (generated from the controller annotations; all need sign-in except device ingest):
- **ApiController** (25): `GET /api/v1/me/bootstrap`, `GET /api/v1/farms`, `GET /api/v1/farms/{farmId}/zones`, `GET /api/v1/farms/{farmId}/zones/{zoneId}/snapshots`, `GET /api/v1/farms/{farmId}/snapshots/{id}`, `GET /api/v1/farms/{farmId}/alerts`, `GET /api/v1/farms/{farmId}/alerts/{id}/transitions`, `POST /api/v1/farms/{farmId}/readings`, `POST /api/v1/farms/{farmId}/irrigation-events`, `POST /api/v1/farms/{farmId}/irrigation-plans`, `POST /api/v1/farms/{farmId}/storage-baselines`, `POST /api/v1/farms/{farmId}/runs`, `POST /api/v1/farms/{farmId}/alerts/{id}/acknowledge`, `POST /api/v1/farms/{farmId}/alerts/{id}/resolve`, `POST /api/v1/farms/{farmId}/zone-attributes`, `GET /api/v1/farms/{farmId}/zones/{zoneId}/attributes`, `POST /api/v1/farms/{farmId}/irrigation-line-attributes`, `GET /api/v1/farms/{farmId}/irrigation-lines/{lineId}/attributes`, `POST /api/v1/farms/{farmId}/soil-tests`, `GET /api/v1/farms/{farmId}/zones/{zoneId}/soil-tests`, `GET /api/v1/farms/{farmId}/power-supplies`, `POST /api/v1/farms/{farmId}/power-supplies`, `POST /api/v1/farms/{farmId}/power-supplies/{supplyId}/limits`, `POST /api/v1/farms/{farmId}/power-supplies/{supplyId}/loads`, `POST /api/v1/farms/{farmId}/location`
- **CoreOpsController** (10): `POST /api/v1/farms/{farmId}/crop-observations`, `POST /api/v1/farms/{farmId}/harvest-reports`, `GET /api/v1/farms/{farmId}/irrigation-lines`, `GET /api/v1/farms/{farmId}/pens`, `POST /api/v1/farms/{farmId}/pens`, `GET /api/v1/farms/{farmId}/animal-groups`, `POST /api/v1/farms/{farmId}/animal-groups`, `POST /api/v1/farms/{farmId}/animal-groups/{id}/events`, `POST /api/v1/farms/{farmId}/animal-groups/{id}/quarantine`, `POST /api/v1/farms/{farmId}/animal-groups/{id}/quarantine/release`
- **DeviceController** (6): `GET /api/v1/farms/{farmId}/devices`, `GET /api/v1/farms/{farmId}/devices/health`, `POST /api/v1/farms/{farmId}/devices`, `POST /api/v1/farms/{farmId}/devices/{id}/rotate-key`, `POST /api/v1/farms/{farmId}/devices/{id}/attachments`, `POST /api/v1/farms/{farmId}/devices/{id}/retire`
- **EquipmentController** (5): `GET /api/v1/farms/{farmId}/equipment`, `POST /api/v1/farms/{farmId}/equipment`, `POST /api/v1/farms/{farmId}/equipment/{id}/service-interval`, `GET /api/v1/farms/{farmId}/equipment/{id}/logs`, `POST /api/v1/farms/{farmId}/equipment/{id}/logs`
- **FertilizerController** (14): `POST /api/v1/farms/{farmId}/fertilizer/batches`, `GET /api/v1/farms/{farmId}/fertilizer/batches`, `GET /api/v1/farms/{farmId}/fertilizer/batches/{id}`, `POST /api/v1/farms/{farmId}/fertilizer/batches/{id}/qa-logs`, `POST /api/v1/farms/{farmId}/fertilizer/batches/{id}/disposition`, `POST /api/v1/farms/{farmId}/fertilizer/internal-transfers`, `GET /api/v1/farms/{farmId}/fertilizer/nutrient-credits`, `POST /api/v1/farms/{farmId}/fertilizer/skus`, `POST /api/v1/farms/{farmId}/fertilizer/packing-runs`, `POST /api/v1/farms/{farmId}/fertilizer/reservations`, `POST /api/v1/farms/{farmId}/fertilizer/reservations/{id}/release`, `POST /api/v1/farms/{farmId}/fertilizer/reservations/{id}/dispatch`, `GET /api/v1/farms/{farmId}/fertilizer/dispatches`, `GET /api/v1/farms/{farmId}/fertilizer/commercial/availability`
- **FieldOpsController** (12): `GET /api/v1/farms/{farmId}/work-orders`, `POST /api/v1/farms/{farmId}/work-orders`, `POST /api/v1/farms/{farmId}/work-orders/{id}/begin`, `POST /api/v1/farms/{farmId}/work-orders/{id}/complete`, `POST /api/v1/farms/{farmId}/work-orders/{id}/checklist/{itemId}`, `GET /api/v1/farms/{farmId}/report-templates`, `POST /api/v1/farms/{farmId}/report-templates`, `GET /api/v1/farms/{farmId}/field-reports`, `POST /api/v1/farms/{farmId}/field-reports`, `POST /api/v1/farms/{farmId}/attachments/init`, `PUT /api/v1/farms/{farmId}/attachments/{id}/chunks`, `POST /api/v1/farms/{farmId}/attachments/{id}/complete`
- **GisController** (47): `GET /api/v1/farms/{farmId}/gis/summary`, `GET /api/v1/farms/{farmId}/gis/hierarchy`, `POST /api/v1/farms/{farmId}/gis/hierarchy`, `GET /api/v1/farms/{farmId}/gis/assets`, `POST /api/v1/farms/{farmId}/gis/assets`, `GET /api/v1/farms/{farmId}/gis/features`, `GET /api/v1/farms/{farmId}/gis/features/{subjectType}/{subjectId}/history`, `POST /api/v1/farms/{farmId}/gis/features/{subjectType}/{subjectId}/versions`, `POST /api/v1/farms/{farmId}/gis/zones/{zoneId}/sync-area`, `GET /api/v1/farms/{farmId}/gis/layers`, `POST /api/v1/farms/{farmId}/gis/layers`, `GET /api/v1/farms/{farmId}/gis/tiles/{layerCode}/{z}/{x}/{y}.mvt`, `POST /api/v1/farms/{farmId}/gis/measure`, `GET /api/v1/farms/{farmId}/gis/search`, `GET /api/v1/farms/{farmId}/gis/imports`, `POST /api/v1/farms/{farmId}/gis/imports`, `POST /api/v1/farms/{farmId}/gis/imports/{importId}/commit`, `POST /api/v1/farms/{farmId}/gis/imports/{importId}/revert`, `GET /api/v1/farms/{farmId}/gis/export`, `GET /api/v1/farms/{farmId}/gis/water-sources`, `POST /api/v1/farms/{farmId}/gis/water-sources`, `GET /api/v1/farms/{farmId}/gis/hydraulics/network`, `POST /api/v1/farms/{farmId}/gis/hydraulics/nodes`, `POST /api/v1/farms/{farmId}/gis/hydraulics/edges`, `GET /api/v1/farms/{farmId}/gis/hydraulics/trace/{nodeId}`, `GET /api/v1/farms/{farmId}/gis/flora-water-balance`, `GET /api/v1/farms/{farmId}/gis/terrain/datasets`, `POST /api/v1/farms/{farmId}/gis/terrain/datasets`, `POST /api/v1/farms/{farmId}/gis/terrain/datasets/upload`, `GET /api/v1/farms/{farmId}/gis/terrain/runs`, `POST /api/v1/farms/{farmId}/gis/terrain/runs`, `POST /api/v1/farms/{farmId}/gis/terrain/runs/{runId}/retry`, `GET /api/v1/farms/{farmId}/gis/terrain/zones`, `GET /api/v1/farms/{farmId}/gis/terrain/zones/{zoneId}/history`, `GET /api/v1/farms/{farmId}/gis/satellite/observations`, `POST /api/v1/farms/{farmId}/gis/satellite/observations`, `POST /api/v1/farms/{farmId}/gis/satellite/observations/upload`, `GET /api/v1/farms/{farmId}/gis/satellite/runs`, `POST /api/v1/farms/{farmId}/gis/satellite/runs`, `POST /api/v1/farms/{farmId}/gis/satellite/runs/{runId}/retry`, `GET /api/v1/farms/{farmId}/gis/satellite/indices`, `GET /api/v1/farms/{farmId}/gis/satellite/compare`, `GET /api/v1/farms/{farmId}/gis/satellite/zones/{zoneId}/history`, `GET /api/v1/farms/{farmId}/gis/digital-twin/state`, `GET /api/v1/farms/{farmId}/gis/digital-twin/timeline`, `GET /api/v1/farms/{farmId}/gis/digital-twin/compare`, `GET /api/v1/farms/{farmId}/gis/digital-twin/benchmark`
- **IngestController** (1): `POST /`
- **InventoryController** (15): `POST /api/v1/farms/{farmId}/inventory/warehouses`, `GET /api/v1/farms/{farmId}/inventory/warehouses`, `POST /api/v1/farms/{farmId}/inventory/bins`, `GET /api/v1/farms/{farmId}/inventory/bins`, `POST /api/v1/farms/{farmId}/inventory/items`, `GET /api/v1/farms/{farmId}/inventory/items`, `POST /api/v1/farms/{farmId}/inventory/receipts`, `POST /api/v1/farms/{farmId}/inventory/issues`, `POST /api/v1/farms/{farmId}/inventory/transfers`, `POST /api/v1/farms/{farmId}/inventory/adjustments`, `POST /api/v1/farms/{farmId}/inventory/reservations`, `POST /api/v1/farms/{farmId}/inventory/reservations/{id}/release`, `GET /api/v1/farms/{farmId}/inventory/reservations`, `GET /api/v1/farms/{farmId}/inventory/stock`, `GET /api/v1/farms/{farmId}/inventory/items/{itemId}/lots`
- **LivestockController** (15): `POST /api/v1/farms/{farmId}/livestock/animals`, `GET /api/v1/farms/{farmId}/livestock/animals`, `POST /api/v1/farms/{farmId}/livestock/head-events`, `POST /api/v1/farms/{farmId}/livestock/movements`, `POST /api/v1/farms/{farmId}/livestock/matings`, `GET /api/v1/farms/{farmId}/livestock/matings`, `POST /api/v1/farms/{farmId}/livestock/births`, `POST /api/v1/farms/{farmId}/livestock/weighings`, `POST /api/v1/farms/{farmId}/livestock/rations`, `GET /api/v1/farms/{farmId}/livestock/groups/{groupId}/ration`, `POST /api/v1/farms/{farmId}/livestock/feedings`, `GET /api/v1/farms/{farmId}/livestock/groups/{groupId}/performance`, `POST /api/v1/farms/{farmId}/livestock/grazing`, `POST /api/v1/farms/{farmId}/livestock/grazing/{id}/exit`, `GET /api/v1/farms/{farmId}/livestock/grazing`
- **PlaceController** (7): `GET /api/v1/farms/{farmId}/tanks`, `POST /api/v1/farms/{farmId}/tanks`, `PATCH /api/v1/farms/{farmId}/tanks/{id}`, `GET /api/v1/farms/{farmId}/cold-rooms`, `POST /api/v1/farms/{farmId}/cold-rooms`, `PATCH /api/v1/farms/{farmId}/cold-rooms/{id}`, `GET /api/v1/farms/{farmId}/pumps`
- **SensorController** (2): `GET /api/v1/farms/{farmId}/sensors`, `GET /api/v1/farms/{farmId}/sensors/{targetType}/{targetId}/history`

**Database: 107 tables**, grouped by the migration that creates them:

| Migration | Tables |
|---|---|
| `001_v1_schema.sql` | `organizations`, `organization_memberships`, `farms`, `farm_memberships`, `blocks`, `crop_profiles`, `crop_profile_versions`, `soil_profiles`, `soil_profile_versions`, `species_profiles`, `species_profile_versions`, `calc_config_versions`, `zones`, `pumps`, `manifolds`, `irrigation_lines`, `pump_manifold_links`, `manifold_line_links`, `zone_irrigation_lines`, `batches`, `field_readings`, `storage_baselines`, `irrigation_plans`, `irrigation_events`, `calculation_runs`, `run_input_refs`, `water_balance_snapshots`, `anomaly_alerts`, `alert_transitions` |
| `002_calc_platform.sql` | `calculation_results`, `zone_attribute_versions`, `product_profiles`, `product_profile_versions`, `calc_jobs` |
| `003_iot.sql` | `device_types`, `device_type_versions`, `devices`, `device_attachments`, `telemetry_readings`, `telemetry_features`, `aggregation_state`, `aggregation_requests` |
| `004_gis_foundation.sql` | `spatial_hierarchy_nodes`, `spatial_assets`, `spatial_imports`, `spatial_feature_versions`, `spatial_layers` |
| `006_gis_hydraulics.sql` | `water_sources`, `hydraulic_nodes`, `hydraulic_edges` |
| `007_gis_terrain.sql` | `terrain_datasets`, `spatial_processing_runs`, `zone_terrain_stats` |
| `008_gis_satellite.sql` | `satellite_observations`, `vegetation_index_results` |
| `009_h1_foundation_hooks.sql` | `growing_medium_profiles`, `growing_medium_profile_versions`, `org_module_configs`, `uom_definitions`, `trace_lots`, `trace_lot_edges`, `internal_transfers`, `domain_events_outbox`, `api_idempotency_keys` |
| `010_field_operations.sql` | `work_orders`, `work_order_checklist_items`, `field_report_templates`, `field_reports`, `attachments` |
| `011_fertilizer_dual_track.sql` | `fertilizer_batches`, `fertilizer_bom_lines`, `fertilizer_qa_logs`, `fertilizer_lot_transitions`, `fertilizer_skus`, `fertilizer_packaging_boms`, `fertilizer_packing_runs`, `fertilizer_reservations`, `fertilizer_stock_movements`, `fertilizer_nutrient_credits` |
| `012_inventory_ledger.sql` | `inv_warehouses`, `inv_bins`, `inv_items`, `inv_lots`, `inv_ledger`, `inv_reservations` |
| `019_core_operations.sql` | `crop_observations`, `harvest_reports`, `livestock_pens`, `animal_groups`, `livestock_events`, `quarantine_holds` |
| `021_equipment_operations.sql` | `equipment`, `equipment_logs` |
| `022_livestock.sql` | `lvs_animals`, `lvs_ration_plans`, `lvs_matings`, `lvs_grazing` |
| `023_iot_devices.sql` | `tanks`, `cold_rooms` |
| `030_fertilizer_sale_dispatch.sql` | `fertilizer_dispatches` |
| `032_water_balance_v2.sql` | `irrigation_line_attribute_versions`, `crop_water_param_versions`, `soil_water_param_versions` |
| `033_flora_salinity.sql` | `soil_tests` |
| `035_hydraulics_capacity.sql` | `power_supplies`, `power_supply_versions`, `pump_power_versions` |

### 2.49 Dark Mode for Night Rounds (web and phone)
- **Choice:** `Auto` (follows the computer or phone, the default), `Light` or `Dark`. Web: a picker on the sign-in page and in the top bar. Phone: Profile, under preferences. The choice is remembered on the device (web `localStorage` key `bumi.theme`, phone secure storage key `theme_mode`). The phone sign-in screen has no picker; it uses the saved choice or follows the phone.
- **Web:** `theme/colors.ts` holds two sets with the same keys, `ui` and `uiDark`; `theme/mode.ts` picks one, writes the CSS variables and follows system changes. Charts read the variables, so they change at once. Printing is always light, so QR labels stay scannable. The logo sits on a light plate.
- **Phone:** `AppColors` is a Flutter theme extension with `light` and `dark` values, read as `context.colors`. `onBrand` is text on a brand-colour fill; `onDark` is white text on the side colour, photos and the camera.
- **Also fixed:** the small icons on the web sign-in panel were drawn huge, over the headline.
- **Checked:** contrast tests (4.5:1 or better) for the main dark text and background pairs on both apps; web tests and build; phone analyzer and tests. The web sign-in page and a sample layout were looked at in a browser.
- **Not checked:** signed-in web pages with real data, and the phone app on a device or emulator.
- **Limits:** map tiles (satellite, street) and map shapes are not darkened, and map colours already drawn do not change until the map is opened again.

### 2.50 Database Hardening, Batch Ingest & Test Isolation (`038_phase1_hardening.sql`, `IngestService`, `AggregationTest`)
- **Why:** the code relied on rules the database did not check, ingest sent one statement per reading, and some tests could leave rows behind for others.
- **One config per start date:** `ux_calc_config_scope_effective` allows one `calc_config_versions` row per module, scope and `effective_from`. The scope is global, or one organization; an organization may start its own config on the same day as a global one.
- **Jobs point at real runs:** `calc_jobs.run_id` is a foreign key to `calculation_runs`. It stays empty until the job has run.
- **Known subjects only:** `calculation_results` and `calc_jobs` accept the same `subject_type` list as `calculation_runs`: zone, batch, herd, lot, cold_room, device, irrigation_line, pump, farm. A device can also be attached to a tank, herd pen or warehouse; no module runs on those, so no job is made for them. A module that does must first extend all three lists.
- **Missing means empty:** a `telemetry_features` row with `quality = 'missing'` cannot hold a min, max, mean, sum or time above. Sample count and completeness may still be filled.
- **Late-data index:** `(received_at, id)` on `telemetry_readings` matches the order in which aggregation walks late readings.
- **Old data:** `038` changes no rows. It fails if an old row breaks a rule (as a whole when it runs in one transaction, as Flyway does); the queries that find such rows are at the top of the file. The seeds have none.
- **Migration order:** `036` and `037` are reserved by other branches. Flyway refuses to start if they appear after `038` is applied, unless out-of-order migrations are allowed; the Supabase CLI needs `db push --include-all`. The scratch database always applies all files in number order.
- **Batch ingest:** a batch is written with one insert per 500 readings, still in one transaction of at most 30 seconds. A reading sent twice, earlier or in the same batch, is stored once (the first one) and counted in `duplicates`. `accepted`, `duplicates` and `rejected` mean the same as before.
- **Test isolation:** the three `AggregationTest` tests that must commit now work in the year 2001, before any other attachment, so they write only for their own farm. Clean-up also runs when a test fails, puts the aggregation watermark back as it was, and checks that no rows are left, including the default map layers and module settings that triggers add for each new farm and organization. These tests refuse to start while `aggregation_requests` holds rows, because a pass in 2001 would delete them.
- **Tests:** `Phase1HardeningSchemaTest` (each rule), `IngestBatchTest` (statements per batch), `IngestTest.mixedBatch_countsAreExact`.

### 2.51 Unify Ops, slice 1: backend (`037_unify_ops.sql`, `backend/.../storage/`)
Everything the web and phone screens for field work, livestock and equipment need. Records only; nothing commands a machine.

**Database (`037`):** `livestock_pens.capacity` (optional, above 0, display only); `work_orders.equipment_id` and `group_id` (a work order has at most one of zone, equipment, herd); `attachments.storage_provider` and `storage_key`; `user_profiles` (display names, backend only). Number `036` is reserved for the weather bundle.

**Endpoints** (under `/api/v1/farms/{farmId}`, same module, scope and role gates as their neighbours):
- `GET /members` (`field_operator+`): farm members and org owners and managers with role and display name.
- `GET /attachments/{id}/content` (`field_operator+`, `field_ops`): streams a finished photo (`inline`, `private, max-age=300`). Other farm `403`, unfinished upload `409`, missing file `404`, store unreachable `502`.
- `POST /work-orders/{id}/cancel` (`supervisor+`): from `assigned` or `in_progress` only.
- `GET /report-templates?all=true`: every visible version; each carries `global`.
- `GET /animal-groups/{id}/events` (newest 500, oldest first) and `GET /animal-groups/{id}/quarantine` (hold history).
- `POST /equipment/{id}/retire` (`supervisor+`): one way.

**Behaviour changes:**
- Work orders take `equipmentId` or `groupId` as a target and return `targetName`, `createdAt` and `attachments`. `assignedTo` must be a member of the farm. An equipment target needs the `equipment` scope; a herd target needs the `livestock` scope and module.
- Field reports return `createdAt` (server time) and `attachments`. A new photo on a work order moves its `updatedAt` so sync sees it.
- Choice fields may carry `optionLabels` (`code -> {labelEn, labelId}`); `options` stay plain codes and answers stay codes, so older apps keep working. Seeded `PROBLEM` is now version 2 with both languages.
- A new herd needs `initialHead`; new equipment needs `initialHours` unless it is a facility. A blank is refused, never stored as 0.
- `GET /me/bootstrap` stores the caller's name from the sign-in token (`user_metadata.full_name`, `name`, else the email before `@`). A member who has not signed in since has no name.

**Photo storage:** chunks are staged in `bumi.attachments.dir`. `BUMI_ATTACHMENTS_STORAGE` is `local` (default) or `s3`; `s3` needs `BUMI_S3_ENDPOINT`, `BUMI_S3_REGION`, `BUMI_S3_BUCKET` (private), `BUMI_S3_ACCESS_KEY`, `BUMI_S3_SECRET_KEY`, and startup fails if one is blank. Each row records where it was written, so switching back keeps old photos readable while the S3 settings stay.

**Web contract:** types and client calls are in `types/api.ts` and `api/client.ts`, checked by `ContractTest`.

**Limits:** no web or phone screens yet; a real S3 or Supabase Storage service has not been tried; upload staging is per server instance; with `BUMI_FLYWAY_ENABLED=true`, `036` added after `037` was applied would be rejected as out of order.
**Design and plan:** `docs/superpowers/specs/2026-12-24-unify-ops-design.md`, `docs/superpowers/plans/2026-12-25-unify-ops-backend.md`.

### 2.52 Weather Bundle (`036_weather_bundle.sql`, `backend/.../weather/`, web, mobile)
A 7-day Open-Meteo forecast for planning, and an automatic import of yesterday's weather into the zones' daily readings. Advisory only; nothing is switched.
- **Forecast is not observation:** forecasts live in `weather_forecasts` (one row per farm and day, newest fetch wins) and are never copied into `field_readings` or read by a calculation. `weather_sync_status` keeps one row per farm (`ok`, `failed`, `skipped_no_coords`, last successful fetch, last imported day). Users may only read both tables (RLS); the backend is the only writer.
- **Provider:** `WeatherProvider` / `OpenMeteoWeatherProvider`; one request gives yesterday and seven days by the farm's coordinates, elevation and time zone. Timeouts 5 s / 10 s. A value the service does not send (or an impossible one) is stored as NULL, never 0. Stored error text never holds the URL or API key. Settings: `bumi.weather.enabled`, `forecast-interval` (`PT6H`), `open-meteo.base-url` / `api-key` (`BUMI_OPEN_METEO_URL`, `BUMI_OPEN_METEO_API_KEY`; a commercial plan needs both). The free plan is for non-commercial use.
- **Schedules:** forecasts every 6 hours; every 15 minutes, farms past 00:30 local time that have not imported yesterday do so, ahead of the 01:00 water balance. A farm without coordinates is skipped. The scheduler pool is 8 threads.
- **Import rules (`WeatherReadingMerger`), field by field for rainfall, maximum temperature and ET0:** an empty field is filled as `weather_api / imported`; an earlier import is refreshed if the value changed; anything measured, estimated or simulated is never touched; a maximum below the stored minimum is not filled; no change means no new revision. Writes go through `InputService`, so a day that already has a run is queued for `late_data` recalculation.
- **A blank field no longer erases an imported value:** saving a reading with rainfall, maximum temperature or ET0 left empty keeps the imported value (web, mobile and offline queue). An imported value can be replaced, not blanked. Writers of one zone day take a database advisory lock, so an import cannot overwrite a reading saved at the same moment.
- **API:** `GET /farms/{farmId}/weather/forecast` (field operator up), `POST /farms/{farmId}/weather/sync` (manager up, forecast plus yesterday), `GET /farms/{farmId}/zones/{zoneId}/readings/{date}` (current reading with provenance, 204 when none).
- **Web:** Dashboard forecast card per farm (icon, rain and chance, high/low, wind, ET0, `Forecast · Open-Meteo` badge, age, `Out of date` after 12 h, `Refresh` for managers, link to Field Setup → Farm location when coordinates are missing). Zones shows a dashed `Next 48h` strip (today plus tomorrow; a dash if either day lacks the value). Daily Input now loads the day's stored values and marks imported ones `Weather API · Imported`; typing over one records it as a manual measurement.
- **Mobile:** forecast cached in SQLite (`cached_weather_forecasts`, schema 3) at sign-in and each farm sync, never failing the sync. Home shows 3 days (7 on request) with `Last synced`, or `Location not set`. Past days are not shown.
- **Known limits:** only yesterday is imported, so a server outage longer than a day leaves a gap; a zone added after that day's import is not backfilled; minimum temperature, humidity and forecast ET0 are not imported into readings.

### 2.53 Offline Sign-In with a Shift PIN (phone)
A crew member can close the app in a place with no signal and open it again.
- **Set up:** Profile, under offline storage: **Set PIN** (4 to 6 digits, typed twice). The same place changes it.
- **Use:** when a PIN exists and the last online sign-in is at most 12 hours old (build setting, 1 to 24), the app opens on the PIN screen. It shows saved farms, zones and work, and queues new records. **Sign in with email instead** is on the same screen.
- **Safety:** the PIN is stored salted and hashed in the phone's secure storage. Five wrong tries in a row remove it. Another user signing in removes it. Signing out removes it. Unlocking never skips server sign-in: queued records are sent only with a valid login token of the same user.
- **Limits:** after the 12 hours the phone needs signal and an email sign-in. A 4-digit PIN protects against a casual finder, not against someone who can read the phone's storage.
- **Checked:** tests for the PIN rules, the start-up screen and the setup dialog; phone analyzer and all tests. **Not checked** on a real device in airplane mode.

### 2.54 Indonesian Number and Date Formats (web and phone)
- **Numbers:** with Bahasa Indonesia, numbers read `1.234,5`; with English, `1,234.5`. This covers readings, soil water, stock balances and lots, fertilizer costs and nutrients, map and satellite values, chart axes and tooltips, battery voltage, engine hours, map area.
- **Dates:** shown as `25 Des 2026` / `25 Dec 2026` (the phone's English form is `Dec 25, 2026`) for snapshots, alerts, expiry dates, credits and conflict comparisons. The calendar day is never shifted by the viewer's time zone.
- **Missing stays missing:** an unknown value shows `—`, never `0`.
- **Unchanged on purpose:** coordinates, identifiers (for example `EPSG:32748`) and what is typed into forms keep the dot.
- **Code:** web `frontend/src/lib/locale.ts` (`fmtNum`, `fmtFixed`, `fmtDate`); phone `mobile/lib/core/format.dart` (`formatNumber`, `formatDay`).

### 2.55 Alert Wording and Server Text in Indonesian
- **Every alert code** (28) has a title and a message in English and Indonesian on web and phone.
- **Codes plus values:** the server already stored each alert's `code` and the numbers behind it (`details`). The apps build the sentence from those, so no server or database change was needed, and old alerts are translated too.
- **Fallback:** an unknown code, or an alert missing a value, shows the server's English sentence.
- **Device and line alerts** name the device or line. Line faults show flow and pressure as a share of the expected value. Capacity alerts name the worst pump group or power supply.
- **Trace notes (web):** the calculation trace's "skipped: ..." reasons and system history reasons ("raised by run") are translated by `frontend/src/lib/traceNotes.ts`. A note not in the list stays English.
- **Not translated:** error messages returned by the API when a request is refused.
- **Code:** web `frontend/src/lib/alertText.ts` with `alertMsg.*` keys; phone `mobile/lib/features/alerts/alert_text.dart` with `alertMsg*` / `alertTitle*` keys.
- **Adding a new alert code:** add its title and message to both languages on both apps, and map its values in the two files above.

### 2.56 Farm Photos on Screens
- **Web sign-in:** a rice paddy photo (CC0) replaces the drawn scenery, with a dark wash so the text stays readable.
- **Web Zones:** a corn seedling photo above the action queue.
- **Phone forms:** a photo strip on crop and livestock entry forms: soil (readings, irrigation, plan), seedlings (scouting), vegetable beds (harvest), dairy barns (feed, movement, weight, health), chickens (output, births and deaths). Equipment forms have none.
- **Files:** reduced copies in `mobile/assets/photos/` and `frontend/src/assets/`, credited in each folder's `CREDITS.md`. They are placeholders until the farm has its own.
- **Limit:** the web has no livestock or horticulture screens yet, so no photos for them there.

### Checks for 2.54 to 2.56
Web type check and tests passed before the sign-in and Zones photos were added; the phone analyzer passed before the form photos were added. After that, tests and builds were skipped on request. Phone tests were not run for these changes, and no screen was looked at.

### 2.57 Cancel an Irrigation Plan (`044_irrigation_plan_cancel.sql`, `InputService.cancelPlan`)
- **Why:** a wrong plan stayed `planned` for good, so its pump or power alert stayed until the day had passed.
- **Endpoint:** `POST /api/v1/farms/{farmId}/irrigation-plans/{planId}/cancel`, supervisor or higher, optional body `{"reason": "..."}` (up to 500 characters; blank is stored as empty). It returns the plan id.
- **Rules:** only `planned -> cancelled`. A second cancel, or a superseded plan, gets `409`. A plan of another farm, or an unknown id, gets `404`. Of two requests at the same time one gets `200` and the other `409`.
- **Kept:** the plan row is never deleted. `cancelled_by`, `cancelled_at` and `cancel_reason` say who, when and why.
- **Recalculation:** the status change and the jobs are saved in one transaction. `hydraulics.capacity` is queued for the plan's day, and for the next day when the plan ran past midnight. The check skips passed days, so for a passed day it is queued for today, which closes the old alerts. `water_balance` is queued only when that zone already has a run for the plan date.
- **Alerts that stay:** cancelling a plan does not clear `PUMP_CAPACITY_EXCEEDED` or `POWER_CAP_EXCEEDED` while another plan that day has no start time, because the day cannot be checked. The alert rule is unchanged.
- **Ignored after cancel:** the capacity check, the morning scheduler and the water balance read only `planned` rows. An irrigation event that names a cancelled plan gets `409`; no web or phone screen sends a plan id today.
- **Replacing a plan:** there is no edit or supersede endpoint; cancel it and create a new one.
- **Limits:** advisory only, nothing drives pumps or valves. Web and phone list and cancel upcoming plans (§2.62). The database policy from `001` still lets a supervisor update `irrigation_plans` directly through Supabase, which would skip the recalculation.
- **Tests:** `IrrigationPlanCancelTest` (database and API, including two concurrent cancels), `PlanDaysTest`.


---

---

### 2.58 MQTT Bridge (`backend/.../mqtt/`)

For field gateways that speak MQTT instead of HTTP. A standalone program (no Spring, like the simulator) that subscribes to a broker and forwards each message to `POST /api/v1/ingest`. It only translates: validation, deduplication and storage stay in the server, and server authentication is unchanged. The broker (for example Mosquitto) is run by the farm and is not part of this repository.

- **Topic:** `bumi/<device serial>/readings`. The payload is the ingest request body, `{"readings":[{"channel","ts","value","unit","seq"}]}`. `deviceSerial` may be left out; the bridge takes it from the topic. A different serial is passed on and rejected by the server (`device_mismatch`). A `null` value stays missing, never zero.
- **Device keys:** a `serial=key` properties file on the bridge host (`mqtt-keys.properties`, git-ignored). Keys never travel over MQTT. The file is read at start, so restart the bridge after adding a device.
- **Delivery:** QoS 1 with a persistent session and fixed client id. A message is acknowledged only after the server answered, so messages wait at the broker while the bridge is stopped. While the server is unreachable or answers 5xx, 408 or 429 the bridge retries with a growing wait (1 s doubling to 60 s). A resend is safe because ingest is idempotent.
- **Dropped and logged:** unknown device, wrong topic, unreadable payload, and any other 4xx (for example a wrong key or a batch over `max_batch`). Rejected readings inside an accepted batch are logged too.
- **Limits:** messages are forwarded one at a time, so a long outage for one device holds up the rest. The broker's own queue limit applies (Mosquitto keeps 1000 queued messages per client by default; raise `max_queued_messages` if outages can be longer). Publishers must use QoS 1 for messages to be kept. GPS positions are not bridged yet.
- **Run:** `mvn -q compile exec:java "-Dexec.mainClass=com.bumi.agropastura.mqtt.MqttBridgeMain" "-Dexec.args=--keys=mqtt-keys.properties --broker=tcp://localhost:1883"` in `backend/`. Optional `--ingest=<url>`, `--client-id=<id>`; broker login through `MQTT_USERNAME` / `MQTT_PASSWORD`.
- **Library:** Eclipse Paho MQTT v3 client.
- **Tests:** `MqttBridgeTest` (translation, drop and retry rules), `MqttBridgeMainTest` (subscribe and acknowledge order against an in-test stand-in broker). Not yet tried against a real broker.

### 2.59 Fire Watch (`045_fire_watch.sql`, `backend/.../fire/`, web, mobile)
Early warning for dry-season fire: nearby satellite hot spots, days without rain, and patrol rounds with proof.

**Not yet verified:** on the user's instruction, tests stopped after the schema and dry-day rule (7 of 7 passed). Everything else only compiles / analyzes; it has not been run end to end, and `RainSyncTest` is written but never passed. The FIRMS column names were not checked against NASA's attribute table (the site refused automated reading); the parser reads by header name and records a failure if they differ.

- **Dry days.** An hourly job stores each farm's daily rain from Open-Meteo (first run backfills 60 days). A measured field reading in any zone also counts and can only make a day wetter. A dry day has less than 1 mm. The count runs back from yesterday in the farm's time zone; a day with no data stops it and shows "at least N". Levels: normal below 7 days, watch from 7, high from 14 (our own defaults, not an official standard). Reaching high raises one farm-level `FIRE_DRY_SPELL` alert per dry spell; rain resolves it.
- **Hot spots.** Every 3 hours the server asks NASA FIRMS (VIIRS S-NPP, NOAA-20, NOAA-21 near-real-time) for detections and keeps those within `bumi.fire.radius-km` (10) of the farm point, with distance and compass direction. New detections that are not low confidence raise one critical `FIRE_HOTSPOT` alert per farm per day. A hot spot is never called a confirmed fire. Set `BUMI_FIRMS_MAP_KEY` (free, https://firms.modaps.eosdis.nasa.gov/api/map_key/); without it the screens say the feed is not set up and the rest still works. A failed fetch keeps older results and says so.
- **Patrols (phone).** Home shows a fire watch card when field operations is on. Fire watch screen: Start patrol, Add stop wherever the crew stands, Finish. Each stop takes GPS automatically (or is saved as "no location"), five yes/no questions that must all be answered (smoke or fire seen, dry fuel, fire break clear, water source usable, people burning nearby), a note and up to 3 photos. "Smoke or fire: yes" needs a photo or note and raises a critical alert once synced; there is no push message. Everything queues offline with phone-made ids, so resending is harmless; photos wait for their stop. An unfinished patrol survives a restart.
- **Web.** New "Fire watch" menu (one farm at a time): dry days, risk level, hot spot count and last update, map and table of hot spots, patrol list, and a patrol's stops with map, answers, notes and photos. The web does not create patrols.
- **API** (`/api/v1/farms/{farmId}/fire`, field operator and above, needs the field operations module): `GET summary`, `GET patrols`, `GET patrols/{id}`, `POST patrols`, `POST patrols/{id}/stops`, `POST patrols/{id}/finish`. Photos use the existing upload with subject `fire_stop`. Users can only read the new tables (RLS); the backend writes.
- **Settings:** `BUMI_FIRE_ENABLED` (default true), `BUMI_FIRMS_MAP_KEY`, `BUMI_FIRMS_URL`. Open-Meteo's free tier is for non-commercial use.
- **Migration:** numbered 045, after `044_irrigation_plan_cancel.sql`.
- **Map colours:** the fire map marker colours are kept in `frontend/src/theme/colors.ts`, like every other colour in the web app.

### 2.60 Moving Things: Animal Collars and Tractor Tracker (IoT simulator part 3)
The farm map now shows where the cows and the tractor are, and warns when a cow leaves its paddock. Positions come from simulated devices that send like real ones; there are no real devices yet.

- **Devices:** two new types, `ANIMAL_COLLAR` (fix every 60 s) and `TRACTOR_TRACKER` (every 30 s). Both also report battery once an hour. A collar is attached to one animal, a tracker to one tractor or vehicle in the equipment list. Trackers do not appear on the Sensors screens.
- **New door for positions:** `POST /api/v1/ingest/positions` with the same device key header and size limit as readings. Each fix has serial, time, latitude, longitude and accuracy. A fix is refused (with a reason) when the serial does not match the key, the device is not a tracker, time or position is missing or out of range, or the time is in the future. Sending the same fix twice is counted as a duplicate, not stored twice.
- **Storage:** table `device_positions` (migration `041_iot_positions.sql`), append-only: rows cannot be changed or deleted, one row per device and time.
- **Reading:** `GET /api/v1/farms/{farmId}/positions` gives each tracker's name, latest fix, battery, a "stale" mark (no fix for 15 minutes) and an "outside" mark. `GET .../positions/{deviceId}/track` gives today's path.
- **Paddock alarm:** alert `PADDOCK_EXIT`. A cow must be seen inside the paddock before the alarm can arm; three fixes in a row outside raise it, three fixes back inside resolve it, and all three must be from the last 15 minutes. A fix with accuracy worse than 100 m is ignored. A person can resolve it by hand. It is checked when fixes arrive and by a sweep every 5 minutes. A failure in the alarm never loses the positions.
- **Web map:** cow and tractor markers (grey when stale, warning colour when outside). Tap one for name, last seen, battery, paddock warning and today's trail. A checkbox hides them. Updates every 15 s while the page is visible. The alert sentence is in English or Indonesian.
- **Phone map:** the same markers, card and trail, with an "Animals & tractors" switch in the layers sheet. Online only: offline it says "Positions need a connection" instead of showing old places as current.
- **Card details:** the battery volts follow the app language (`4,1 V` in Indonesian). If today's trail cannot be loaded, for example after a collar is taken off, the markers still update.
- **Simulator:** cows graze inside a 100 m square and move little at night; the tractor drives from the shed and works the field 07-11 and 13-16. `full_farm.yaml` has five collars (`SIM-COL-01` to `05`) and one tracker (`SIM-TRK-TR01`). `--mode=live --escape=SIM-COL-01` walks that cow out of the paddock 5 minutes after start for 20 minutes, to show the alarm. A random collar fault is either offline or escape.
- **Local demo data:** `supabase/seed/012_gps_iot_devices_seed.sql` (a pasture paddock, five cows, the six devices). Loaded by the scratch database only with `BUMI_SIM_FARM=1`. Its device keys are public dev keys: never load it in production.
- **Not checked yet:** the last test runs were skipped on request. Backend and simulator code compiles and the demo data loads, but the full backend suite has not passed since the simulator was written, nothing was run after merging `main` (web build and phone analyze are clean), and there was no end-to-end run, browser check or phone check.

### 2.61 Qurban Planner (`046_qurban_planner.sql`, livestock API, web Livestock page)
Planners can set an Idul Adha target date and species, then compare active registered animals against required age and projected weight.

- **Persisted plans.** `lvs_qurban_plans` stores plan name, target date, species, minimum age, minimum weight and assumed daily gain (`adg_kg_day`). Plans are farm-scoped and listed newest target date first.
- **Age fit.** Age is measured in completed calendar months on the target date. A missing birth date leaves age unknown and prevents a fit result.
- **Weight projection.** The latest individual weighing in kg, dated on or before the earlier of the farm's current day and the target day, supplies the baseline. Projected weight = measured weight + assumed gain × days from weighing to target. Group averages are never substituted. Weight and age checks are planning estimates, not health or Qurban certification.
- **Buyer reservation.** Supervisors and above with the livestock scope can reserve eligible animals in current plans and cancel reservations. `lvs_qurban_reservations` stores the buyer name and optional contact; contacts are not exposed through direct user DB reads. One active hold per animal per plan is enforced by a partial unique index. Cancellation frees the spot without deleting history.
- **Web UI and API.** Select a farm and open Livestock to create or view a plan, see weighing dates, compare projected weights and manage buyer holds in English or Bahasa Indonesia. The livestock module must be enabled. Under `/api/v1/farms/{farmId}/livestock/qurban`, `GET/POST /plans` lists or creates plans, `POST /reservations` holds a candidate and `POST /reservations/{id}/cancel` releases the hold.

### 2.62 F2 Irrigation Schedule and Optional Weather Inputs (web and phone)
- **Plan entry:** supervisors can leave a plan unscheduled or enter a line linked to the selected zone, a farm-local start time and a duration together. The time is sent without a device time-zone conversion. Creating a plan on the phone still uses the offline queue. A plan never counts as applied water.
- **Upcoming plans:** open Field Setup > Irrigation plan on web or Field Ops > Upcoming irrigation plans on phone. The list shows zone, line, date, time and planned depth. The web also narrows the list to a selected zone. `GET /api/v1/farms/{farmId}/irrigation-plans?upcoming=true` returns only `planned` rows dated today or later in the farm's time zone, earliest date first. The unfiltered read retains history.
- **Cancellation:** supervisors confirm with a non-blank reason, up to 500 characters. Both clients use the existing audit and recalculation endpoint (§2.57) and refresh the list after success. Phone viewing and cancellation require a connection.
- **Daily readings:** minimum air temperature, mean relative humidity and next-day forecast ET0 accept a measured or estimated value, including zero when valid. Untouched web fields and blank phone fields preserve existing data; on web, clearing an existing value explicitly marks it missing. The web API types include these reading groups, snapshot module version and closing surface depletion.
- **Verified pre-existing foundations:** F2 salinity and hydraulics engines and localized alerts already existed. F4 can reuse crop scouting's EC/pH/DO observations and the fertilizer and soil-test APIs; F5 can reuse herd, weighing and feed logging and inventory; F6 can reuse cold-room setup and sensor history; F7 can reuse fertilizer cost and nutrient records. Those inputs do not implement the F4–F7 calculation modules.
- **Validation:** focused web and Flutter tests passed, as did the changed web entrypoints' type check and Flutter analysis. The API integration test for the upcoming filter needs the seeded scratch database; live end-to-end behavior has not been verified.

### 2.63 Oil Palm Harvest (Panen) (`047_oil_palm_harvest.sql`, `backend/.../palm/`, web, mobile)
- **Database (`supabase/migrations/047_oil_palm_harvest.sql`):**
  - Added nullable `planting_year` (`1950..2100`) and `target_rotation_days` (`1..60`) on `blocks` (mapped in `Block.java`).
  - Added append-only `palm_harvest_entries` (`forbid_mutation()` trigger, RLS read-only `field_operator+`, composite `(block_id, farm_id)` and `(zone_id, farm_id)` FKs, indexes on `(farm_id, harvest_date desc)` and `(farm_id, block_id, harvest_date desc)`).
  - Client-generated `id` enables safe offline idempotent retries. Optional `total_weight_kg`, `unharvested_bunches`, `uncollected_bunches`, `loose_fruit_loss_kg`, `harvester_name`, and `note` stay `NULL` when unrecorded — never coerced to `0`. Observed `0` bunches or `0` losses are valid.
- **Pure Math & Zero-vs-Missing Integrity (`PalmHarvestMath.java`):**
  - **ABW / BJR (`kg/bunch`):** divides summed `total_weight_kg` strictly by bunches from **weighed entries only**, so unweighed entries never dilute average bunch weight.
  - **Yield (`t/ha`):** `totalWeightKg * 10 / areaM2` (`null` when weight or positive area is missing). For planting-year cohorts and farm totals, yield aggregates strictly across blocks that have **both** weighed kg and positive area.
  - **Harvest rotation:** deduplicates distinct harvest dates in the selected period to compute `avgRotationDays` and `latestRotationDays`; computes `daysSinceLastHarvest` from all-time latest harvest `<= to` and flags `rotationOverdue` when `daysSinceLastHarvest > targetRotationDays`.
  - **Losses & Loss %:** `totalBunchLosses = unharvested + uncollected` (`null` if both unrecorded); `lossRatePct = totalBunchLosses * 100 / (harvestedBunches + totalBunchLosses)`.
  - **Planting-year cohorts:** ascending `byPlantingYear` aggregation with unassigned (`null`) blocks grouped last.
- **Backend API (`PalmHarvestController.java`, `PalmHarvestService.java`, `PalmHarvestDtos.java`):**
  - Gated by `crop_plantation` tenant module; writes also require `crop` scope.
  - `GET /api/v1/farms/{farmId}/palm-harvest/blocks` (`field_operator+`)
  - `POST /api/v1/farms/{farmId}/palm-harvest/blocks/{blockId}/profile` (`supervisor+`, updates `plantingYear`, `targetRotationDays`, optional `areaM2`)
  - `GET /api/v1/farms/{farmId}/palm-harvest/entries` (`field_operator+`, optional `blockId`, `from`, `to`, `limit`)
  - `POST /api/v1/farms/{farmId}/palm-harvest/entries` (`field_operator+`, atomic `Idempotency-Key` support via `IdempotencyService.executeAtomic`)
  - `GET /api/v1/farms/{farmId}/palm-harvest/summary` (`field_operator+`, defaults to last 90 days in farm timezone)
  - DTOs registered in `ContractTest.java`.
- **Web UI (`frontend/src/components/PalmHarvestPanel.tsx`, `frontend/src/lib/palmHarvest.ts`):**
  - Added **Palm harvest / Panen sawit** navigation view (`AppShell.tsx`, `App.tsx`, `Sprout` icon, single-farm scope).
  - Date-range filter + 5 KPI cards (Total bunches, Weighed FFB t, ABW/BJR kg, Yield t/ha, Bunch losses + loss rate %; missing values display `—`).
  - 3 tabs: **By block** (yield, ABW, losses, rotation avg/latest, overdue badge, inline `supervisor+` block profile editor), **By planting year** (cohort table + Recharts yield bar chart), and **Harvest log** (idempotent panen entry form keeping blank optionals `null` + recent entries table).
  - Full 65/65 EN/ID localization parity (`en.ts`, `id.ts`).
- **Mobile UI (`OpsAction.palmHarvest`):**
  - Offline caching of farm blocks (`palm_block` via `api_client.dart` + `field_work_controller.dart`), append-only sync policy (`sync_engine.dart`).
  - New **Oil Palm Harvest / Panen Kelapa Sawit** tile inside `FieldOpsLauncherScreen` (`crop_plantation` + `crop` scope) opening `OpsScreen` with `TriStateNumberField` for optional weight & loose-fruit losses and `0`-valid integer fields for bunch counts & unharvested/uncollected losses. Mapped in `SyncSheet` and `ProfileScreen`, full EN/ID ARB parity.
- **Verification:**
  - `PalmHarvestMathTest` (direct `javac`/`java` JUnit runner, 5/5 passed). Note: full `mvn test` currently blocked on `feat/new-web-menus` by 8 pre-existing compile errors in unrelated uncommitted `InputService.java` and `CropOpsService.java`.
  - Frontend: `PalmHarvestPanel.test.tsx` (3/3 passed), `tsc -b && vite build` passed, `palm.*`/`nav.palm` EN/ID keys 65/65 match. (Pre-existing branch failures: `theme.test.ts` on `FireMap.tsx`, `i18n.test.ts` 4 non-palm key diffs.)
  - Mobile: `flutter gen-l10n` & `flutter analyze --no-pub` 0 issues; EN/ID ARB parity 621/621 match (`palm_harvest_test.dart` added; `flutter test --no-pub` currently blocked on this host by Dart 3.12 vs `pubspec.yaml` `^3.14.0`).

### 2.69 API Description (OpenAPI) and README
Developers can read every API route without reading the Java code.

- **Made from the code:** the `springdoc` library builds the description from the controllers (181 operations when added), so it follows new routes by itself.
- **Off by default:** set `BUMI_API_DOCS=true` to serve it at `/v3/api-docs` and as a page at `/swagger-ui.html`. Both then open without login, so keep it off on a server strangers can reach. The API calls still need their login.
- **Logins shown:** every route takes a Supabase user token, except the two device ingest routes, which take `X-Device-Serial` and `X-Device-Key`.
- **Saved copy:** `docs/api/openapi.json`. `OpenApiTest` fails when the saved route list falls behind; run it with `BUMI_WRITE_API_DOCS=1` to rewrite the file.
- **README:** rewritten to cover database, backend, web, phone, API description, simulator, MQTT and tests.
- **Not checked yet:** `OpenApiTest` and `OpenApiOffTest` were written but not run (tests skipped on request). The server was started once with the docs on: the description and page answered, and a farm route without login was refused. The "off by default" state was not tried.

---

### 2.64 Equipment Service Reminders (`049_equipment_service_intervals.sql`, equipment API, phone)
Supervisors and above can configure one reminder interval per equipment unit from the phone's Equipment screen: engine hours for metered equipment, or days for any unit (including facilities). Choosing "No reminder" clears the interval. Server validates interval values, role, farm scope, facility meter limits and retired status. `POST /api/v1/farms/{farmId}/equipment/{id}/service-interval` requires `Idempotency-Key`; retries replay the original baseline instead of resetting it.

When interval is saved, baseline starts at the device-recorded setting time and server-derived engine meter at that time; future clock values are rejected. Later maintenance log resets baseline to its observed time and meter (or latest known meter at that time). Equipment list returns cadence and baseline fields; phone caches them with equipment, computes due state offline, and shows due units under **My Work** with current meter/threshold or due date. New settings queue through existing offline sync path. All new UI text is localized in English and Bahasa Indonesia. Reminders are advisory and do not create or command work.

**Verification:** frontend production build and targeted Dart analysis passed. Flutter widget tests could not run on this host: installed Dart 3.12 cannot compile app's required Dart 3.14 language version. Backend tests were not run because Maven and a Maven wrapper are unavailable.

---

### 2.65 F2 Field Setup Inputs and Actual Irrigation Time
- **Web > Field Setup:** supervisors enter lab soil saturation-extract EC (`EC_e`, dS/m) by zone and sample date, with source, quality and optional notes. This uses the existing soil-test API and does not treat bulk probe EC as a lab result.
- **Irrigation line attributes:** managers select a line linked to a farm zone and add an effective-dated version with the irrigation method and optional wetted fraction, water EC (`EC_w`) and nominal pressure. Blank measurements stay unknown; measured zero water EC stays zero.
- **Power setup:** managers register supplies and initial watt limits, add later limits by effective date, and record a farm pump's rated watt load against a supply. These records feed capacity checks; they do not command equipment. Web forms and help are in English and Bahasa Indonesia.
- **Actual irrigation (web and phone):** optionally send `startTime` on the selected `eventDate` to `POST /farms/{farmId}/irrigation-events`. The API resolves it using the farm time zone, not the device time zone, and still accepts `startedAt` instead. Unknown time stays blank, ambiguous or nonexistent local times are rejected, and recording on the phone still queues offline.
- **Validation:** focused web and Flutter tests passed, and the web production build passed. Backend tests could not run because an unrelated equipment controller change does not compile.

### 2.66 Phase 3 Bridge Infrastructure (`039_phase3_bridge_infra.sql`)

Advisory only: nothing here controls a pump or valve. Nothing stored is deleted or compacted.

**Hydraulic links and alerts on the network**
- A pump, manifold, water source or zone can be linked to at most one hydraulic node per farm (partial unique index on `hydraulic_nodes (farm_id, linked_table, linked_id)`). `hydraulic_edges.linked_irrigation_line_id` stays non-unique: one line spans several edges. The migration backfills unlinked rows only from exact entity codes and the line link tables, never from geometry.
- `GET /api/v1/farms/{farmId}/gis/hydraulics/network` returns live (`OPEN`/`ACKNOWLEDGED`) alerts on each node and edge (`HydraulicAlertProjector`). `CLOGGED_LINE`, `PIPE_BURST_LEAK` and `SUSPECT_CLOG_OR_LEAK` go to the edges of their line and the zone intakes reached (a zone's own suspicion marks that zone only). `PUMP_CAPACITY_EXCEEDED` goes to the pumps it names; `POWER_CAP_EXCEEDED` names a supply, so its pumps are looked up from `pump_power_versions`.
- Web: the Irrigation Network panel lists "Active alerts", and the map draws affected edges and nodes in the severity colour while the panel is open (EN/ID).

**Domain events outbox (`backend/.../events/`)**
- `DomainEventPublisher` appends to `domain_events_outbox` inside the caller's transaction (it refuses to run without one). The same event type and aggregate id is stored once (`idempotency_key`).
- `OutboxDispatcher` runs every 15 s (`bumi.outbox.enabled`), takes up to 100 due rows with `FOR UPDATE SKIP LOCKED`, and delivers each in its own savepoint. `domain_event_consumptions (event_id, consumer_key)` stops a consumer running twice. A failure backs off 30 s, doubling, and after 5 attempts the row is `failed` with `last_error`.
- Events: `FERTILIZER_CREDIT_POSTED`, `INVENTORY_ISSUED` (one per ledger row), `HARVEST_RECORDED`, `LIVESTOCK_EVENT_RECORDED` (every insert path). The only consumer today is `audit.log`.
- Both tables are backend only: row level security on, no policy. Events flow forward only; a consumer must never trigger an upstream calculation.
- The scheduler pool is 10 threads.

**Intraday telemetry write skipping**
- A 15-minute job for `telemetry.health` or `telemetry.dewpoint` on the current day stores no run, input refs or result when the latest accepted result of the day (same calc config) is unchanged and the alert plan would open, resolve, re-open or re-grade nothing. The job is `done` with `run_id` null.
- Ignored when comparing: `evaluatedAt`, `minutesSinceLastSeen`, `lastReceivedAt`, `provenance.closedHoursUntil`, `provenance.batteryWindow`, `provenance.featureIds`; `batteryRunwayDays` is compared in whole days.
- Always stored: the first run of a day, closed days, requested (non-job) runs, any change, any alert transition. Incomplete results are never latest-accepted, so they are stored every tick.
- Live alerts keep a current message ("no telemetry for N min"), but `occurrence_count` now counts stored runs, not ticks.
- Device health treats a later skipped job as confirming the stored battery result, so it does not expire after one hour.

**Organization calc configs**
- `ConfigResolver.resolve(module, date, organizationId)` (and `resolveForFarm`): latest `effective_from` on or before the date wins; on the same date the organization's row beats the global one; then the higher version. A newer global default therefore replaces an older override. Version numbers are unique per organization scope.
- A config naming a module version the build does not have returns `409` with code `UNREGISTERED_MODULE_VERSION`; a calc job is `failed` on the first attempt.

**Trace drawer**
- `GET /api/v1/farms/{farmId}/calculations/runs/{runId}` (`field_operator` and up; another farm's run answers `403`): module, version, subject, date, status, outputs, flags, completeness, trace version, trace steps and input refs, for water balance snapshots and for every other module's results.
- Web: `TraceDrawer` opens over the current screen from the water value in Dashboard and Zones, and from the water status in the Digital Twin and Flora tables. Zone summaries carry `latestRunId`; twin and flora zones carry `runId`.

### 2.67 Compliance Locks: Pre-Harvest Interval and Late-Recorded Withdrawal (`040_compliance_locks.sql`)

Advisory and record gates only. No treatment, harvest or livestock event is ever changed or deleted. All day checks use the farm's calendar (`farms.timezone`), both ends included.

**Crop treatments**
- `POST /api/v1/farms/{farmId}/zones/{zoneId}/treatments` (`field_operator`+, `crop` scope, `Idempotency-Key`): product, time applied, `phiDays` (required, 0 to 3650), optional inventory item and notes. The server stores the farm-local `applied_date` and `phi_until_date`. `GET` returns the treatments and `activePhiUntilDate`. Zone summaries carry the same date.
- `crop_treatments` and `compliance_conflicts` are append-only, readable by farm members, written only by the backend. `harvest_reports` stays immutable; a harvest inside an interval is linked in `compliance_conflicts`.

**Harvest gate**
- A harvest inside an interval sent without `X-Client-Platform: mobile` answers `409` with code `PHI_HOLD_ACTIVE`, `phiUntilDate` and `treatmentId`.
- From mobile (offline sync) it is stored (`201`), linked, and raises `CRITICAL` `PHI_CONFLICT_ON_HARVEST`. A retry of a stored harvest always succeeds.
- A treatment that arrives after the harvest raises `CRITICAL` `RETROACTIVE_PHI_CONFLICT`. Harvest and treatment of one zone are serialised.

**Late-recorded livestock withdrawal (`WithdrawalAuditService`)**
- When an event with withdrawal days is recorded, the herd's `output`, `sale`, `cull` and `transfer_out` events inside the period are found, following moved heads into receiving herds, including through further moves. Later produce, sales, culls and moves are checked against earlier treatments too, so records on a receiving herd are caught in any order.
- One `CRITICAL` `RETROACTIVE_WITHDRAWAL_CONFLICT` per treatment, with `eventIds` and `downstreamGroupIds`. A resolved alert opens again only if a new event turns up.

**Closing compliance alerts**
- Only a supervisor or above, with a non-blank reason. Calculation runs skip them and a database trigger refuses a system close.

**Mobile**
- New "Crop Treatment (Spray)" field action, queued offline and sent in zone order before later harvests. The harvest form warns while an interval runs, from the cached zone date or a treatment still queued, and still saves.

**Web**
- Hold badge on the zone list and zone header, a "Crop treatment" form in Field Setup, and words for the new alert codes (EN/ID). Resolving a compliance alert needs a note.

### 2.68 Pen Heat Stress and Stocking Density (`042_fauna_thi_stocking.sql`, `fauna.thi@1`, `fauna.stocking@1`)

Two advisory checks per livestock pen. They never control fans or misters and are not a veterinary diagnosis. **Every threshold is a placeholder pending veterinary and husbandry review.**

**Data**
- Pens can be calculation subjects (`herd_pen`). `livestock_pens.area_m2` is optional. An unknown area stays empty and makes the stocking check incomplete.

**Heat stress (`fauna.thi@1`)**
- Per closed hour, from the pen climate sensor: $THI = (1.8T+32) - (0.55-0.0055\,RH)(1.8T-26)$. At 30 °C and 70 % RH it is 81.38.
- The most heat-sensitive species in the pen sets the mild and critical lines (cattle 72/80, buffalo 74/82, goat 75/83, sheep 74/82, pig 74/82, poultry 72/78).
- One valid hour can raise an alert. A finished day clears a heat alert only with at least 12 valid hours. A running day never clears one.
- `fish`, `other`, or no valid hour: the run is incomplete and decides nothing. An emptied pen clears its heat alerts.

**Stocking (`fauna.stocking@1`)**
- Each group uses a share of the floor: head against head/m², or (poultry) head x average weight against kg/m². The shares of all groups add up.
- From 0.90 it warns (`OVERCROWDING_WARN`), from 1.05 it also asks to split (`BATCH_SPLIT_DUE`).
- Defaults: cattle 0.25 head/m², buffalo 0.20, goat and sheep 0.67, pig 1.0, poultry 30 kg/m².
- A group's weight is its latest group weighing. Single-animal weighings are not used.

**History**
- A past day uses the pen, head count and weight of that day, not of today. A group registered later is left out unless it has events by then.

**When it runs**
- Heat: every 15 minutes for today, and once after 01:00 for yesterday. Late sensor data re-runs it.
- Stocking: once after 01:00 for yesterday; at once after a new group, a new measured pen or an area change; and after any herd event, for every day from the event date (up to 60 days, then `RECALC_WINDOW_EXCEEDED`).

**API**
- `POST /pens` takes `areaM2`; `PATCH /pens/{penId}` sets it (supervisor and up). `GET /pens/analytics` gives each pen's latest results with `runId` for the trace drawer.
- Web and mobile show the four alert codes in English and Indonesian. The web herd screen does not show pen analytics yet.

### 2.69 Web Operations Menus
- **Navigation and Today:** Added dedicated sidebar views for Today, Alerts, Irrigation, Crops, Livestock, Work, Reports, and morning rounds while retaining existing Zones, Map, Sensors, Devices, Inventory, Fertilizer, Setup, Team, Palm, and Qurban views. Today combines missing zone readings, irrigation plans awaiting approval, incomplete runs, overdue work, open alerts, and upcoming crop stages; queue entries link directly to the relevant record or workflow.
- **Alerts and irrigation:** Alerts now span all farm scopes and include farm-level and resolved history, with farm, status, severity, date filters, and named actors. Irrigation view filters planned, completed, and advised water by month and zone. Field operators can submit plans in `pending_approval`; only supervisor approval makes a plan active, and cancellation remains audited.
- **Crops:** Added crop scouting and harvest entry, yield summaries, lifecycle stage timelines, and per-stage duration inputs. Forecasts follow only explicitly ordered crop lifecycle stages and configured durations; profiles without that order intentionally show no forecast.
- **Livestock and work:** Livestock view now combines animal registry, breeding records, individual/group weighings, ration planning, feed issue through inventory, grazing entry/exit, and performance metrics; existing pen, group, and quarantine workflows remain in Work, and Qurban planning stays available. Work supports creating, assigning, starting, completing, and cancelling orders, plus equipment logs. Reports view publishes bilingual templates, reads submitted reports, and loads authenticated photo attachments.
- **Morning round and navigation:** Morning round uses farm-local dates/time zone, submits zone readings, reports partial failures and incomplete calculations, and prints a one-zone daily sheet. Ctrl/Cmd+K searches zones, devices, inventory items, and map places; query/hash deep links preserve selected records from search, alerts, and QR targets.
- **Analysis and inventory:** Added side-by-side moisture comparison for up to four zones and localized plain-language explanations for field terms. Inventory now displays movement history and stock by bin and exports CSV with formula-injection escaping. Zone, device, alert, and snapshot lists support filters/pagination; snapshot history highlights stale periods associated with `RECALC_WINDOW_EXCEEDED`.
- **Responsive Today queue:** KPI cards and action groups use theme tokens, wrapping links, and single-column touch targets on narrow screens; queue labels remain readable without horizontal overflow.
- **Data contracts and localization:** `048_web_menu_operations.sql` adds irrigation approval state and configured crop-stage durations. Livestock block lookup is farm-scoped and guarded by the livestock module; web forms use existing livestock APIs for animal, mating, weight, ration, feeding, grazing, and performance data. New UI labels exist in English and Bahasa Indonesia; farm-local date formatting avoids UTC-day drift.
- **Validation:** Frontend production build and backend Java 21 compile passed. Earlier focused device, date, and localization checks passed (20/20); the earlier theme check flagged hard-coded colors in unchanged `FireMap.tsx`. Final validation was compile-only; runtime and migration checks are deferred.

## 3. Current Half-Built / Partially Wired Status

Found by reading the code on `46528e2`. Nothing in this section was reproduced by running the apps.

### 3.1 Built on the server, missing a screen
- **No way to create the basics.** There is no API or screen for organizations, farms, members and their scopes, blocks, zones, crop batches, pumps, manifolds or irrigation lines. A new customer can only be set up with SQL. This is the biggest product gap.
- **Water and salinity (F2):** soil tests, line attributes and power setup have web forms; phone forms and salinity, line and capacity results screens are still missing. Actual irrigation start can be logged on both clients (§2.65); plans can be scheduled, listed and cancelled (§2.62).
- **Livestock and field operations:** web now provides animal registry, mating, weighing, ration/feed, grazing, quarantine, pen/group, work-order, equipment-log, and report-template/read screens (§2.66). The setup wizard, team invitations/scope editing, and audit-log screen remain absent.
- **Fertilizer:** a reserved sale cannot be dispatched from the web.
- **Phone:** no water balance, recommendation or calculation trace; no work order create or assign; no device health.
- **Map:** several client calls (hierarchy, assets, water sources, terrain history, satellite history and upload) are not used by any screen.

### 3.2 Scaffolded only
- `calculation_results` is used by the telemetry, hydraulics and salinity modules; `water_balance` keeps its own snapshot table. `water_balance@1` emits Trace v1.
- `species_profiles` and `product_profiles` are seeded or empty tables waiting for the livestock and cold-chain modules.
- `domain_events_outbox` has no writer and no publisher.
- Module switches `water_iot`, `health_biosecurity`, `ag_business` and `post_production` turn nothing off, and no API changes any switch.
- Uploaded attachments cannot be downloaded.

### 3.3 Known bugs and risks (fix before real use)
**Urgent**
1. **Placeholder agronomy goes live on 1 January 2027.** `032` to `034` hold made-up crop, soil and threshold values.
2. **Permission scopes are not checked everywhere.** Water, IoT, map, field-operation, sensor and place APIs check role only, so a user limited to livestock can still post irrigation data.
3. **Unsent phone records have no owner.** If another person signs in on the same phone, the first person's queue is sent under the second person's account.
4. **A partly filled daily reading replaces the whole day**, including imported or earlier values, because blanks are sent as missing.

**Phone**
- Zones and alerts download only at online sign-in and only for the first farm, so Home can show "Healthy" from old data.
- Alerts resolved elsewhere never leave the phone's list.
- Discarding a refused item takes one tap, and its photos stay queued forever.
- No retry timer and no sync when the app is resumed. One failing download stops the later ones.
- Failed alert actions show no message. Login says "invalid credentials" even when the server is unreachable.
- Language and chosen farm are forgotten after restart. Home always says no weather reading was recorded.

**Web**
- Daily input defaults to the UTC date, so early morning in Indonesia shows yesterday.
- In chained forms, changing the parent (zone, batch) keeps the old child value hidden and still sends it.
- Switching zones quickly can show the other zone's history or alerts.
- Any server error shows "Offline", and one farm's failure blanks the "All farms" view, with no retry button.
- Some text stays in English or as raw codes (trace fields, meter role, run status, two map placeholders).
- Dialogs do not trap keyboard focus.

**Server and operations**
- A request retried at the same moment can write twice (the key is claimed after the work).
- No rate limit, also on device ingest. No retention rule for raw telemetry.
- Attachment content is not checked to be a real image, has no size quota per user, and lives on the server's local disk.
- One farm with a bad time zone text could stop a scheduler loop for the others (not reproduced).
- Terrain and satellite workers could retry a broken run forever (not reproduced).
- No CI, no deployment files, no backup plan, no monitoring.

### 3.4 Work on branches, not merged
`037` to `042` are now all present on `merge/open-branches`: `037` and `038` (§2.50, §2.51), and on 26 December 2026 the phase 3 bridge, compliance locks and pen checks (`039`, `040`, `042`, §2.66 to §2.68), followed by the fire map colour and tracker fixes from local `main`. The backend and its tests compile and the web type check passes. **No tests were run**, and the phone app was not analyzed because the Flutter SDK on the build machine is older than the app needs.

**Migration order:** `013` to `018` and `024` to `029` are no-op placeholders. Never put real changes in a reserved file. When adding these placeholders or real migrations `039`, `040`, and `042` to a database that already applied a higher version, Flyway needs out-of-order migrations allowed and the Supabase CLI needs `db push --include-all`.

Still not merged:

| Branch | Adds | Before merging |
|---|---|---|
| `feat/harvest-reconciliation` | harvest reconciliation tables and calculations (`042`) | service code is uncommitted; renumber, `042` is taken |
| `feat/fertilizer-follow-ups` | plan document; code in progress | code is uncommitted |
| `feat/phase4d-ration` | ration module (`043`) | uncommitted |
| `feat/flora-npk` | NPK balance (`043`) | uncommitted; one of the two `043` files must be renumbered |
| `feat/vaccination` | vaccination and movement | uncommitted |

## 4. Todo List & Recommendations

Ordered from most to least pressing. Finished items are removed from here and described in §2.

### P0: fix before real use
Bugs and safety gaps from §3.3. Do these first.
- [ ] **Biometric unlock:** open the offline session with fingerprint or face instead of typing the PIN.
- [ ] **Phone queue ownership:** store the user id on every queued record, never send another user's records, and offer to export the queue before a sign-out that would delete it.
- [ ] **Check permission scopes on every API**, not only crop, livestock, equipment, fertilizer and inventory. Add one test per controller.
- [ ] **Safe daily reading:** only send the fields the person filled, or show today's current values first and confirm before replacing them.
- [ ] **Keep phone data fresh:** download zones and alerts on every sync and on farm switch, remove resolved alerts, retry on a timer and on app resume, show "data as of" with pull to refresh.
- [ ] **Web correctness pass:** farm-local default date, clear dependent form values, ignore late responses, show real error text with a Retry button, load farms independently.
- [ ] **Basic protection:** rate limits (login-free ingest first), check attachment content is an image, per-user upload limit, clean up half-finished uploads.

### Release readiness
Needed to run this for a real company.
- [ ] **CI pipeline:** build and test backend, web and phone on every push.
- [ ] **Deployment kit:** container files, sample environment file, step-by-step deploy guide, and migration order rules.
- [ ] **Backups and restore drill** for the database and uploaded photos.
- [ ] **Monitoring:** health endpoint (add Actuator), job backlog, failed jobs, sensor summary lag, error alerts.
- [ ] **Browser and phone end-to-end tests** for the main daily flows.
- [ ] **Run the tests on the merged branch** (backend, web, phone on Flutter 3.50.4 or newer) before it goes to `main`.
- [ ] **Merge the remaining branches** (§3.4) once their work is committed, after giving each a free migration number.
- [ ] **Security & DB hardening (from F0/F1/H1 review):**
  - Drop `idx_telemetry_readings_received`: `idx_telemetry_readings_received_id` (`038`) serves the same queries, and every ingest pays for both.
  - Decide how to correct a config from its own start date. Rows cannot be edited and `038` allows one per start date, so today a fix can only start a day later.
  - Reconcile dual hydraulic schemas (`001` `pumps`/`manifolds`/`irrigation_lines` vs `006` `water_sources`/`hydraulic_nodes`/`hydraulic_edges`).

### Onboarding and administration
So a customer can start without SQL.
- [ ] **Setup wizard:** company, farm (with time zone and location), blocks, zones (drawn or imported), crop batches, pumps and lines.
- [ ] **Team screen:** invite by email or phone number, set role, farms and scopes, switch modules on and off, disable a lost phone.
- [ ] **Getting-started checklist** on the dashboard until the first location, baseline, device and reading exist.
- [ ] **Audit log screen:** who changed what and when, with filters and CSV export.
- [ ] **Org-level profile publishing UI & template cloning:** Admin workflow cloning global templates (`organization_id IS NULL`) into org-owned immutable versions.
- [ ] **Phone + SMS OTP auth (field crew):** Optional SMS OTP sign-in complementing email/password + offline shift PIN grace policy.

### New web menus
Proposed sidebar: Today, Zones, Map, Irrigation, Crops, Livestock, Work, Sensors, Devices, Inventory, Fertilizer, Reports, Alerts, Setup, Team.
Completed web-menu work moved to §2.69.

### Compliance Follow-Ups (after §2.67)
- [ ] **Harvest hold on downstream stock:** quarantine the trace lot of a held harvest so it cannot be packed or sold.
- [ ] **PHI and withdrawal from a product list:** fill `phiDays` and withdrawal days from the inventory item instead of typing them.
- [ ] **Compliance conflict view:** one screen listing held harvests and affected herd events with export for auditors.
- [ ] **Web herd screen:** show withdrawal conflicts on the herd card.

### Fauna Follow-Ups (after §2.68)
- [ ] **Vet review of thresholds:** confirm THI lines and densities per species and farm system (poultry and pig need their own heat index).
- [ ] **Pen area on screen:** set `area_m2` from the web herd screen; today it is API only.
- [ ] **Stale sensor alert:** a heat alert stays open when the pen's sensor is removed; let the health check close or flag it.
- [ ] **Heat forecast:** warn the day before from the weather forecast.

### High Priority — UI Gaps & F0/F1/H1 Hardening
- [ ] **Inventory page follow-ups:** movement history, stock per bin, CSV export.
- [ ] **Search, filter & pagination:** Add filters (farm, status, severity, date range) and pagination across zones, snapshot history, alerts, and devices.
- [ ] **Responsive mobile-first layout & theme polish:** Optimize layout for phone/tablet field use, improve visual hierarchy on `Today`/queue cards.
- [ ] **Per-day staleness indicator:** Surface stale-period markers directly in snapshot history when `RECALC_WINDOW_EXCEEDED` is active (instead of alert `details.staleFrom` alone).

### Phone app
- [ ] **Water card per zone:** last closing soil water and advised millimetres and minutes, with its date.
- [ ] **Still missing today:** zones with no reading and herds with no feeding.
- [ ] **Drafts** for forms and reports that survive the camera or the app being closed, and a "sent today" list with server confirmation.
- [ ] **Prefill** zone and work order from the current task.
- [ ] **Voice notes** on reports and work orders.
- [ ] **Alert detail page** with the zone on the map and a button to create a follow-up task.
- [ ] **Supervisor tools:** create and assign a work order from a zone.
- [ ] **Alert history on mobile:** show the alert audit trail (web has it, §2.37) in the mobile app.
- [ ] **Actor names in alert history:** return the actor's name from the transitions endpoint instead of only the user id.
- [ ] **Mobile stock requests:** material and transfer requests from the field. Needs a backend request endpoint; the existing transfer moves stock immediately and reservations are supervisor-only.
- [ ] **Mobile: resend stock usage by itself:** the server now de-duplicates (§2.43), so a usage whose answer was lost can be resent with its stored key instead of waiting in the sync sheet.
- [ ] **Mobile Phase 5 (part 2) — Basemap & MVT:** PostGIS MVT tiles with `ETag` for large farms, self-hosted farm-bbox PMTiles offline basemap packs (needs a tile data source).
- [ ] **Mobile Phase 5 (part 2) — Push alerts:** configurable push notifications (needs a Firebase/APNs project and a backend sender).
- [ ] **Mobile Phase 5 (part 2) — NFC tags:** same `bumi://v1/{type}/{id}` payload as QR.
- [ ] **Pen QR labels:** add a `pen` type to the mobile scanner and the web labels tab.
- [ ] *(Idea)* **Label sheet sizes:** presets for common sticker paper.
- [ ] **Mobile device test:** run the app on a real Android/iOS phone against a live Supabase login (camera, GPS, offline unlock, reconnect sync).
- [ ] **Unify Ops, slice 2 (web):** Field Ops, Livestock and Equipment screens on the §2.51 API.
- [ ] **Unify Ops, slice 3 (phone):** choice labels, photo viewer, work order target name, report list and detail, real-device checklist.
- [ ] **Unify Ops backend follow-ups (§2.51):** photo download returns 502 not 500 when S3 settings are gone, 404 for any missing S3 object; photo `complete` and work order `updatedAt` in one transaction; refuse retired units as targets; load photo refs for one order only.
- [ ] **Slow-machine test flake:** `AggregationTest.catchUp_failureInChunk2_keepsChunk1Committed` fails when the first chunk takes over the 60 s budget; give the test a longer budget.
- [ ] **Display name editing:** let a member set the name shown to others.
- [ ] **Translate report choice options:** template options (e.g. `pest`, `leak`) show as raw codes; give each option `labelEn`/`labelId`.
- [ ] **Map alert & work order markers:** plot open work orders and alerts directly as interactive pins on top of the satellite zone map. (Zone tap actions are done, see §2.44.)
- [ ] *(Idea)* **Repeat last entry:** one tap to reuse yesterday's feed or reading values.
- [ ] **Mobile bundled typography upgrade:** bundle `Plus Jakarta Sans` and `Fraunces` TTF assets in `mobile/assets/fonts/` (currently `Inter-Variable.ttf` + system serif fallback on Login hero) for 100% exact font parity with web.
- [ ] **Mobile tap-test warning cleanup:** silence `warnIfMissed` hit-test warning in `work_screens_widget_test.dart:147` (`DropdownButtonFormField` label tap offset).

### Language, look and accessibility
- [ ] **Accessibility pass:** keyboard focus in dialogs, confirm before releasing holds or discarding, larger-text and contrast checks.
- [ ] **Check Esri imagery terms** before production use of the satellite basemap, or switch to a licensed source.
- [ ] **`DevicesPanel` & `TraceViewer` polish:** Add loading state and per-farm error isolation (replace all-or-nothing `Promise.all` in `App.tsx`); refresh `now` on an interval for relative `lastSeenAt` and staleness; handle future `lastSeenAt` explicitly (do not show `"just now"`); move inline header styles to `style.css`.

### Scientific calculation roadmap (F2, F4 to F7)
F2 engines (§2.40, §2.41), F2 irrigation planning and reading inputs (§2.62), and F3 (§2.25) are built. What is left:
- [ ] **F2 phone entry forms:** soil tests, line attributes and power supplies. Web forms and actual irrigation start on both clients are in §2.65.
- [ ] **F2 agronomist review:** replace placeholder values in `032`-`034`.
- [ ] **Results screen for salinity, line and capacity checks:** today only their alerts are visible.
- [ ] **F4 — Flora & Horticulture Modules:** Implement `flora.gdd@1`, `flora.vpd@1`, `flora.disease@1`, `flora.npk@1` (two-pool mineral/organic), `flora.yield@1` (FAO-33 per stage), hydroponic nutrient solution balance (`ec_ms_cm`, `ph`, `do_mg_l`), plus minimal fertilizer/manure & lab soil-test entry forms.
- [ ] **F5 — Fauna Modules:** Implement `fauna.thi@1`, `fauna.ration@1`, `fauna.stocking@1`, feature-flagged `aqua.water_quality@1` (Emerson ammonia), minimal herd/weighing/feed-stock entry.
- [ ] **F6 — Cold Chain & Carcass:** Implement `meat.carcass@1` (shrunk LW → HCW → CCW → saleable, mass-balance check), `cold.heat_load@1` (daily & peak pull-down), `cold.storage@1` (compounding `SHRINK_ADJ`, MKT, defrost suppression), `cold.unit_cost@1` (mass-days allocation), minimal lot/cold-room entry.
- [ ] **F7 — Circular & Costing:** Implement `circular.compost@1` (manure → organic N feed into NPK) and `costing.batch@1` (`NEGATIVE_MARGIN`).

### Weather, water and platform
- [ ] **Block rain gauge override:** let a block's gauge stand in for the farm-wide weather import.
- [ ] **Import minimum temperature and humidity too:** `water_balance@2` can use them and Open-Meteo already sends both.
- [ ] **Weather backfill:** fill missed days after an outage or for a new zone (Open-Meteo past days).
- [ ] **Domain Events Outbox publisher worker:** Dispatch pending rows from `domain_events_outbox` for cross-module cascades, ERP exports, and downstream B2B handoffs.
- [ ] **Irrigation Planner & Capacity Check:** Plan state machine (`suggested -> approved | rejected | superseded | cancelled`), auto-suggested plans on stress, start time/duration windows, and pump/power overlap checks (`CAPACITY_UNCHECKED` when unscheduled).
- [ ] **Reports v1 & CSV Audit Exports:** Daily water report, water use per zone, data gaps report, and calculation run audit CSV export.
- [ ] **IoT simulator polish:** keep tank, soil and battery levels across restarts; soil settings per zone; circular average for wind direction; no egg noise at night; quieter aggregation warnings for pen and cold room channels.
- [ ] **Check moving things end to end:** run the full backend, web and phone tests, then the backend with the simulator and `--escape=SIM-COL-01`; expect no rejected fixes, six trackers on the web and phone maps, and one paddock alert that raises and resolves.
- [ ] **Push notification for alerts:** tell the herder on the phone when a cow leaves its paddock.
- [ ] **Old position clean-up:** six trackers add about 10,000 rows a day; keep full detail for some weeks, then thin it.
- [ ] **Tracker setup screen:** attach a collar to an animal or a tracker to a tractor from the Devices screen (today only the API and the seed do it).
- [ ] **Web history for farm-level alerts:** a list of past paddock exits, not only the open ones.
- [ ] **IoT simulator, part 4 (computer vision):** Fake camera detection results first (animal count, crop disease, pests); real model later.
- [ ] **Claim-first keys everywhere:** move readings, irrigation events, plans, baselines, livestock and fertilizer writes to the same one-transaction key handling as inventory (§2.43).
- [ ] **Send refusal reasons to clients:** errors raised with `ResponseStatusException` lose their text (e.g. "not enough unreserved stock"), so web and mobile show only the status.
- [ ] **Edited retries in the other web forms:** `ApiForm` still makes a new key when an entry is edited after a lost reply; use `sendOnce` there too.
- [ ] **Hold and consumer must match:** an issue drawing on a hold may name another consumer than the hold does.

### Map and digital twin follow-ups
- [ ] **Optional External Raster Worker (Phase 4/5 upgrade):** Add Python GDAL/`rasterio` + TiTiler worker container when ingesting full multi-GB GeoTIFF/COG scenes directly from Copernicus GLO-30 or Sentinel-2 STAC endpoints.
- [ ] **Digital Twin Multi-Domain Expansion:** Wire H2 domains (livestock, gardens/hydroponics, inventory, work orders, cost) into `GisDigitalTwinService` once those domains exist. (Same-organization benchmarking is done, see §2.23.)
- [ ] **Benchmark trends over time:** Add a date range to the benchmark so each farm's rank and metrics can be plotted over weeks/seasons (small sparkline per cell), not just one `asOf` date.
- [ ] **Faster benchmark:** Replace the per-farm full twin computation with one aggregate SQL query (or a short cache keyed by `(farmId, asOf)`) so organizations with more than 25 farms can be compared without a cap.
- [ ] **Benchmark CSV export & mobile view:** Download the benchmark table as CSV for managers, and show a compact read-only version in the mobile app.
- [ ] **Late-data pass tuning:** Add a `(received_at, id)` index on `telemetry_readings` for the slice walk, skip the walk on a brand-new install (no `last_hour_end`), and add a test for the "latest 2 minutes" branch where the bookmark deliberately waits.
- [ ] **Device health follow-ups:** Browser check of the health screen, a compact mobile version, and a larger battery chart per device (click the small line).
- [ ] **Condensation & sensor-bias views:** Show the hourly dew point vs minimum temperature chart for a zone, and a measured-vs-modelled soil moisture chart for zones flagged `SENSOR_BIAS_SUSPECT`, linked from the alert.
- [ ] **Store normalised units:** Save the NFC-normalised (or the channel's canonical) unit in `telemetry_readings.unit`, so grouping or filtering by unit never sees two spellings of the same unit.
- [ ] **Device attachment history UI:** Show each device's attachment timeline (past, current, planned, emptied on retire) in the Devices screen, including who moved it and when; keep the planned start of a cancelled move in an audit row.

### Scientific Calculation Layer Roadmap (F2 – F7)
- [ ] **Web and mobile for F2:** EN/ID labels for the new alert codes; forms for soil tests, line attributes, power supplies, irrigation start time, plan start time and duration; `Snapshot` and reading fields in `types/api.ts`.
- [ ] **F2 agronomist review:** replace placeholder values in `032`-`034`.
- [ ] **Results screen for salinity, line and capacity checks:** today only their alerts are visible.
- [ ] **Cancel or edit an irrigation plan:** a wrong plan keeps its capacity alert until the day passes.
- [ ] **F4 — Flora & Horticulture Modules:** Implement `flora.gdd@1`, `flora.vpd@1`, `flora.disease@1`, `flora.npk@1` (two-pool mineral/organic), `flora.yield@1` (FAO-33 per stage), hydroponic nutrient solution balance (`ec_ms_cm`, `ph`, `do_mg_l`), plus minimal fertilizer/manure & lab soil-test entry forms.
- [ ] **F5 — Fauna Modules:** `fauna.thi@1` and `fauna.stocking@1` are done (§2.68). Implement `fauna.ration@1`, feature-flagged `aqua.water_quality@1` (Emerson ammonia), minimal herd/weighing/feed-stock entry, and enable `tank` / `herd_pen` device attachments.
- [ ] **F6 — Cold Chain & Carcass:** Implement `meat.carcass@1` (shrunk LW → HCW → CCW → saleable, mass-balance check), `cold.heat_load@1` (daily & peak pull-down), `cold.storage@1` (compounding `SHRINK_ADJ`, MKT, defrost suppression), `cold.unit_cost@1` (mass-days allocation), minimal lot/cold-room entry, and enable `cold_room` device attachments.
- [ ] **F7 — Circular & Costing:** Implement `circular.compost@1` (manure → organic N feed into NPK) and `costing.batch@1` (`NEGATIVE_MARGIN`).

### Platform (M0) & Water/Irrigation (M1) Completion
- [ ] **Skip unchanged closed-day runs:** the scheduler re-runs yesterday's dew point all day and every pass is stored.
- [ ] **Skip unchanged incomplete results:** dew point stores every tick until the day has enough valid hours.
- [ ] **Outbox operations:** a screen or metric for `failed` events with a retry button, and the first real consumer (trace lot for a harvest).
- [ ] **Organization calc config editor:** managers override thresholds from the web instead of SQL.
- [ ] **Trace drawer reach:** open it from the alert cards and the map feature inspector; translate formula step and output names to Indonesian.
- [ ] **Hydraulic topology editing:** edit and link existing nodes and edges from the web (create only today).
- [ ] **Org-level profile publishing UI & template cloning:** Admin workflow cloning global templates (`organization_id IS NULL`) into org-owned immutable versions.
- [ ] **Daily weather auto-import:** Farm-level scheduled import (e.g., Open-Meteo: rain, `T_max`, `T_min`, `RH`, FAO-56 `ET0`, forecast `ET0`) tagged `weather_api / imported`, with block-level rain gauge override (`manual / measured`).
- [ ] **Phone + SMS OTP auth (field crew):** Optional SMS OTP sign-in complementing email/password + offline shift PIN grace policy.
- [ ] **Unified `Today` home screen (Web):** Cross-module action queue combining open alerts, zones missing daily data, irrigation plans awaiting approval, incomplete runs, and upcoming crop stage transitions.
- [ ] **Irrigation Planner & Capacity Check:** Plan state machine (`suggested -> approved | rejected | superseded | cancelled`), auto-suggested plans on stress, start time/duration windows, and pump/power overlap checks (`CAPACITY_UNCHECKED` when unscheduled).
- [ ] **Reports v1 & CSV Audit Exports:** Daily water report, water use per zone, data gaps report, and calculation run audit CSV export.
- [ ] **MQTT Bridge:** Adapter translating MQTT gateway payloads directly into `POST /api/v1/ingest`.
- [ ] **Faster ingest:** `IngestService` inserts one row per statement (about 100 readings/s on a local Docker database); insert each batch in one statement.
- [ ] **IoT simulator polish:** keep tank, soil and battery levels across restarts; soil settings per zone; circular average for wind direction; no egg noise at night; quieter aggregation warnings for pen and cold room channels.
- [ ] **IoT simulator, part 2 (screens):** Manage tanks and cold rooms; show the new readings on web and mobile (EN/ID).
- [ ] **IoT simulator, part 3 (moving things):** Animal collar and tractor GPS.
- [ ] **IoT simulator, part 4 (computer vision):** Fake camera detection results first (animal count, crop disease, pests); real model later.

### Fertilizer Follow-Ups (after §2.21)
*Plan (not started): `docs/superpowers/plans/2026-12-26-fertilizer-follow-ups.md`.*
- [ ] **Soil NPK balance module:** consume `fertilizer_nutrient_credits` per block, with a nitrogen loss factor.
- [ ] **Agronomist review:** confirm QA thresholds and make them configurable per organization.
- [ ] **Block nutrient plan:** planned kg N/P/K per block and season, warning when holds fall short of the plan.

### Business horizons (H2 to H6)
*Plan (approved, not started): `docs/superpowers/plans/2026-12-26-business-horizons-roadmap.md`. It splits these items into 20 slices in build order; production lots come first.*
*Bumi is an agriculture-first operations platform, not a general ledger. Parts of D2, D4, D5 and D8 already exist (§2.26, §2.27, §2.30); the items below describe what each is meant to become.*
- [ ] **H2 — D2 Universal Crop, Plantation, Garden & Hydroponics:** Annual row crops, perennial plantation age/maturity cohorts, vegetable/fruit/herb gardens, nursery/seedbeds, protected greenhouse/polyhouse & hydroponic/aeroponic/substrate cycles, phenology/growth logs, and replanting plans.
- [ ] **H2 — D5 Field & Farm Operations Intelligence:** Work orders, schedules, crews/contractors, attendance & piece-rate earnings export (no statutory payroll filing), machinery/fleet usage, fuel, maintenance & downtime.
- [ ] **H2 — D8 Health, Quality & Biosecurity Intelligence:** Crop IPM scouting, livestock vet/treatment logs linked to D6 lots, Pre-Harvest Interval (PHI) & vet withdrawal-period locks, quarantine movement locks, GAP/HACCP audit evidence (**advisory alerts only — never definitive vet/agronomic diagnoses**).
- [ ] **H2 — D4 Production & Harvest Intelligence:** Crop harvest & livestock output events (milk, eggs, liveweight, wool) minting immutable `production_lots` with grading/quality/rejects and plan-vs-actual variance.
- [ ] **H2 — Integrated Crop ↔ Livestock Transfers UI/API:** Operational workflows over `internal_transfers` (crop residue→feed, manure/slurry→soil amendment, by-products→feed, shared land/water/labor/machinery allocation).
- [ ] **H2 — D9 Agricultural Business Management:** Season/annual budgets, operational expense capture, cost-allocation engine (per ha, per head, per unit output), internal transfer costing, budget-vs-actual, and farm/domain gross-margin P&L (**external ERP bridge instead of built-in statutory GL**).
- [ ] **H3 — D7/D10 Agricultural Intelligence:** yield/output & forage forecasting, anomaly/risk indicators, role-based dashboards (AI as supporting analytics only, no mandatory chatbot).
- [ ] **H4 — Optional Post-Production & Value Chain (disabled by default):** Bulk storage/silo/cold-room telemetry & inventory (`cold_room`/`tank` attachments enabled), grading/packing, upstream bulk commodity processing (milling, drying, extraction, filtration, irradiation) with mass-balance invariant, bulk B2B lots (`sack`/`drum`/`tanker`/`ibc_tote`) + COA + full forward/backward recall trace & **PT Surya Boga Nusantara bulk handoff** (consumer FMCG formulation/retail packaging stays outside Bumi).
- [ ] **H5 — Optional B2B Commerce & External ERP Bridge (disabled by default):** Bulk-goods catalog, customers/suppliers, contracts, quotes, sales orders, procurement POs, weighbridge/dispatch, toggleable commercial AR/AP/invoicing, and idempotent `erp_export_batches` to external accounting/ERP (no public consumer e-commerce or payment gateways).
- [ ] **H6 — Advanced Enterprise Intelligence:** Cross-farm/multi-season benchmarking, scenario simulation / expanded digital twin, predictive machinery maintenance, and water/nutrient-circularity sustainability reporting.

### New ideas (not yet scheduled)
Suggestions to widen the scope. Check any outside data source or regulation before building.
- [ ] **Fresh fruit bunch delivery:** weighbridge tickets with photo, mill grading deductions, price per trip. Plan: `docs/superpowers/plans/2026-12-26-fruit-bunch-delivery.md` (builds on `feat/harvest-reconciliation`; waits for `merge/open-branches`).
- [ ] **Palm stand density & yield per palm:** add `palm_count` on `blocks` so panen summaries can compute kg/palm and bunches/palm alongside t/ha.
- [ ] **Automated rotation-overdue alert:** emit a farm/block advisory alert when `daysSinceLastHarvest > targetRotationDays` (reuses §2.63 rotation calculation).
- [ ] **Harvest reconciliation:** field count against truck load against weighbridge, to spot losses and theft.
- [ ] **Spraying and fertilizing compliance:** chemical, dose, protective equipment, re-entry and pre-harvest waiting days, exportable for ISPO/RSPO audits.
- [ ] **Fire watch: verify before use:** run the backend, web and phone tests, try one real FIRMS key, walk one offline patrol on a real phone.
- [ ] **Fire watch: push or WhatsApp on smoke and nearby hot spots**, so nobody has to open the app to know.
- [ ] **Fire watch: settings per organization** for radius and dry-day levels.
- [ ] **Fire watch: fixed patrol points** and a "not visited today" list.
- [ ] **Fire watch: fire weather index** using temperature, humidity and wind, not only rain.
- [ ] **Peat water table:** readings per block with threshold alerts.
- [ ] **WhatsApp messages:** daily summary and critical alerts in Bahasa Indonesia.
- [ ] **Vaccination and movement:** PMK and LSD schedules, due lists, movement permit documents.
- [ ] **Biogas and manure:** pen manure and energy log feeding fertilizer batches. Plan ready for review: `docs/superpowers/plans/2026-12-26-biogas-and-manure.md`.
- [ ] **Attendance and piece-rate summary** per crew from work orders, for export to payroll.
- [ ] **Low-stock thresholds** with a dashboard tile and reorder list.
