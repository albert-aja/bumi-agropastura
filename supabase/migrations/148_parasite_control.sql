-- 148_parasite_control.sql
-- Livestock Parasite Control V1 (advisory only):
--   - Append-only interval-based antiparasitic schedule versions per herd
--   - Append-only acknowledge / defer audit events for parasite control cues
-- No seasonal or grazing-rotation triggers in V1; no automatic treatment/actuation.

create table if not exists lvs_parasite_schedules (
    id             uuid primary key,
    farm_id        uuid not null references farms(id),
    group_id       uuid not null references animal_groups(id),
    enabled        boolean not null default true,
    interval_days  integer check (interval_days is null or interval_days between 7 and 365),
    due_soon_days  integer not null default 7 check (due_soon_days between 1 and 60),
    target_note    text check (target_note is null or length(btrim(target_note)) between 1 and 300),
    created_by     uuid not null,
    created_at     timestamptz not null default clock_timestamp(),
    check (not enabled or interval_days is not null)
);

create index if not exists ix_lvs_parasite_schedules_farm_group
    on lvs_parasite_schedules (farm_id, group_id, created_at desc, id desc);

create trigger trg_lvs_parasite_schedules_append_only
    before update or delete on lvs_parasite_schedules
    for each row execute function forbid_mutation();

create table if not exists lvs_parasite_cue_events (
    id           uuid primary key,
    farm_id      uuid not null references farms(id),
    group_id     uuid not null references animal_groups(id),
    cue_key      text not null check (length(btrim(cue_key)) between 1 and 160),
    action       text not null check (action in ('acknowledge', 'defer')),
    defer_until  date,
    reason       text not null check (length(btrim(reason)) between 1 and 500),
    acted_by     uuid not null,
    created_at   timestamptz not null default clock_timestamp(),
    check (
        (action = 'defer' and defer_until is not null)
        or (action = 'acknowledge' and defer_until is null)
    )
);

create index if not exists ix_lvs_parasite_cue_events_farm_group
    on lvs_parasite_cue_events (farm_id, group_id, created_at desc, id desc);

create trigger trg_lvs_parasite_cue_events_append_only
    before update or delete on lvs_parasite_cue_events
    for each row execute function forbid_mutation();

alter table lvs_parasite_schedules enable row level security;
alter table lvs_parasite_cue_events enable row level security;

-- Read: field_operator+ ladder or active vet specialist with livestock scope.
-- Write schedules: manager+ ladder or active vet specialist with livestock scope.
-- Write cue events (acknowledge/defer): field_operator+ ladder or active vet specialist with livestock scope.
-- (Java enforces supervisor+ or vet for defer actions.)
create policy lvs_parasite_schedules_sel on lvs_parasite_schedules for select
    using (auth_has_farm_role_or_specialist(farm_id, 'field_operator', array['vet'], 'livestock'));
create policy lvs_parasite_schedules_api_ins on lvs_parasite_schedules for insert to bumi_api
    with check (auth_has_farm_role_or_specialist(farm_id, 'manager', array['vet'], 'livestock'));

create policy lvs_parasite_cue_events_sel on lvs_parasite_cue_events for select
    using (auth_has_farm_role_or_specialist(farm_id, 'field_operator', array['vet'], 'livestock'));
create policy lvs_parasite_cue_events_api_ins on lvs_parasite_cue_events for insert to bumi_api
    with check (auth_has_farm_role_or_specialist(farm_id, 'field_operator', array['vet'], 'livestock'));

call public.apply_api_policies();
