#!/usr/bin/env bash
# Non-destructive PostgreSQL backup & restore verification drill for Bumi Agropastura.
#
# Usage:
#   SOURCE_DB_URL="postgresql://user:pass@host:5432/postgres" ./scripts/backup-restore-drill.sh
#   ./scripts/backup-restore-drill.sh --self-test
#
# What it does:
#   1. In --self-test mode, spins up a scratch PostGIS DB via scripts/scratch-db.sh.
#   2. Exports a REPEATABLE READ READ ONLY snapshot, takes a custom-format pg_dump at that snapshot,
#      and reads source row counts + RLS policy count from the exact same transaction snapshot.
#   3. Restores the dump into a clean ephemeral postgis/postgis:16-3.4 container and re-applies
#      public.apply_api_policies() (because --no-privileges strips role grants).
#   4. Compares row counts across critical tables, verifies PostGIS + RLS policies + bumi_api
#      grants (excluding spatial_ref_sys).
#   5. Tears down ephemeral container(s) and temporary files cleanly.
set -euo pipefail
export MSYS_NO_PATHCONV=1

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
IMAGE="${BUMI_PG_IMAGE:-postgis/postgis:16-3.4}"
SELF_TEST=0
TMP_DIR="$(mktemp -d)"
DUMP_FILE="$TMP_DIR/bumi_backup.dump"
COUNTS_FILE="$TMP_DIR/source_counts.txt"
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
      sed -n '2,15p' "$0"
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

# Runs inside the Linux container so pg_dump --snapshot and source counts share one exact MVCC snapshot.
# Writes counts to stdout (prefixed "COUNT:") and binary custom dump to /tmp/drill.dump inside container,
# OR streams counts to stderr? Cleaner: stream dump to stdout and write counts via a sentinel header on stderr.
SNAPSHOT_DUMP_SCRIPT='
set -euo pipefail
DB_ARGS=("$@")
TABLES_CSV="$BUMI_DRILL_TABLES"
FIFO="/tmp/bumi-snap-in-$$"
SNAP_OUT="/tmp/bumi-snap-out-$$"
DUMP_OUT="/tmp/bumi-drill-$$.dump"
trap "rm -f \"$FIFO\" \"$SNAP_OUT\" \"$DUMP_OUT\"" EXIT
mkfifo "$FIFO"
: > "$SNAP_OUT"

psql "${DB_ARGS[@]}" -v ON_ERROR_STOP=1 -tA -q < "$FIFO" > "$SNAP_OUT" &
PSQL_PID=$!

exec 3>"$FIFO"
echo "BEGIN TRANSACTION ISOLATION LEVEL REPEATABLE READ READ ONLY;" >&3
echo "SELECT '\''SNAP:'\'' || pg_export_snapshot();" >&3

SNAP=""
for _ in $(seq 1 100); do
  if grep -q "^SNAP:" "$SNAP_OUT" 2>/dev/null; then
    SNAP="$(grep "^SNAP:" "$SNAP_OUT" | head -n1 | cut -d: -f2 | tr -d "[:space:]")"
    break
  fi
  sleep 0.05
done
if [ -z "$SNAP" ]; then
  echo "Failed to export REPEATABLE READ snapshot" >&2
  echo "COMMIT;" >&3
  exec 3>&-
  wait "$PSQL_PID" || true
  exit 1
fi

pg_dump "${DB_ARGS[@]}" --snapshot="$SNAP" --format=custom --no-owner --no-privileges -f "$DUMP_OUT"

IFS="," read -r -a TABLES <<< "$TABLES_CSV"
for tbl in "${TABLES[@]}"; do
  echo "SELECT '\''ROW:${tbl}:'\'' || count(*) FROM public.${tbl};" >&3
done
echo "SELECT '\''RLS:'\'' || count(*) FROM pg_policies WHERE schemaname = '\''public'\'';" >&3
echo "COMMIT;" >&3
exec 3>&-
wait "$PSQL_PID"

grep -E "^(ROW:|RLS:)" "$SNAP_OUT" >&2
cat "$DUMP_OUT"
'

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
  echo "[1/5] Using provided SOURCE_DB_URL (read-only snapshot dump)."
fi

TABLES_CSV="$(IFS=,; echo "${CRITICAL_TABLES[*]}")"

echo "[2/5] Taking snapshot-consistent pg_dump and capturing source row counts..."
if [ -n "$SRC_CONTAINER" ]; then
  docker exec -e BUMI_DRILL_TABLES="$TABLES_CSV" "$SRC_CONTAINER" \
    bash -c "$SNAPSHOT_DUMP_SCRIPT" _ -U postgres -d postgres \
    > "$DUMP_FILE" 2> "$COUNTS_FILE"
else
  docker run --rm --network host -e BUMI_DRILL_TABLES="$TABLES_CSV" "$IMAGE" \
    bash -c "$SNAPSHOT_DUMP_SCRIPT" _ "$SOURCE_DB_URL" \
    > "$DUMP_FILE" 2> "$COUNTS_FILE"
