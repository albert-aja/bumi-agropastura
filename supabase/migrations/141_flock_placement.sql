-- How old a herd or flock was when it was placed, used for the flock age reminders. The date itself,
-- placed_on, comes from 132.
alter table animal_groups add column if not exists placed_age_days int not null default 0
    constraint animal_groups_placed_age_days_check check (placed_age_days between 0 and 1000);

call public.apply_api_policies();
