# Bumi Agropastura

Farm management for a mixed farm in Indonesia: water balance and irrigation advice, crops, livestock, stock,
equipment, field work, sensors, maps, weather and fire watch. **Advisory only:** nothing commands a pump, a valve or
any other machine. The apps speak English and Bahasa Indonesia.

What each feature does is described in [`about_project.md`](about_project.md). This file is only how to run it.

| Folder | What is in it |
|---|---|
| `backend/` | API, scheduled jobs, device simulator, MQTT bridge (Java 21, Spring Boot, MyBatis-Plus) |
| `frontend/` | web app (React, TypeScript, Vite) |
| `mobile/` | phone app for field work, works offline (Flutter) |
| `supabase/` | database migrations and dev seeds (Postgres with PostGIS) |
| `scripts/` | throwaway local database |
| `docs/` | API description, designs and plans |

You need Java 21, Maven, Node, Flutter 3.47 or newer, and Docker Desktop.

## 1. Database

**Throwaway database** (for the backend, the simulator and tests; Git Bash):

```bash
bash scripts/scratch-db.sh          # Postgres in the container bumi-pg, localhost:55432, user postgres, password pw
source scripts/scratch-db.env       # variables for the database tests
```

It applies every migration and seed, and always starts clean, so it is also the reset command. The simulated farm's
devices are left out unless you set `BUMI_SIM_FARM=1`.

**With sign-in** (needed to use the web or phone app): the throwaway database has no login service. Use a Supabase
local stack (`supabase start`) or a Supabase project, apply every file in `supabase/migrations` in name order (or set
`BUMI_FLYWAY_ENABLED=true` in `backend/.env` so the backend runs them on startup), then apply every file in
`supabase/seed` in name order with `SET bumi.allow_demo_seed = 'on';` at the top of the session. The dev users and
their password are listed at the top of `supabase/seed/001_v1_dev_seed.sql`. The seeds contain public dev keys: never
load them in production.

PowerShell example to apply all seeds to a Supabase database using Docker `psql` (reads `backend/.env`):

```powershell
$envMap = @{}; Get-Content backend/.env | Where-Object { $_ -match '^\s*[^#].*=' } | ForEach-Object { $k,$v = $_ -split '=',2; $envMap[$k.Trim()] = $v.Trim() }
$uri = [uri]($envMap['SUPABASE_DB_URL'] -replace '^jdbc:','')
Get-ChildItem supabase/seed/*.sql | Sort-Object Name | ForEach-Object {
  ("SET bumi.allow_demo_seed = 'on';`n" + (Get-Content $_.FullName -Raw)) |
    docker run --rm -i -e PGPASSWORD=$($envMap['SUPABASE_DB_PASSWORD']) postgis/postgis:16-3.4 psql -h $uri.Host -p $uri.Port -U $envMap['SUPABASE_DB_USER'] -d ($uri.AbsolutePath.TrimStart('/')) -v ON_ERROR_STOP=1 -q
}
```

## 2. Backend

When `backend/.env` is present (for example pointing at Supabase), `mvn spring-boot:run` loads it automatically:

```powershell
cd backend; mvn spring-boot:run
```

Or in PowerShell against the throwaway database:

```powershell
$env:SUPABASE_DB_URL = 'jdbc:postgresql://localhost:55432/postgres?stringtype=unspecified'
$env:SUPABASE_DB_USER = 'postgres'; $env:SUPABASE_DB_PASSWORD = 'pw'
$env:SUPABASE_JWT_SECRET = 'local-dev-secret-at-least-32-characters-long'
$env:BUMI_API_DOCS = 'true'
cd backend; mvn spring-boot:run
```

It listens on port 8080. Keep `?stringtype=unspecified` in the database address. The database role skips row level
security, so the farm access check in the backend is the real gate. It will not start without
`SUPABASE_JWT_SECRET` or `SUPABASE_JWKS_URI`.

| Variable | Default | What it does |
|---|---|---|
| `BUMI_API_DOCS` | `false` | serve the API description (below) |
| `BUMI_ALLOWED_ORIGINS` | `http://localhost:5173` | web addresses allowed to call the API |
| `BUMI_SQL_LOG` | `INFO` | set `DEBUG` to print every SQL statement with parameters (dev only) |
| `BUMI_JOBS_ENABLED` | `true` | calculation jobs, nightly run, sensor summaries |
| `BUMI_WEATHER_ENABLED` | `true` | forecasts from Open-Meteo |
| `BUMI_FIRE_ENABLED` | `true` | fire watch jobs |
| `BUMI_FIRMS_MAP_KEY` | empty | free NASA FIRMS key; without it there is no satellite hot spot feed |
| `BUMI_FCM_PROJECT` | empty | Firebase project id for push messages (smoke reports, nearby hot spots) |
| `BUMI_FCM_CREDENTIALS` | empty | path to the Firebase service account JSON on the server; blank = push off |
| `BUMI_ATTACHMENTS_STORAGE` | `local` | `local` or `s3` (then set the `BUMI_S3_*` variables) |
| `BUMI_FLYWAY_ENABLED` | `false` | let the backend apply migrations itself |

The full list is in `backend/src/main/resources/application.yml`. Add
`--spring.profiles.active=dev-seed` once to calculate the seeded days.