fi
DUMP_BYTES="$(wc -c < "$DUMP_FILE" | tr -d ' ')"
echo "      Dump size: ${DUMP_BYTES} bytes"
if [ "$DUMP_BYTES" -le 0 ]; then
  echo "Dump file is empty" >&2
  cat "$COUNTS_FILE" >&2 || true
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
grant usage on schema public, extensions, auth to bumi_api;
SQL

echo "[4/5] Restoring dump with pg_restore and re-applying bumi_api policies..."
docker exec -i "$RESTORE_CONTAINER" pg_restore -U postgres -d postgres \
  --no-owner --no-privileges --clean --if-exists < "$DUMP_FILE"
docker exec -i "$RESTORE_CONTAINER" psql -U postgres -d postgres -v ON_ERROR_STOP=1 -q <<'SQL'
do $$ begin
  if exists (
    select 1 from pg_proc p
    join pg_namespace n on n.oid = p.pronamespace
    where n.nspname = 'public' and p.proname = 'apply_api_policies'
  ) then
    call public.apply_api_policies();
  end if;
end $$;
SQL

echo "[5/5] Verifying row counts, PostGIS, RLS policies, and bumi_api grants..."
FAILURES=0
for tbl in "${CRITICAL_TABLES[@]}"; do
  src_count="$(grep "^ROW:${tbl}:" "$COUNTS_FILE" | head -n1 | cut -d: -f3 | tr -d '[:space:]')"
  dst_count="$(docker exec "$RESTORE_CONTAINER" psql -U postgres -d postgres -v ON_ERROR_STOP=1 -tAc "select count(*) from public.${tbl};" | tr -d '[:space:]')"
  if [ -z "$src_count" ] || [ "$src_count" != "$dst_count" ]; then
    echo "      MISMATCH ${tbl}: source=${src_count:-missing} restored=${dst_count}" >&2
    FAILURES=$((FAILURES + 1))
  else
    echo "      OK ${tbl}: ${dst_count} rows"
  fi
done

src_rls="$(grep "^RLS:" "$COUNTS_FILE" | head -n1 | cut -d: -f2 | tr -d '[:space:]')"
dst_rls="$(docker exec "$RESTORE_CONTAINER" psql -U postgres -d postgres -v ON_ERROR_STOP=1 -tAc "select count(*) from pg_policies where schemaname = 'public';" | tr -d '[:space:]')"
if [ -z "$src_rls" ] || [ "$src_rls" != "$dst_rls" ] || [ "$dst_rls" -eq 0 ]; then
  echo "      MISMATCH RLS policies: source=${src_rls:-missing} restored=${dst_rls}" >&2
  FAILURES=$((FAILURES + 1))
else
  echo "      OK RLS policies: ${dst_rls}"
fi

# Verify bumi_api has SELECT/INSERT/UPDATE/DELETE on every RLS-enabled application table in public.
missing_grants="$(docker exec "$RESTORE_CONTAINER" psql -U postgres -d postgres -v ON_ERROR_STOP=1 -tAc "
select count(*)
from pg_class c
join pg_namespace n on n.oid = c.relnamespace
where n.nspname = 'public'
  and c.relkind = 'r'
  and c.relrowsecurity = true
  and not (
    has_table_privilege('bumi_api', c.oid, 'SELECT')
    and has_table_privilege('bumi_api', c.oid, 'INSERT')
    and has_table_privilege('bumi_api', c.oid, 'UPDATE')
    and has_table_privilege('bumi_api', c.oid, 'DELETE')
  );" | tr -d '[:space:]')"
rls_tables="$(docker exec "$RESTORE_CONTAINER" psql -U postgres -d postgres -v ON_ERROR_STOP=1 -tAc "
select count(*) from pg_class c join pg_namespace n on n.oid = c.relnamespace
where n.nspname = 'public' and c.relkind = 'r' and c.relrowsecurity = true;" | tr -d '[:space:]')"
if [ "$rls_tables" -eq 0 ] || [ "$missing_grants" -ne 0 ]; then
  echo "      MISMATCH bumi_api grants: rls_tables=${rls_tables} missing_grants=${missing_grants}" >&2
  FAILURES=$((FAILURES + 1))
else
  echo "      OK bumi_api grants: ${rls_tables}/${rls_tables} RLS tables covered"
fi

# PostGIS spatial_ref_sys holds no farm data; PUBLIC has read-only SELECT by default,
# so verify it stays outside RLS and has no write grant to bumi_api.
srs_exposed="$(docker exec "$RESTORE_CONTAINER" psql -U postgres -d postgres -v ON_ERROR_STOP=1 -tAc "
select count(*)
from pg_class c
join pg_namespace n on n.oid = c.relnamespace
where n.nspname = 'public'
  and c.relname = 'spatial_ref_sys'
  and (
    c.relrowsecurity = true
    or has_table_privilege('bumi_api', c.oid, 'INSERT')
    or has_table_privilege('bumi_api', c.oid, 'UPDATE')
    or has_table_privilege('bumi_api', c.oid, 'DELETE')
  );" | tr -d '[:space:]')"
if [ "$srs_exposed" -ne 0 ]; then
  echo "      UNEXPECTED spatial_ref_sys RLS/grant state (count=${srs_exposed})" >&2
  FAILURES=$((FAILURES + 1))
else
  echo "      OK spatial_ref_sys excluded from bumi_api grants"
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
