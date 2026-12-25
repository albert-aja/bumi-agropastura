alter table irrigation_plans
    drop constraint irrigation_plans_status_check,
    add constraint irrigation_plans_status_check
        check (status in ('pending_approval', 'planned', 'cancelled', 'superseded'));
alter table irrigation_plans
    add column approved_by uuid,
    add column approved_at timestamptz;

drop policy irrigation_plans_ins on irrigation_plans;
create policy irrigation_plans_ins on irrigation_plans for insert
    with check (auth_has_farm_role(farm_id, 'field_operator'));

create table farm_crop_stage_durations (
    farm_id                 uuid not null references farms(id),
    crop_profile_version_id uuid not null references crop_profile_versions(id),
    stage                   text not null,
    duration_days           int not null check (duration_days between 1 and 730),
    updated_by              uuid not null,
    updated_at              timestamptz not null default now(),
    primary key (farm_id, crop_profile_version_id, stage)
);
alter table farm_crop_stage_durations enable row level security;
create policy farm_crop_stage_durations_sel on farm_crop_stage_durations for select
    using (auth_has_farm_role(farm_id, 'field_operator'));
create policy farm_crop_stage_durations_ins on farm_crop_stage_durations for insert
    with check (auth_has_farm_role(farm_id, 'manager'));
create policy farm_crop_stage_durations_upd on farm_crop_stage_durations for update
    using (auth_has_farm_role(farm_id, 'manager'))
    with check (auth_has_farm_role(farm_id, 'manager'));
