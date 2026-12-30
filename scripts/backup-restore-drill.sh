#!/usr/bin/env bash
# Non-destructive PostgreSQL backup & restore verification drill for Bumi Agropastura.
#
# Usage:
#   SOURCE_DB_URL="postgresql://user:pass@host:5432/postgres" ./scripts/backup-restore-drill.sh
#   ./scripts/backup-restore-drill.sh --self-test
#
# What it does:
#   1. In --self-test mode, spins up a scratch PostGIS DB via scripts/scratch-db.sh.
#   2. Creates a custom-format dump using pg_dump (--format=custom --no-owner --no-privileges).
#   3. Restores the dump into a clean ephemeral postgis/postgis:16-3.4 container.
#   4. Compares row counts across critical tables and verifies PostGIS + RLS survived restore.
#   5. Tears down ephemeral container(s) and temporary dump file cleanly.
set -euo pipefail
export MSYS_NO_PATHCONV=1

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
IMAGE="${BUMI_PG_IMAGE:-postgis/postgis:16-3.4}"
SELF_TEST=0
TMP_DIR="$(mktemp -d)"
DUMP_FILE="$TMP_DIR/bumi_backup.dump"
RESTORE_CONTAINER="bumi-restore-drill-$$"
SRC_CONTAINER=""
SOURCE_DB_URL="${SOURCE_DB_URL:-}"

CRITICAL_TABLES=(
  farms
  zones
  batches
  calculation_runs
  water_balance_snapshots
  inv_ledger
  anomaly_alerts
  trace_lots
)

for arg in "$@"; do
  case "$arg" in
    --self-test)
      SELF_TEST=1
      ;;
    -h|--help)
      sed -n '2,12p' "$0"
      exit 0
      ;;
    *)
      echo "Unknown argument: $arg" >&2
      exit 2
      ;;
  esac
done

cleanup() {
  docker rm -f "$RESTORE_CONTAINER" >/dev/null 2>&1 || true
  if [ -n "$SRC_CONTAINER" ]; then
    docker rm -f "$SRC_CONTAINER" >/dev/null 2>&1 || true
  fi
  rm -rf "$TMP_DIR"
}
trap cleanup EXIT

if ! command -v docker >/dev/null 2>&1; then
  echo "docker is required for backup-restore-drill.sh" >&2
  exit 1
fi

wait_for_pg() {
  local container="$1"
  for i in $(seq 1 60); do
    if docker exec "$container" pg_isready -h 127.0.0.1 -U postgres >/dev/null 2>&1 \
       && docker exec "$container" psql -h 127.0.0.1 -U postgres -d postgres -v ON_ERROR_STOP=1 -qc "select 1" >/dev/null 2>&1; then
      return 0
    fi
    [ "$i" = 60 ] && { echo "postgres in $container did not become ready" >&2; exit 1; }
    sleep 1
  done
}

source_psql() {
  local sql="$1"
  if [ -n "$SRC_CONTAINER" ]; then
    docker exec "$SRC_CONTAINER" psql -U postgres -d postgres -v ON_ERROR_STOP=1 -tAc "$sql"
  else
    docker run --rm --network host "$IMAGE" psql "$SOURCE_DB_URL" -v ON_ERROR_STOP=1 -tAc "$sql"
  fi
}

if [ "$SELF_TEST" -eq 1 ]; then
  SRC_CONTAINER="bumi-src-drill-$$"
  SRC_PORT="${BUMI_DRILL_SRC_PORT:-55491}"
  echo "[1/5] Starting scratch source DB ($SRC_CONTAINER on port $SRC_PORT)..."
  BUMI_PG_NAME="$SRC_CONTAINER" BUMI_PG_PORT="$SRC_PORT" BUMI_PG_IMAGE="$IMAGE" "$ROOT/scripts/scratch-db.sh"
else
  if [ -z "$SOURCE_DB_URL" ]; then
    echo "Set SOURCE_DB_URL or pass --self-test" >&2
    exit 2
  fi
  echo "[1/5] Using provided SOURCE_DB_URL (read-only dump)."
fi

