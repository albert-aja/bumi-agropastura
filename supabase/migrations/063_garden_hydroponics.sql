-- =====================================================================
-- 063_garden_hydroponics.sql
-- H2 Slice 7: Garden & Hydroponics (D2b).
-- Reuses growing_medium_profiles / growing_medium_profile_versions (009).
-- Adds 4 global medium templates, short crop cycles (hort_cycles), and
-- append-only nutrient/reservoir readings (hort_nutrient_readings).
-- Advisory range flags only; never diagnoses crop disease.
-- =====================================================================

-- 1. Seed 4 global growing medium profiles + v1 versions (idempotent)
insert into growing_medium_profiles (organization_id, code, name, medium_kind)
select null, v.code, v.name, v.medium_kind
from (values
    ('nft_leafy',     'NFT Leafy Solution', 'nft_solution'),
    ('dwc_raft',      'DWC Floating Raft',  'dwc_solution'),
    ('coco_drip',     'Coco Coir Drip',     'coco_coir'),
    ('rockwool_slab', 'Rockwool Slab',      'rockwool')
) as v(code, name, medium_kind)
where not exists (
    select 1 from growing_medium_profiles p
    where p.organization_id is null and p.code = v.code
);

insert into growing_medium_profile_versions (growing_medium_profile_id, version, params, notes)
select p.id, 1, v.params::jsonb, v.notes
from (values
    ('nft_leafy',     '{"targetEcMin": 1.2, "targetEcMax": 1.8, "targetPhMin": 5.5, "targetPhMax": 6.5, "targetTempMinC": 18, "targetTempMaxC": 24}', 'Default template for NFT leafy greens'),
    ('dwc_raft',      '{"targetEcMin": 1.0, "targetEcMax": 1.6, "targetPhMin": 5.5, "targetPhMax": 6.5, "targetTempMinC": 18, "targetTempMaxC": 24}', 'Default template for DWC floating raft'),
    ('coco_drip',     '{"targetEcMin": 1.5, "targetEcMax": 2.4, "targetPhMin": 5.5, "targetPhMax": 6.2, "targetTempMinC": 18, "targetTempMaxC": 26}', 'Default template for coco coir drip substrate'),
    ('rockwool_slab', '{"targetEcMin": 1.8, "targetEcMax": 2.8, "targetPhMin": 5.5, "targetPhMax": 6.0, "targetTempMinC": 18, "targetTempMaxC": 25}', 'Default template for rockwool slab substrate')
) as v(code, params, notes)
join growing_medium_profiles p
  on p.organization_id is null and p.code = v.code
on conflict (growing_medium_profile_id, version) do nothing;

-- 2. Short crop cycles for gardens, beds, greenhouses, and hydroponics
create table hort_cycles (
    id                        uuid primary key default gen_random_uuid(),
    farm_id                   uuid not null references farms(id),
    zone_id                   uuid not null,
    cycle_code                text not null check (length(btrim(cycle_code)) between 1 and 40),
    crop_name                 text not null check (length(btrim(crop_name)) between 1 and 120),
    variety                   text check (variety is null or length(btrim(variety)) <= 120),
    system_kind               text not null check (system_kind in (
        'open_bed', 'raised_bed', 'greenhouse_soil', 'nft', 'dwc', 'drip_substrate', 'aeroponic', 'other'
    )),
    growing_medium_version_id uuid references growing_medium_profile_versions(id),
    medium_label              text check (medium_label is null or length(btrim(medium_label)) <= 120),
    sown_on                   date not null,
    transplanted_on           date,
    expected_harvest_on       date,
    harvested_on              date,
    plant_count               int check (plant_count is null or plant_count >= 0),
    target_ec_min             numeric(6,3) check (target_ec_min is null or target_ec_min >= 0),
    target_ec_max             numeric(6,3) check (target_ec_max is null or target_ec_max >= 0),
    target_ph_min             numeric(4,2) check (target_ph_min is null or target_ph_min between 0 and 14),
    target_ph_max             numeric(4,2) check (target_ph_max is null or target_ph_max between 0 and 14),
    status                    text not null default 'active' check (status in (
        'planned', 'seeding', 'active', 'harvesting', 'completed', 'cancelled'
    )),
    yield_kg                  numeric(14,3) check (yield_kg is null or yield_kg >= 0),
    notes                     text check (notes is null or length(notes) <= 1000),
    created_by                uuid not null,
    created_at                timestamptz not null default now(),
    updated_at                timestamptz not null default now(),
    unique (farm_id, cycle_code),
    unique (id, farm_id),
    foreign key (zone_id, farm_id) references zones(id, farm_id),
    check (target_ec_min is null or target_ec_max is null or target_ec_max >= target_ec_min),
    check (target_ph_min is null or target_ph_max is null or target_ph_max >= target_ph_min),
    check (expected_harvest_on is null or expected_harvest_on >= sown_on),
    check (harvested_on is null or harvested_on >= sown_on)
);

create index if not exists ix_hort_cycles_farm_status
    on hort_cycles (farm_id, status, sown_on desc);

-- 3. Append-only nutrient & reservoir readings
create table hort_nutrient_readings (
    id                uuid primary key,
    farm_id           uuid not null references farms(id),
    zone_id           uuid not null,
    cycle_id          uuid,
    observed_at       timestamptz not null,
    ec_ms_cm          numeric(8,3) check (ec_ms_cm is null or ec_ms_cm >= 0),
    ph                numeric(4,2) check (ph is null or ph between 0 and 14),
    water_temp_c      numeric(5,2) check (water_temp_c is null or water_temp_c between -5 and 60),
    do_mg_l           numeric(6,2) check (do_mg_l is null or do_mg_l >= 0),
    reservoir_action  text not null default 'reading' check (reservoir_action in (
        'reading', 'top_up', 'nutrient_dose', 'ph_adjust', 'full_change'
    )),
    solution_volume_l numeric(10,2) check (solution_volume_l is null or solution_volume_l >= 0),
    note              text check (note is null or length(note) <= 1000),
    recorded_by       uuid not null,
    created_at        timestamptz not null default now(),
    corrects_id       uuid references hort_nutrient_readings(id),
    voided            boolean not null default false,
    foreign key (zone_id, farm_id) references zones(id, farm_id),
    foreign key (cycle_id, farm_id) references hort_cycles(id, farm_id)
);

create unique index if not exists ux_hort_nutrient_readings_corrects
    on hort_nutrient_readings (corrects_id) where corrects_id is not null;

create index if not exists ix_hort_nutrient_readings_farm_obs
    on hort_nutrient_readings (farm_id, observed_at desc);

create trigger trg_hort_nutrient_readings_append_only
    before update or delete on hort_nutrient_readings
    for each row execute function forbid_mutation();

create view current_hort_nutrient_readings with (security_invoker = true) as
    select r.*
      from hort_nutrient_readings r
     where not r.voided
       and not exists (select 1 from hort_nutrient_readings c where c.corrects_id = r.id);

-- 4. RLS: read-only for authenticated role; all writes go through Java API
alter table hort_cycles            enable row level security;
alter table hort_nutrient_readings enable row level security;

create policy hort_cycles_sel on hort_cycles
    for select using (auth_has_farm_role(farm_id, 'field_operator'));
create policy hort_nutrient_readings_sel on hort_nutrient_readings
    for select using (auth_has_farm_role(farm_id, 'field_operator'));

revoke insert, update, delete on hort_cycles, hort_nutrient_readings from authenticated;
grant select on hort_cycles, hort_nutrient_readings, current_hort_nutrient_readings to authenticated;
