-- List indexes for paginated alert and stock-movement endpoints.
create index ix_alerts_farm_seen on anomaly_alerts (farm_id, last_seen_date desc, created_at desc, id desc);
create index ix_inv_ledger_farm_created on inv_ledger (farm_id, created_at desc, id desc);
