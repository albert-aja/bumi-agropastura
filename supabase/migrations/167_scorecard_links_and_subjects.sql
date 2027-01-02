-- Migration 166: Optional nullable labour/equipment linkage for scorecards +
-- extend cycle_targets / cycle_scorecards to hort_cycle, bioconversion_batch, and palm_block.
-- Existing unlinked rows stay NULL (never coerced to 0).

-- 1. Optional nullable attribution columns on labour & equipment logs
alter table crew_attendance
    add column if not exists aqua_cohort_id  uuid references aqua_cohorts(id),
    add column if not exists animal_group_id uuid references animal_groups(id);

alter table crew_piece_entries
    add column if not exists aqua_cohort_id  uuid references aqua_cohorts(id),
    add column if not exists animal_group_id uuid references animal_groups(id);

alter table equipment_logs
    add column if not exists aqua_cohort_id  uuid references aqua_cohorts(id),
    add column if not exists animal_group_id uuid references animal_groups(id),
    add column if not exists batch_id        uuid references batches(id);

create index if not exists ix_crew_attendance_cohort
    on crew_attendance (farm_id, aqua_cohort_id) where aqua_cohort_id is not null;
create index if not exists ix_crew_attendance_herd
    on crew_attendance (farm_id, animal_group_id) where animal_group_id is not null;
create index if not exists ix_crew_piece_entries_cohort
    on crew_piece_entries (farm_id, aqua_cohort_id) where aqua_cohort_id is not null;
create index if not exists ix_crew_piece_entries_herd
    on crew_piece_entries (farm_id, animal_group_id) where animal_group_id is not null;
create index if not exists ix_equipment_logs_cohort
    on equipment_logs (farm_id, aqua_cohort_id) where aqua_cohort_id is not null;
create index if not exists ix_equipment_logs_herd
    on equipment_logs (farm_id, animal_group_id) where animal_group_id is not null;
create index if not exists ix_equipment_logs_batch
    on equipment_logs (farm_id, batch_id) where batch_id is not null;

-- Recreate views so SELECT a.* exposes the new nullable linkage columns.
create or replace view current_crew_attendance with (security_invoker = true) as
    select a.*
      from crew_attendance a
     where not a.voided
       and not exists (select 1 from crew_attendance c where c.corrects_id = a.id);

create or replace view current_crew_piece_entries with (security_invoker = true) as
    select a.*
      from crew_piece_entries a
     where not a.voided
       and not exists (select 1 from crew_piece_entries c where c.corrects_id = a.id);

-- 2. Extend cycle_targets and cycle_scorecards subject_type check constraints
alter table cycle_targets drop constraint if exists cycle_targets_subject_type_check;
alter table cycle_targets add constraint cycle_targets_subject_type_check
    check (subject_type in ('aqua_cohort', 'batch', 'herd', 'hort_cycle', 'bioconversion_batch', 'palm_block'));

alter table cycle_scorecards drop constraint if exists cycle_scorecards_subject_type_check;
alter table cycle_scorecards add constraint cycle_scorecards_subject_type_check
    check (subject_type in ('aqua_cohort', 'batch', 'herd', 'hort_cycle', 'bioconversion_batch', 'palm_block'));

-- 3. Update RLS SELECT policies to map the new subject types to their farm scope
drop policy if exists cycle_targets_sel on cycle_targets;
create policy cycle_targets_sel on cycle_targets for select to authenticated using (
    auth_has_farm_role(farm_id, 'manager')
    and auth_has_farm_scope(farm_id, case subject_type
        when 'aqua_cohort' then 'aquaculture'
        when 'batch' then 'crop'
        when 'hort_cycle' then 'crop'
        when 'palm_block' then 'crop'
        when 'bioconversion_batch' then 'bioconversion'
        else 'livestock'
    end)
);

drop policy if exists cycle_scorecards_sel on cycle_scorecards;
create policy cycle_scorecards_sel on cycle_scorecards for select to authenticated using (
    auth_has_farm_role(farm_id, 'manager')
    and auth_has_farm_scope(farm_id, case subject_type
        when 'aqua_cohort' then 'aquaculture'
        when 'batch' then 'crop'
        when 'hort_cycle' then 'crop'
        when 'palm_block' then 'crop'
        when 'bioconversion_batch' then 'bioconversion'
        else 'livestock'
    end)
);

call public.apply_api_policies();
