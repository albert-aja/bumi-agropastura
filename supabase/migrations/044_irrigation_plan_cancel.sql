-- Who cancelled an irrigation plan, when and why. All nullable: planned and superseded plans have none, and a plan set to
-- 'cancelled' by hand before this migration stays as it is.
alter table irrigation_plans
    add column cancelled_by  uuid,
    add column cancelled_at  timestamptz,
    add column cancel_reason text;
