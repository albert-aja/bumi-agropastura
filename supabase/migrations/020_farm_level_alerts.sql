-- Some alerts belong to a farm, not a zone (e.g. a fertilizer batch near its shelf-life end).
-- The (zone_id, farm_id) foreign key is skipped when zone_id is null; farm_id keeps its own key.
alter table anomaly_alerts alter column zone_id drop not null;
