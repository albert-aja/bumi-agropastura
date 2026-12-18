# Bumi Agropastura v1

Advisory-only farm water balance (no pump/valve/actuator endpoints exist). Java 21 + Spring Boot + MyBatis-Plus,
Supabase Postgres, React + TypeScript + Vite.

## Run it locally

1. **Database** (Supabase local stack: `supabase start`, or any Postgres that has `auth.users` and `auth.uid()`):
   ```powershell
   psql $env:DB_URL -f supabase/migrations/001_v1_schema.sql
   psql $env:DB_URL -f supabase/seed/001_v1_dev_seed.sql      # repeatable; dev users, password bumi-dev-123
   ```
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

## Tests
```powershell
cd backend;  mvn test      # no DB: golden GT-01..06, incomplete data, alert lifecycle, guard, JWT, contract audit
cd frontend; npm test; npm run build
```
Add a scratch DB (migration + seed applied, plus any `auth.users(id)`) to run the DB-backed suites too:
`BUMI_IT_DB_URL` (with `?stringtype=unspecified`), `BUMI_IT_DB_USER`, `BUMI_IT_DB_PASSWORD`, and `BUMI_IT_SEEDED=1` for the seed test.

## API (`/api/v1`, Supabase JWT required, farm in the path)
`GET /farms` · `GET /farms/{farmId}/zones` · `/zones/{zoneId}/snapshots` · `/snapshots/{id}` · `/alerts`
`POST /farms/{farmId}/readings | irrigation-events | irrigation-plans | storage-baselines | runs` (runs need `Idempotency-Key`)
`POST /farms/{farmId}/alerts/{id}/acknowledge | resolve`
