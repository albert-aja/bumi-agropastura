# Bumi Agropastura v1

Advisory-only farm water balance (no pump/valve/actuator endpoints exist). Java 21 + Spring Boot + MyBatis-Plus,
Supabase Postgres, React + TypeScript + Vite.

## Run it locally

1. **Database** (Supabase local stack: `supabase start`, or any Postgres that has `auth.users` and `auth.uid()`).
   Apply **every** migration, then the seeds, in order (the backend does not start correctly on 001 alone:
   `ConfigResolver` needs `effective_from` from 002, ingest and aggregation need the `telemetry_aggregation` config
   and device types from 003):
   ```powershell
   psql $env:DB_URL -f supabase/migrations/001_v1_schema.sql
   psql $env:DB_URL -f supabase/migrations/002_calc_platform.sql
   psql $env:DB_URL -f supabase/migrations/003_iot.sql
   psql $env:DB_URL -f supabase/seed/001_v1_dev_seed.sql      # repeatable; dev users, password bumi-dev-123
   psql $env:DB_URL -f supabase/seed/002_iot_dev_seed.sql     # repeatable; 3 simulated devices (public dev keys!)
   ```
   For local work the throwaway Docker database is simpler: see **Run F0/F1** below.
2. **Backend** (`backend/`), env vars: `SUPABASE_DB_URL` (keep `?stringtype=unspecified`), `SUPABASE_DB_USER`,
   `SUPABASE_DB_PASSWORD`, and one of `SUPABASE_JWKS_URI` / `SUPABASE_JWT_SECRET`. The DB role bypasses RLS, so
   `FarmAccessGuard` is the real gate. Add `--spring.profiles.active=dev-seed` once to calculate the seeded days.
   ```powershell
   cd backend; mvn spring-boot:run
   ```
3. **Frontend** (`frontend/`): copy `.env.example` to `.env` (`VITE_API_BASE_URL`, `VITE_SUPABASE_URL`, `VITE_SUPABASE_ANON_KEY`).
   ```powershell
   cd frontend; npm install; npm run dev
   ```

## Run F0/F1 (calc platform, IoT ingest, simulator)

**1. Scratch database** (Docker Desktop must be running). `scripts/scratch-db.sh` (Git Bash) starts a fresh
Postgres 16 container `bumi-pg` on `localhost:55432` (user `postgres`, password `pw`), adds a minimal `auth` schema,
and applies every file in `supabase/migrations` and `supabase/seed` in order. It always starts clean, so it is also
the reset command.
```bash
bash scripts/scratch-db.sh
source scripts/scratch-db.env   # BUMI_IT_DB_URL / _USER / _PASSWORD, BUMI_IT_SEEDED=1 for the DB-backed tests
```

**2. Backend** against it (PowerShell, in `backend/`):
```powershell
$env:SUPABASE_DB_URL = 'jdbc:postgresql://localhost:55432/postgres?stringtype=unspecified'
$env:SUPABASE_DB_USER = 'postgres'; $env:SUPABASE_DB_PASSWORD = 'pw'
$env:SUPABASE_JWT_SECRET = 'local-dev-secret-at-least-32-characters-long'
$env:BUMI_JOBS_ENABLED = 'true'   # default; 'false' turns off the job worker, nightly scheduler and aggregation
mvn spring-boot:run
```
Fire watch: set `BUMI_FIRMS_MAP_KEY` (free NASA FIRMS key) for the satellite hot spot feed; `BUMI_FIRE_ENABLED='false'` turns its jobs off.

With `BUMI_JOBS_ENABLED=true` three scheduled jobs run on their own threads (`spring.task.scheduling.pool.size: 3`):
the calc-job worker (every 30 s), the nightly scheduler, and telemetry aggregation (every 5 min). Aggregation
catches up in 72-hour chunks, each committed on its own, for at most `bumi.aggregation.time-budget` (60 s) per run;
with the dev seed (devices attached from 2026-03-01) the first runs walk forward to the current hour, so allow a few
runs before the newest features appear.

**3. Ingest API** (the only route without a user JWT; devices authenticate with their key):
```
POST /api/v1/ingest
X-Device-Serial: SIM-WS-01
X-Device-Key: bk_dev_sim_ws_01
Content-Type: application/json

{"readings":[{"deviceSerial":"SIM-WS-01","channel":"temp_c","ts":"2026-03-01T00:00:00Z","value":24.1,"unit":"°C","seq":0}]}
```
Answer: `{"accepted":n,"duplicates":n,"rejected":[{"index":i,"reason":"..."}]}`. At most 1000 readings and 2 MiB per
batch. Idempotent on (device, channel, ts, seq): a resend counts as `duplicates`. Out-of-range, wrong-unit, null and
future (> 5 min) readings are stored as quality `missing` and listed in `rejected`; wrong device, unknown channel and
missing `ts` are not stored and listed in `rejected`.

**4. Devices screen**: the frontend's *Devices* tab lists each device of your farms with its attachment, last seen
(stale after 30 min), last battery voltage and a `simulated` badge. Device management API (manager role):
`GET|POST /api/v1/farms/{farmId}/devices`, `POST .../devices/{id}/rotate-key | attachments | retire`.

