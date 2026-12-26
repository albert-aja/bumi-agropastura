-- =====================================================================
-- 044_block_nutrient_entries.sql
-- Block nutrient ledger entries typed in by hand (homemade fertilizer comes from 011 credits).
-- Append-only: a wrong entry is cancelled by a 'void' row.
-- =====================================================================
create table block_nutrient_entries (
    id             uuid primary key default gen_random_uuid(),
    seq            bigint generated always as identity,
    farm_id        uuid not null references farms(id),
    block_id       uuid not null,
    kind           text not null check (kind in ('soil_baseline', 'purchased_input', 'crop_removal', 'void')),
    entry_date     date not null,
    n_kg           numeric(14,4) not null check (n_kg >= 0),
    p_kg           numeric(14,4) not null check (p_kg >= 0),
    k_kg           numeric(14,4) not null check (k_kg >= 0),
    -- what p_kg and k_kg are counted as; null = not known. Values are stored as entered, never converted.
    pk_unit        text check (pk_unit in ('element', 'oxide')),
    voids_entry_id uuid unique references block_nutrient_entries(id),
    note           text check (note is null or length(note) <= 1000),
    recorded_by    uuid not null,
    created_at     timestamptz not null default now(),
    foreign key (block_id, farm_id) references blocks(id, farm_id),
    constraint ck_block_nutrient_void check ((kind = 'void') = (voids_entry_id is not null))
);
create index ix_block_nutrient_entries_block on block_nutrient_entries (farm_id, block_id, entry_date);

create trigger trg_block_nutrient_entries_append_only before update or delete on block_nutrient_entries
    for each row execute function forbid_mutation();

alter table block_nutrient_entries enable row level security;
create policy block_nutrient_entries_sel on block_nutrient_entries for select
    using (auth_has_farm_role(farm_id, 'field_operator'));
grant select on block_nutrient_entries to authenticated;

-- the same label for the batch recipe and the credits made from it; rows from before stay unknown
alter table fertilizer_batches add column pk_unit text check (pk_unit in ('element', 'oxide'));
alter table fertilizer_nutrient_credits add column pk_unit text check (pk_unit in ('element', 'oxide'));
