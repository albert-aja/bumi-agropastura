-- The planned harvest date of a pond cohort, used for the fasting reminder before harvest.
alter table aqua_cohorts add column if not exists planned_harvest_on date;

alter table aqua_cohorts add constraint aqua_cohorts_planned_harvest_check
    check (planned_harvest_on is null or planned_harvest_on >= start_date);

call public.apply_api_policies();
