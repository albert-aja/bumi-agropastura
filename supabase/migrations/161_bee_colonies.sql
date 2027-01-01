-- =====================================================================
-- 161_bee_colonies.sql
-- A hive is a registered animal (lvs_animals) of a colony-tracked herd.
-- A hive made by a split names the hive it came from; guard_lvs_animal()
-- already keeps that fact unchangeable. Hive inspections are append-only:
-- a wrong one is corrected by a later row that names it.
-- =====================================================================

alter table lvs_animals
    add column parent_colony_id uuid,
    add constraint lvs_animals_parent_colony_fk
        foreign key (parent_colony_id, farm_id) references lvs_animals(id, farm_id),
    add constraint lvs_animals_parent_colony_not_self check (parent_colony_id <> id);

create index ix_livestock_events_animal_output on livestock_events (animal_id)
    where animal_id is not null and event_type = 'output';

create table colony_inspections (
    id           uuid primary key default gen_random_uuid(),
    farm_id      uuid not null references farms(id),
    colony_id    uuid not null,
    inspected_on date not null,
    queen_seen   boolean,
    brood        text check (brood in ('none', 'low', 'normal', 'high')),
    stores       text check (stores in ('none', 'low', 'normal', 'high')),
    temperament  text check (temperament in ('calm', 'nervous', 'aggressive')),
    pest_note    text check (length(btrim(pest_note)) between 1 and 300),
    note         text check (length(btrim(note)) between 1 and 500),
    corrects_id  uuid,
    recorded_by  uuid not null,
    created_at   timestamptz not null default clock_timestamp(),
    unique (id, colony_id),
    unique (corrects_id),
    foreign key (colony_id, farm_id) references lvs_animals(id, farm_id),
    -- a correction always stays on the same hive
    foreign key (corrects_id, colony_id) references colony_inspections(id, colony_id),
    check (corrects_id <> id),
    check (num_nonnulls(queen_seen, brood, stores, temperament, pest_note, note) > 0)
);

create index ix_colony_inspections_colony on colony_inspections (farm_id, colony_id, inspected_on desc);

create trigger trg_colony_inspections_append_only
    before update or delete on colony_inspections
    for each row execute function forbid_mutation();

alter table colony_inspections enable row level security;

create policy colony_inspections_sel on colony_inspections
    for select using (auth_has_farm_role_or_specialist(farm_id, 'field_operator', array['vet'], 'livestock'));

revoke insert, update, delete on colony_inspections from authenticated;
grant select on colony_inspections to authenticated;

call public.apply_api_policies();
