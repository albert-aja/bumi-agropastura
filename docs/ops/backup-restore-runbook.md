# Backup & Restore Verification Runbook

This runbook defines the backup policy, recovery targets, encryption notes, and quarterly restore-drill procedure for Bumi Agropastura.

## 1. Recovery Objectives

| Tier | RPO (max data loss) | RTO (max recovery time) |
| --- | --- | --- |
| Primary PostgreSQL (Supabase / Postgres 16 + PostGIS) | <= 1 hour (WAL/PITR) or <= 24 hours (daily snapshot) | <= 2 hours |
| Attachment object storage (Supabase Storage / private S3 bucket) | <= 24 hours | <= 4 hours |

## 2. Scheduled Backup Policy

### PostgreSQL
- Enable managed daily snapshots (minimum 30-day retention) and Point-in-Time Recovery (PITR) where the hosting tier supports it.
- Keep an independent encrypted off-site logical backup (`pg_dump --format=custom --no-owner --no-privileges`) taken nightly by a dedicated read-only backup role.
- Never store backups in the same account/project without restricted retention/versioning.

### Attachment Storage (Photos & Documents)
- Keep buckets private (all clients stream through Spring Boot).
- Enable bucket versioning and/or cross-region replication to a separate encrypted backup bucket with 30–90 day retention.
- Record storage object manifest checks alongside the quarterly DB restore drill so attachment metadata rows (`attachments`) match backing objects.

## 3. Encryption at Rest
- Managed PostgreSQL and S3 / Supabase Storage volumes must have encryption at rest enabled (AES-256).
- Off-site logical dumps stored outside the managed provider must be encrypted before upload (e.g., `age` or KMS-backed SSE) with decryption keys held in the team vault — never committed to git or stored alongside the dump.

## 4. Automated Restore Verification Drill

Run `scripts/backup-restore-drill.sh` to verify that a dump restores cleanly into an ephemeral `postgis/postgis:16-3.4` container and preserves row counts, PostGIS, and RLS policies:

```bash
# Self-test against a fresh scratch PostGIS DB seeded from supabase/migrations + seed
./scripts/backup-restore-drill.sh --self-test

# Non-destructive drill against a real/staging PostgreSQL database
SOURCE_DB_URL="postgresql://backup_reader:***@db-host:5432/postgres" \
  ./scripts/backup-restore-drill.sh
```

The script checks row counts on:

- `farms`
- `zones`
- `batches`
- `calculation_runs`
- `water_balance_snapshots`
- `inv_ledger`
- `anomaly_alerts`
- `trace_lots`

It also verifies `postgis_version()` and `pg_policies` count in schema `public` match the source database.

## 5. Quarterly Restore Drill Checklist

- [ ] Confirm latest nightly PostgreSQL dump exists and size is within expected baseline.
- [ ] Run `./scripts/backup-restore-drill.sh` against the latest encrypted backup / staging replica.
- [ ] Verify all critical table row counts, PostGIS version, and RLS policy counts report `OK`.
- [ ] Spot-check 3 recent attachment records against private object storage to verify objects exist and match recorded SHA-256 / byte sizes.
- [ ] Confirm ephemeral containers and temporary dump files are cleaned up after the drill.
- [ ] Record drill date, elapsed duration (actual RTO), operator name, and any follow-up actions in the ops log.
