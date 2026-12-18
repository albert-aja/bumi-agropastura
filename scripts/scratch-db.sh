#!/usr/bin/env bash
# Throwaway Postgres 16 for DB-backed tests. Always starts clean.
set -euo pipefail
export MSYS_NO_PATHCONV=1
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
NAME=bumi-pg
PORT=55432

docker rm -f "$NAME" >/dev/null 2>&1 || true
docker run -d --name "$NAME" -e POSTGRES_PASSWORD=pw -p "$PORT:5432" postgres:16 >/dev/null

psql_in() { docker exec -i "$NAME" psql -U postgres -d postgres -v ON_ERROR_STOP=1 -q "$@"; }

for i in $(seq 1 60); do
  if docker exec "$NAME" pg_isready -U postgres >/dev/null 2>&1 && psql_in -c "select 1" >/dev/null 2>&1; then break; fi
  [ "$i" = 60 ] && { echo "postgres not ready" >&2; exit 1; }
  sleep 1
done

psql_in <<'SQL'
create schema if not exists auth;
create table if not exists auth.users (id uuid primary key);
create or replace function auth.uid() returns uuid language sql stable as
$$ select nullif(current_setting('request.jwt.claim.sub', true), '')::uuid $$;
do $$ begin
  if not exists (select 1 from pg_roles where rolname = 'authenticated') then
    create role authenticated;
  end if;
end $$;
SQL

for dir in migrations seed; do
  for f in $(ls "$ROOT/supabase/$dir"/*.sql | sort); do
    echo "applying $dir/$(basename "$f")"
    psql_in < "$f"
  done
done
echo "scratch db ready on localhost:$PORT"
