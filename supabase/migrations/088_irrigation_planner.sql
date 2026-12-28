-- 088_irrigation_planner.sql
-- Slice 1: Irrigation planner auto-suggestions from accepted water balance snapshots,
-- with dedicated 'suggested' status, supervisor reject, and atomic replace ('superseded').
-- Advisory only: zero pump, valve, or actuator control.

-- =====================================================================
-- 1. Widen status check and add source / reject / supersede columns
-- =====================================================================
alter table irrigation_plans
    drop constraint irrigation_plans_status_check,
    add constraint irrigation_plans_status_check
        check (status in ('suggested', 'pending_approval', 'planned', 'rejected', 'cancelled', 'superseded'));

alter table irrigation_plans
    add column source                text not null default 'manual'
        check (source in ('manual', 'system_suggested')),
    add column source_snapshot_id    uuid references water_balance_snapshots(id),
    add column rejected_by           uuid,
    add column rejected_at           timestamptz,
    add column reject_reason         text,
    add column superseded_by_plan_id uuid references irrigation_plans(id),
    add column superseded_by         uuid,
    add column superseded_at         timestamptz,
    add column replace_reason        text;

alter table irrigation_plans
    add constraint ck_irrigation_plans_reject_complete
        check (num_nonnulls(rejected_at, rejected_by, reject_reason) in (0, 3)
               and (status <> 'rejected' or rejected_at is not null)),
    add constraint ck_irrigation_plans_source_snapshot
        check (source = 'manual' or source_snapshot_id is not null),
    add constraint ck_irrigation_plans_not_self_superseded
        check (superseded_by_plan_id is null or superseded_by_plan_id <> id);

-- One live suggestion per zone and date.
-- On recalculation replacement: update old row to 'superseded' FIRST, insert new 'suggested' row,
-- then backfill superseded_by_plan_id on the old row in the same transaction.
create unique index ux_irrigation_plans_live_suggestion
    on irrigation_plans (zone_id, plan_date)
    where status = 'suggested';

create index ix_irrigation_plans_source_snapshot
    on irrigation_plans (source_snapshot_id)
    where source_snapshot_id is not null;

-- =====================================================================
-- 2. Immutability & state-transition guard (no DELETE; core facts locked)
-- =====================================================================
create or replace function guard_irrigation_plans() returns trigger
language plpgsql as $$
begin
    if tg_op = 'DELETE' then
        raise exception 'irrigation_plans rows cannot be deleted' using errcode = '55000';
    end if;

    if new.id is distinct from old.id
       or new.farm_id is distinct from old.farm_id
       or new.zone_id is distinct from old.zone_id
       or new.irrigation_line_id is distinct from old.irrigation_line_id
       or new.plan_date is distinct from old.plan_date
       or new.planned_depth_mm is distinct from old.planned_depth_mm
       or new.start_time is distinct from old.start_time
       or new.duration_min is distinct from old.duration_min
       or new.source is distinct from old.source
       or new.source_snapshot_id is distinct from old.source_snapshot_id
       or new.created_by is distinct from old.created_by
       or new.created_at is distinct from old.created_at then
        raise exception 'core fields of irrigation_plans are immutable' using errcode = '55000';
    end if;

    if new.status = old.status then
        -- Allow one-time backfill of superseded_by_plan_id after inserting the replacement row.
        if old.status = 'superseded'
           and old.superseded_by_plan_id is null
           and new.superseded_by_plan_id is not null
           and (to_jsonb(new) - 'superseded_by_plan_id') = (to_jsonb(old) - 'superseded_by_plan_id') then
            return new;
        end if;
        raise exception 'irrigation_plans row already in status %', old.status using errcode = '55000';
    end if;

    if (old.status = 'suggested' and new.status in ('planned', 'rejected', 'superseded'))
       or (old.status = 'pending_approval' and new.status in ('planned', 'rejected', 'cancelled', 'superseded'))
       or (old.status = 'planned' and new.status in ('cancelled', 'superseded')) then
        return new;
    end if;

    raise exception 'invalid irrigation_plans status transition: % -> %', old.status, new.status
        using errcode = '55000';
end $$;

create trigger trg_irrigation_plans_guard
    before update or delete on irrigation_plans
    for each row execute function guard_irrigation_plans();

-- Refresh bumi_api policies/grants (no-op for existing irrigation_plans policies).
call public.apply_api_policies();
