-- =====================================================================
-- 162_forage_measurements.sql
-- Grass measured per paddock, the daily dry matter need of a herd and
-- the minimum grass to leave. Together they give the days of grazing
-- left. Both tables are append-only: a wrong measurement is replaced by
-- a row that names it in corrects_id, and the newest need per date wins.
-- =====================================================================

alter table blocks
    add column min_residual_kg_dm_ha numeric(12,2)
        check (min_residual_kg_dm_ha is null or min_residual_kg_dm_ha >= 0);

create table forage_measurements (
    id              uuid primary key default gen_random_uuid(),
    farm_id         uuid not null references farms(id),
    block_id        uuid not null,
    measured_on     date not null,
    forage_kg_dm_ha numeric(12,2) not null check (forage_kg_dm_ha >= 0),
    method          text not null check (method in ('cut_and_weigh', 'plate_meter', 'visual')),
    corrects_id     uuid,
    note            text check (note is null or length(btrim(note)) <= 500),
    recorded_by     uuid not null,
    created_at      timestamptz not null default clock_timestamp(),
    unique (id, block_id, farm_id),
    -- a row is corrected once, by a row of the same paddock
    unique (corrects_id),
    check (corrects_id <> id),
    foreign key (block_id, farm_id) references blocks(id, farm_id),
    foreign key (corrects_id, block_id, farm_id) references forage_measurements(id, block_id, farm_id)
);

create index ix_forage_measurements_block
    on forage_measurements (farm_id, block_id, measured_on desc, created_at desc);

create table herd_forage_needs (
    id             uuid primary key default gen_random_uuid(),
    farm_id        uuid not null references farms(id),
    group_id       uuid not null,
    effective_from date not null,
    kg_dm_head_day numeric(8,3) not null check (kg_dm_head_day > 0),
    source_note    text not null check (length(btrim(source_note)) between 1 and 500),
    recorded_by    uuid not null,
    created_at     timestamptz not null default clock_timestamp(),
    foreign key (group_id, farm_id) references animal_groups(id, farm_id)
);

create index ix_herd_forage_needs_group
    on herd_forage_needs (farm_id, group_id, effective_from desc, created_at desc);

create trigger trg_forage_measurements_append_only
    before update or delete on forage_measurements
    for each row execute function forbid_mutation();

create trigger trg_herd_forage_needs_append_only
    before update or delete on herd_forage_needs
    for each row execute function forbid_mutation();

alter table forage_measurements enable row level security;
alter table herd_forage_needs enable row level security;

create policy forage_measurements_sel on forage_measurements
    for select using (auth_has_farm_role_or_specialist(farm_id, 'field_operator', array['vet'], 'livestock'));
create policy herd_forage_needs_sel on herd_forage_needs
    for select using (auth_has_farm_role_or_specialist(farm_id, 'field_operator', array['vet'], 'livestock'));

revoke insert, update, delete on forage_measurements, herd_forage_needs from authenticated;
grant select on forage_measurements, herd_forage_needs to authenticated;

call public.apply_api_policies();
