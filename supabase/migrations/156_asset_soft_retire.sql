-- =====================================================================
-- 156_asset_soft_retire.sql
-- Non-destructive soft retirement columns for blocks, zones, and
-- irrigation_lines, plus an index to support scheduled auto-activation
-- of planned crop batches by farm timezone date.
-- Historical readings, calculation runs, and profile versions are never
-- deleted or mutated.
-- =====================================================================

alter table blocks
    add column if not exists is_active boolean not null default true,
    add column if not exists retired_at timestamptz;

alter table zones
    add column if not exists retired_at timestamptz;

alter table irrigation_lines
    add column if not exists is_active boolean not null default true,
    add column if not exists retired_at timestamptz;

-- Support fast daily scheduled lookup of due planned batches.
create index if not exists ix_batches_planned_start
    on batches (farm_id, start_date)
    where status = 'planned';

call public.apply_api_policies();
