-- Age at weaning, in days. Null means unknown: no post-weaning watch is shown.
alter table species_profile_versions
    add column weaning_age_days int check (weaning_age_days > 0);

call public.apply_api_policies();