**5. Simulator** (plain Java, no Spring, talks only HTTP to the ingest endpoint). Compile first, then run from
`backend/` while the backend is up:
```powershell
mvn -q compile
mvn -q exec:java "-Dexec.args=--scenario=sim/scenarios/normal_week.yaml --mode=fast"
```
Options: `--scenario=` (classpath `sim/scenarios/*.yaml` or a file path), `--ingest-url=` (default
`http://localhost:8080/api/v1/ingest`), `--mode=fast|realtime|live`, `--replay=<csv>`. Scenarios: `normal_week`,
`heatwave`, `clogged_line`, `pipe_burst`, `battery_drain`, `sensor_silent`, `sensor_bias`, `late_data`.
Exit codes (of `SimulatorMain`): 0 all accepted, 1 something rejected (including readings stored as missing), 2 usage
error, unreadable input file or endpoint failure, **3 duplicates** (some readings already stored, warning printed;
takes precedence over 1).

All scenarios use the **same three dev devices and the same dates** (from 2026-03-01), so a second scenario run on
the same database mostly hits keys that already exist: the simulator prints a warning and exits 3. Reset with
`bash scripts/scratch-db.sh` (and restart the backend) between scenarios.

**Live farm (all 16 device types, data dated now).** Create the database with its devices first
(Git Bash: `BUMI_SIM_FARM=1 bash scripts/scratch-db.sh`); they are left out by default because they slow the
end-to-end test. `full_farm.yaml` (`engine: farm`) has one device per type and
target of farm ALPHA. It runs until Ctrl+C:
```powershell
mvn -q compile exec:java "-Dexec.args=--scenario=sim/scenarios/full_farm.yaml --mode=live --backfill-days=2"
```
History is sent first, about 100 readings per second on a local Docker database (2 days take around 15 minutes; a
line is printed per device).
`--backfill-days=0..365` (default 0) sends the past first; `--fault-rate=0..1` (default 0.05) is the daily chance per
device of a random fault (lost connection, stuck or spiking value). Restarting reports duplicates, which is normal.
The seed attaches the new devices 30 days before it is applied: older readings are stored but not aggregated. On a
fresh database the hourly/daily features catch up gradually; raw readings and device health show at once.
To see the values, open **Sensors** in the web app: cards fill within minutes, and a chart gets a point each time an hour
closes.

From **Git Bash** the IntelliJ-bundled Maven path contains spaces. Quoting it is enough for argument-free goals
(`"$MVN" -q compile`), but `mvn.cmd` from a spaced path breaks on an argument that itself contains a space
(`'C:\Program' is not recognized...`), so run the simulator through PowerShell:
```bash
MVN="/c/Program Files/JetBrains/IntelliJ IDEA Community Edition 2025.2.6.2/plugins/maven/lib/maven3/bin/mvn.cmd"
cd backend && "$MVN" -q compile
powershell.exe -NoProfile -Command "& 'C:\Program Files\JetBrains\IntelliJ IDEA Community Edition 2025.2.6.2\plugins\maven\lib\maven3\bin\mvn.cmd' -q exec:java '-Dexec.args=--scenario=sim/scenarios/normal_week.yaml --mode=fast'"
```
Note: on Windows `mvn.cmd` turns every non-zero exit code into 1, so through Maven exit 3 shows as 1; the
`warning: ... duplicates` line printed before exit is the signal.
Inspect the result with `docker exec bumi-pg psql -U postgres -c "select ..."` (prefix `MSYS_NO_PATHCONV=1` in Git Bash).

## MQTT bridge
For gateways that publish to `bumi/<serial>/readings` on an MQTT broker you run. Put `serial=key` lines in
`backend/mqtt-keys.properties`, then:
```powershell
cd backend;  mvn -q compile exec:java "-Dexec.mainClass=com.bumi.agropastura.mqtt.MqttBridgeMain" "-Dexec.args=--keys=mqtt-keys.properties --broker=tcp://localhost:1883"
```

## Tests
```powershell
cd backend;  mvn test      # no DB: golden GT-01..06, incomplete data, alert lifecycle, guard, JWT, contract audit
cd frontend; npm test; npm run build
```
`SimulatorE2ETest` is tagged `e2e`; skip it with `mvn test "-DexcludedGroups=e2e"` (plain `mvn test` runs everything).
Add a scratch DB (all migrations + seeds applied, plus any `auth.users(id)`) to run the DB-backed suites too:
`BUMI_IT_DB_URL` (with `?stringtype=unspecified`), `BUMI_IT_DB_USER`, `BUMI_IT_DB_PASSWORD`, and `BUMI_IT_SEEDED=1` for
the seed tests. Easiest: `bash scripts/scratch-db.sh && source scripts/scratch-db.env` before `mvn test` (Git Bash).
`SimulatorE2ETest` needs a scratch DB without SIM readings: rerun `scripts/scratch-db.sh` after a manual simulator run.

## API (`/api/v1`, Supabase JWT required, farm in the path)
`GET /farms` · `GET /farms/{farmId}/zones` · `/zones/{zoneId}/snapshots` · `/snapshots/{id}` · `/alerts`
`POST /farms/{farmId}/readings | irrigation-events | irrigation-plans | storage-baselines | runs` (runs need `Idempotency-Key`)
`POST /farms/{farmId}/alerts/{id}/acknowledge | resolve`