echo "[2/5] Taking custom-format pg_dump..."
if [ -n "$SRC_CONTAINER" ]; then
  docker exec "$SRC_CONTAINER" pg_dump -U postgres -d postgres \
    --format=custom --no-owner --no-privileges > "$DUMP_FILE"
else
  docker run --rm --network host "$IMAGE" pg_dump "$SOURCE_DB_URL" \
    --format=custom --no-owner --no-privileges > "$DUMP_FILE"
fi
DUMP_BYTES="$(wc -c < "$DUMP_FILE" | tr -d ' ')"
echo "      Dump size: ${DUMP_BYTES} bytes"
if [ "$DUMP_BYTES" -le 0 ]; then
  echo "Dump file is empty" >&2
  exit 1
fi

echo "[3/5] Starting clean ephemeral restore container ($RESTORE_CONTAINER)..."
docker run -d --name "$RESTORE_CONTAINER" -e POSTGRES_PASSWORD=pw "$IMAGE" >/dev/null
wait_for_pg "$RESTORE_CONTAINER"

# Ensure minimal Supabase auth stubs exist so RLS policies referencing auth.uid() restore cleanly.
docker exec -i "$RESTORE_CONTAINER" psql -U postgres -d postgres -v ON_ERROR_STOP=1 -q <<'SQL'
create schema if not exists extensions;
create schema if not exists auth;
create table if not exists auth.users (id uuid primary key);
create or replace function auth.uid() returns uuid language sql stable as
$$ select nullif(current_setting('request.jwt.claim.sub', true), '')::uuid $$;
do $$ begin
  if not exists (select 1 from pg_roles where rolname = 'authenticated') then
    create role authenticated;
  end if;
  if not exists (select 1 from pg_roles where rolname = 'bumi_api') then
    create role bumi_api nologin;
  end if;
end $$;
grant usage on schema public, extensions, auth to authenticated;
SQL

echo "[4/5] Restoring dump with pg_restore..."
docker exec -i "$RESTORE_CONTAINER" pg_restore -U postgres -d postgres \
  --no-owner --no-privileges --clean --if-exists < "$DUMP_FILE"

echo "[5/5] Verifying row counts, PostGIS, and RLS policies..."
FAILURES=0
for tbl in "${CRITICAL_TABLES[@]}"; do
  src_count="$(source_psql "select count(*) from public.${tbl};" | tr -d '[:space:]')"
  dst_count="$(docker exec "$RESTORE_CONTAINER" psql -U postgres -d postgres -v ON_ERROR_STOP=1 -tAc "select count(*) from public.${tbl};" | tr -d '[:space:]')"
  if [ "$src_count" != "$dst_count" ]; then
    echo "      MISMATCH ${tbl}: source=${src_count} restored=${dst_count}" >&2
    FAILURES=$((FAILURES + 1))
  else
    echo "      OK ${tbl}: ${dst_count} rows"
  fi
done

src_rls="$(source_psql "select count(*) from pg_policies where schemaname = 'public';" | tr -d '[:space:]')"
dst_rls="$(docker exec "$RESTORE_CONTAINER" psql -U postgres -d postgres -v ON_ERROR_STOP=1 -tAc "select count(*) from pg_policies where schemaname = 'public';" | tr -d '[:space:]')"
if [ "$src_rls" != "$dst_rls" ] || [ "$dst_rls" -eq 0 ]; then
  echo "      MISMATCH RLS policies: source=${src_rls} restored=${dst_rls}" >&2
  FAILURES=$((FAILURES + 1))
else
  echo "      OK RLS policies: ${dst_rls}"
fi

postgis_ver="$(docker exec "$RESTORE_CONTAINER" psql -U postgres -d postgres -v ON_ERROR_STOP=1 -tAc "select postgis_version();" | tr -d '[:space:]')"
if [ -z "$postgis_ver" ]; then
  echo "      MISSING PostGIS extension after restore" >&2
  FAILURES=$((FAILURES + 1))
else
  echo "      OK PostGIS: ${postgis_ver}"
fi

if [ "$FAILURES" -gt 0 ]; then
  echo "Backup restore drill FAILED with ${FAILURES} issue(s)." >&2
  exit 1
fi

echo "Backup restore drill PASSED."
