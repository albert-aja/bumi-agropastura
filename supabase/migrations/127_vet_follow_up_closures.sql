-- A follow-up a person marked as done. The visit itself stays as it was recorded: a correction would change its
-- id and break the links from care cases.
create table if not exists vet_follow_up_closures (
    id         uuid primary key,
    farm_id    uuid not null references farms(id),
    visit_id   uuid not null unique references vet_visits(id),
    note       text not null check (length(btrim(note)) between 1 and 500),
    closed_by  uuid not null,
    created_at timestamptz not null default now()
);

create index if not exists ix_vet_visits_follow_up
    on vet_visits (farm_id, follow_up_date) where follow_up_date is not null;

create trigger trg_vet_follow_up_closures_append_only
    before update or delete on vet_follow_up_closures
    for each row execute function forbid_mutation();

alter table vet_follow_up_closures enable row level security;

-- Same audience as vet_visits (123): a vet with livestock scope reads and closes.
create policy vet_follow_up_closures_sel on vet_follow_up_closures for select
    using (auth_has_farm_role_or_specialist(farm_id, 'field_operator', array['vet'], 'livestock'));
create policy vet_follow_up_closures_api_ins on vet_follow_up_closures for insert to bumi_api
    with check (auth_has_farm_role_or_specialist(farm_id, 'field_operator', array['vet'], 'livestock'));

call public.apply_api_policies();