Generate a one-time setup code for a new customer company (reads `SUPABASE_DB_URL`, `SUPABASE_DB_USER`, `SUPABASE_DB_PASSWORD`; stores only the SHA-256 hash):

```powershell
cd backend; mvn -q compile exec:java "-Dexec.mainClass=com.bumi.agropastura.setup.SetupCodeMain" "-Dexec.args=--days=14 --note=PT-Contoh"
```

## 3. API description (OpenAPI)

With `BUMI_API_DOCS=true`:

- page to read and try calls: <http://localhost:8080/swagger-ui.html>
- machine-readable: <http://localhost:8080/v3/api-docs>

Both open without login, so leave it off on a server other people can reach. The calls themselves still need a login:
press **Authorize** and paste a Supabase user token, or a device serial and key for the ingest routes.

A saved copy is in [`docs/api/openapi.json`](docs/api/openapi.json). After adding or changing routes, rewrite it
(Git Bash, throwaway database running):

```bash
source scripts/scratch-db.env
cd backend && BUMI_WRITE_API_DOCS=1 mvn test -Dtest=OpenApiTest
```

## 4. Web app

```powershell
cd frontend; copy .env.example .env; npm install; npm run dev
```

Fill `.env` first: `VITE_API_BASE_URL`, `VITE_SUPABASE_URL`, `VITE_SUPABASE_ANON_KEY`. Opens on
<http://localhost:5173>.

## 5. Phone app

```powershell
cd mobile; flutter pub get; flutter run --dart-define=SUPABASE_URL=https://YOUR-PROJECT.supabase.co --dart-define=SUPABASE_ANON_KEY=YOUR-ANON-KEY
```

The API address defaults to `http://10.0.2.2:8080/api/v1`, which is your computer as seen from the Android emulator.
On a real phone add `--dart-define=API_BASE_URL=http://<computer address>:8080/api/v1`.

## 6. Devices and the simulator

Devices send to two routes with the headers `X-Device-Serial` and `X-Device-Key`: `POST /api/v1/ingest` for sensor
readings and `POST /api/v1/ingest/positions` for GPS fixes. Both are safe to send again: a repeat is counted as a
duplicate. The bodies are in the API description. There are no real devices yet; the simulator sends like one.

Run it from `backend/` while the backend is up:

```powershell
mvn -q compile exec:java "-Dexec.args=--scenario=sim/scenarios/normal_week.yaml --mode=fast"
```

| Option | Meaning |
|---|---|
| `--scenario=` | a file in `sim/scenarios/`: `normal_week`, `heatwave`, `clogged_line`, `pipe_burst`, `battery_drain`, `sensor_silent`, `sensor_bias`, `late_data`, `full_farm` |
| `--mode=` | `fast`, `realtime` or `live` (data dated now, runs until Ctrl+C) |
| `--backfill-days=0..365` | live mode: send the past first |
| `--fault-rate=0..1` | live mode: daily chance per device of a random fault (default 0.05) |
| `--escape=<collar serial>` | live mode: that cow leaves its paddock after 5 minutes, for 20 minutes |
| `--ingest-url=` | default `http://localhost:8080/api/v1/ingest` |
| `--replay=<csv>` | send readings from a file |

**Whole simulated farm**, with collars and a tractor tracker (create the database with
`BUMI_SIM_FARM=1 bash scripts/scratch-db.sh`):

```powershell
mvn -q compile exec:java "-Dexec.args=--scenario=sim/scenarios/full_farm.yaml --mode=live --backfill-days=2"
```

The other scenarios share three devices and the same dates, so reset the database between them. Exit codes: 0 all
accepted, 1 something rejected, 2 wrong usage or unreachable server, 3 duplicates. Maven on Windows reports every
failure as 1.

**MQTT**, for gateways that publish to `bumi/<serial>/readings` on a broker you run. Put `serial=key` lines in
`backend/mqtt-keys.properties`, then in `backend/`:

```powershell
mvn -q compile exec:java "-Dexec.mainClass=com.bumi.agropastura.mqtt.MqttBridgeMain" "-Dexec.args=--keys=mqtt-keys.properties --broker=tcp://localhost:1883"
```

## 7. Tests

```powershell
cd backend; mvn test
```

```powershell
cd frontend; npm test; npm run build
```

```powershell
cd mobile; flutter analyze; flutter test
```

Backend tests that need a database are skipped unless `BUMI_IT_DB_URL`, `BUMI_IT_DB_USER` and `BUMI_IT_DB_PASSWORD`
are set (`source scripts/scratch-db.env` in Git Bash does that). The long end-to-end simulator test can be left out
with `mvn test "-DexcludedGroups=e2e"`; it needs a database without earlier simulator readings.
Build the database for the test suite with `BUMI_TEST_DB=1 bash scripts/scratch-db.sh`: it leaves out the mixed pilot
scenarios (`015`), which many tests do not expect.

User account :

Users (password: bumi-dev-123)
   - owner@bumi.test       org owner        -> every farm
   - manager@bumi.test     org manager      -> every farm
   - supervisor@bumi.test  supervisor       -> Farm ALPHA only
   - operator@bumi.test    field_operator   -> Farm ALPHA only