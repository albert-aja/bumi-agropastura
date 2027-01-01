-- =====================================================================
-- 160_cohort_lineage.sql
-- Which cohorts a cohort came from. Append-only: a wrong link is
-- withdrawn by a later 'unlink' row, and the newest row per pair counts.
-- The two ids are polymorphic, so the service checks they exist on the
-- farm and that no link closes a circle.
-- =====================================================================

create table cohort_lineage_links (
    id          uuid primary key default gen_random_uuid(),
    farm_id     uuid not null references farms(id),
    child_type  text not null check (child_type in
        ('animal_group', 'aqua_cohort', 'crop_batch', 'nursery_batch', 'bioconversion_batch')),
    child_id    uuid not null,
    parent_type text not null check (parent_type in
        ('animal_group', 'aqua_cohort', 'crop_batch', 'nursery_batch', 'bioconversion_batch')),
    parent_id   uuid not null,
    action      text not null default 'link' check (action in ('link', 'unlink')),
    note        text check (note is null or length(btrim(note)) <= 500),
    recorded_by uuid not null,
    created_at  timestamptz not null default clock_timestamp(),
    check (child_id <> parent_id),
    -- like from like, except a nursery batch transplanted into a field batch
    check (child_type = parent_type or (child_type = 'crop_batch' and parent_type = 'nursery_batch'))
);

create index ix_cohort_lineage_child on cohort_lineage_links (farm_id, child_id, parent_id, created_at desc);
create index ix_cohort_lineage_parent on cohort_lineage_links (farm_id, parent_id);

create trigger trg_cohort_lineage_links_append_only
    before update or delete on cohort_lineage_links
    for each row execute function forbid_mutation();

create view current_cohort_lineage with (security_invoker = true) as
    select * from (
        select distinct on (child_id, parent_id) *
          from cohort_lineage_links
         order by child_id, parent_id, created_at desc, id desc
    ) latest
     where action = 'link';

alter table cohort_lineage_links enable row level security;

create policy cohort_lineage_sel on cohort_lineage_links
    for select to authenticated using (auth_has_farm_role(farm_id, 'field_operator'));

revoke insert, update, delete on cohort_lineage_links from authenticated;
grant select on cohort_lineage_links, current_cohort_lineage to authenticated;

call public.apply_api_policies();
