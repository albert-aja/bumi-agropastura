-- =====================================================================
-- 097_base_integrity_hardening.sql
-- Base Freeze PR B:
--   1. Explicit pk_unit ('element' | 'oxide', default 'oxide') on block_nutrient_plans.
--   2. Halal-estate & porcine (PIG) opt-in guard columns on farms.
--   3. R3 telemetry retention support (index on device_positions(received_at, id) +
--      controlled retention purge bypass on telemetry_readings & device_positions).
--   4. R7 drop duplicate idx_telemetry_readings_received (subsumed by idx_telemetry_readings_received_id).
-- =====================================================================

-- 1. Explicit P/K unit basis on seasonal nutrient plans
alter table block_nutrient_plans
    add column if not exists pk_unit text not null default 'oxide'
        check (pk_unit in ('element', 'oxide'));

-- 2. Farm-level Halal-estate & porcine opt-in guard (Halal estates can never enable porcine)
alter table farms
    add column if not exists halal_designated boolean not null default false,
    add column if not exists allow_porcine    boolean not null default false;

alter table farms drop constraint if exists ck_farms_halal_porcine;
alter table farms
    add constraint ck_farms_halal_porcine check (not (halal_designated and allow_porcine));

-- 3. R7: drop duplicate single-column received_at index (covered by idx_telemetry_readings_received_id)
drop index if exists idx_telemetry_readings_received;

-- 4. R3: supporting index for batched retention deletes on device_positions
create index if not exists ix_device_positions_received_id
    on device_positions (received_at, id);

-- 5. R3: allow scheduled retention worker to purge expired raw telemetry/positions
--    while keeping UPDATE and all ad-hoc DELETEs strictly forbidden (errcode 55000).
create or replace function forbid_telemetry_mutation() returns trigger language plpgsql as $$
begin
    if tg_op = 'DELETE' and current_setting('bumi.telemetry_retention_purge', true) = 'on' then
        return old;
    end if;
    raise exception '% on % is not allowed (immutable / append-only)', tg_op, tg_table_name
        using errcode = '55000';
end $$;

drop trigger if exists trg_telemetry_readings_append_only on telemetry_readings;
create trigger trg_telemetry_readings_append_only
    before update or delete on telemetry_readings
    for each row execute function forbid_telemetry_mutation();

drop trigger if exists trg_device_positions_append_only on device_positions;
create trigger trg_device_positions_append_only
    before update or delete on device_positions
    for each row execute function forbid_telemetry_mutation();

call public.apply_api_policies();

