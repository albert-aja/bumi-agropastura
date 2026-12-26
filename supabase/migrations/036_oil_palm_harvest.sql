-- =====================================================================
-- 036_oil_palm_harvest.sql
-- Oil palm harvest (panen): block planting year & target rotation days,
-- append-only harvest entries (bunch count, optional weight & losses).
-- Blank optional measurements stay NULL (never coerced to 0).
-- All writes go through the Java API; RLS grants read only.
-- =====================================================================

alter table blocks
    add column planting_year int check (planting_year between 1950 and 2100);

alter table blocks
    add column target_rotation_days int check (target_rotation_days between 1 and 60);

create table palm_harvest_entries (
    id                   uuid primary key,
    farm_id              uuid not null references farms(id),
    block_id             uuid not null,
    zone_id              uuid,
    harvest_date         date not null,
    bunch_count          int not null check (bunch_count >= 0),
    total_weight_kg      numeric(14,3) check (total_weight_kg >= 0),
    unharvested_bunches  int check (unharvested_bunches >= 0),
    uncollected_bunches  int check (uncollected_bunches >= 0),
    loose_fruit_loss_kg  numeric(10,3) check (loose_fruit_loss_kg >= 0),
    harvester_name       text check (harvester_name is null or length(btrim(harvester_name)) <= 120),
    note                 text check (note is null or length(note) <= 2000),
    observed_at          timestamptz not null,
    recorded_by          uuid not null,
    created_at           timestamptz not null default now(),
    foreign key (block_id, farm_id) references blocks(id, farm_id),
    foreign key (zone_id, farm_id) references zones(id, farm_id)
);

create index ix_palm_harvest_farm_date
    on palm_harvest_entries (farm_id, harvest_date desc, created_at desc);

create index ix_palm_harvest_block_date
    on palm_harvest_entries (farm_id, block_id, harvest_date desc, created_at desc);

create trigger trg_palm_harvest_entries_append_only
    before update or delete on palm_harvest_entries
    for each row execute function forbid_mutation();

alter table palm_harvest_entries enable row level security;

create policy palm_harvest_entries_sel on palm_harvest_entries
    for select using (auth_has_farm_role(farm_id, 'field_operator'));

revoke insert, update, delete on palm_harvest_entries from authenticated;
grant select on palm_harvest_entries to authenticated;
