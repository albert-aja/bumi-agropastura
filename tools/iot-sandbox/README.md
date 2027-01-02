# Bumi Agropastura — Local IoT Sandbox (`tools/iot-sandbox`)

Standalone dev-only interactive IoT simulator console for testing all 19 device types, fault injections, GPS paddock geofencing, and synchronous calculation/alert evaluation without modifying `frontend/` or `mobile/`.

## Prerequisites

- Local Postgres/PostGIS scratch or dev database running (`scripts/scratch-db.sh` or Supabase local)
- Backend running on `http://localhost:8080` with `bumi.sandbox.enabled=true`

## Run Locally

1. **Start the backend with the sandbox helper enabled:**

```bash
cd backend
BUMI_SANDBOX_ENABLED=true mvn spring-boot:run
```

Or on PowerShell:

```powershell
cd backend
$env:BUMI_SANDBOX_ENABLED="true"
mvn spring-boot:run
```

2. **Start the standalone sandbox UI on port `5174`** (alongside the main web app on `:5173`):

```bash
cd tools/iot-sandbox
npm install
npm run dev
```

3. Open `http://localhost:5174` (Vite proxies `/api/*` to `http://localhost:8080`), sign in with a manager account (or paste a JWT), select a farm, and inject telemetry or GPS positions.

## Guardrails

- Disabled by default (`bumi.sandbox.enabled=false`) → all `/api/v1/farms/{farmId}/sandbox/**` routes return `404` and are excluded from `docs/api/openapi.json`.
- Every injected reading and GPS fix is tagged `source = 'simulated'`.
- Advisory-only: zero downward actuator, valve, pump, fan, or sprayer control endpoints.

