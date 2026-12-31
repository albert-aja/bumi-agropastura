-- When a herd or flock was placed and how old it was then, used for the flock age reminders.
alter table animal_groups add column if not exists placed_on date;
alter table animal_groups add column if not exists placed_age_days int not null default 0
    constraint animal_groups_placed_age_days_check check (placed_age_days between 0 and 1000);

call public.apply_api_policies();
