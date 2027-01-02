#!/usr/bin/env bash
# Throwaway Postgres 16 + PostGIS for DB-backed tests. Always starts clean.
set -euo pipefail
export MSYS_NO_PATHCONV=1
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
NAME="${BUMI_PG_NAME:-bumi-pg}"
PORT="${BUMI_PG_PORT:-55432}"
IMAGE="${BUMI_PG_IMAGE:-postgis/postgis:16-3.4}"

shopt -s nullglob
MIGRATIONS=("$ROOT/supabase/migrations"/*.sql)
SEEDS=("$ROOT/supabase/seed"/*.sql)
shopt -u nullglob
if [ "${#MIGRATIONS[@]}" -eq 0 ]; then
  echo "no SQL migration files found in $ROOT/supabase/migrations" >&2
  exit 1
fi

docker rm -f "$NAME" >/dev/null 2>&1 || true
docker run -d --name "$NAME" -e POSTGRES_PASSWORD=pw -p "127.0.0.1:$PORT:5432" "$IMAGE" -c max_connections=400 >/dev/null

psql_in() { docker exec -i "$NAME" psql -U postgres -d postgres -v ON_ERROR_STOP=1 -q "$@"; }

for i in $(seq 1 60); do
  if docker exec "$NAME" pg_isready -h 127.0.0.1 -U postgres >/dev/null 2>&1 \
     && docker exec "$NAME" psql -h 127.0.0.1 -U postgres -d postgres -v ON_ERROR_STOP=1 -qc "select 1" >/dev/null 2>&1; then
    break
  fi
  [ "$i" = 60 ] && { echo "postgres not ready" >&2; exit 1; }
  sleep 1
done

psql_in <<'SQL'
create schema if not exists extensions;
create schema if not exists auth;
create table if not exists auth.users (id uuid primary key);
create or replace function auth.uid() returns uuid language sql stable as
$$ select nullif(current_setting('request.jwt.claim.sub', true), '')::uuid $$;
do $$ begin
  if not exists (select 1 from pg_roles where rolname = 'authenticated') then
    create role authenticated;
  end if;
end $$;
grant usage on schema public, extensions, auth to authenticated;
SQL

for f in $(printf '%s\n' "${MIGRATIONS[@]}" | sort); do
  echo "applying migrations/$(basename "$f")"
  psql_in < "$f"
done

psql_in -c "alter database postgres set bumi.allow_demo_seed = 'on';"
for f in $(printf '%s\n' "${SEEDS[@]}" | sort); do
  # the mixed pilot scenarios add readings, runs and alerts that tests on a clean farm do not expect
  if [[ "$f" == */015_mixed_pilot_test_seed.sql && "${BUMI_TEST_DB:-}" == 1 ]]; then
    echo "skipping seed/$(basename "$f") (BUMI_TEST_DB=1)"
    continue
  fi
  # 43 extra devices make SimulatorE2ETest's aggregation about three times slower, so they are opt-in
  if [[ "$f" == *_iot_devices_seed.sql && "${BUMI_SIM_FARM:-}" != 1 ]]; then
    echo "skipping seed/$(basename "$f") (set BUMI_SIM_FARM=1 for the full simulated farm)"
    continue
  fi
  echo "applying seed/$(basename "$f")"
  psql_in < "$f"
done

POSTGIS_VER="$(docker exec "$NAME" psql -U postgres -d postgres -tAc "select postgis_version();")"
echo "postgis version: $POSTGIS_VER"
echo "scratch db ready on localhost:$PORT"
