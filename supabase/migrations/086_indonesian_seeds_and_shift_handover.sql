-- Wave 2, PR 8: Tier 2 Indonesian Master-Data Seeds & Append-Only Shift Handover Logbook
-- Every newly seeded version carries PLACEHOLDER pending expert review.
-- Never seeds Luwak, Crocodile, or field Wheat. PIG explicitly marked opt-in / excluded from Halal estates.
-- Tier 2 aqua_profile_versions keep ALL water-quality limits NULL (never invent fake safe bands).

-- ---------------------------------------------------------------------
-- 1. Tier 2 Indonesian crop_profiles + v1 crop_profile_versions
-- ---------------------------------------------------------------------
insert into crop_profiles (code, name, category) values
    ('PADI',    'Paddy Rice (Padi)', 'annual_row'),
    ('RUBBER',  'Rubber (Karet)',    'perennial_tree'),
    ('COCOA',   'Cocoa (Kakao)',     'perennial_tree'),
    ('COFFEE',  'Coffee (Kopi)',     'perennial_tree'),
    ('COCONUT', 'Coconut (Kelapa)',  'perennial_tree'),
    ('CASSAVA', 'Cassava (Singkong)','annual_row'),
    ('CHILI',   'Chili (Cabai)',     'annual_row'),
    ('SHALLOT', 'Shallot (Bawang Merah)', 'annual_row'),
    ('BANANA',  'Banana (Pisang)',   'perennial_tree')
on conflict do nothing;

insert into crop_profile_versions (crop_profile_id, version, params, notes)
select p.id, 1, '{"stages":{}}'::jsonb, 'PLACEHOLDER pending agronomy review'
  from crop_profiles p
 where p.organization_id is null
   and p.code in ('PADI', 'RUBBER', 'COCOA', 'COFFEE', 'COCONUT', 'CASSAVA', 'CHILI', 'SHALLOT', 'BANANA')
on conflict (crop_profile_id, version) do nothing;

-- ---------------------------------------------------------------------
-- 2. Tier 2 Indonesian soil_profiles + v1 soil_profile_versions
-- ---------------------------------------------------------------------
insert into soil_profiles (code, name) values
    ('peat',     'Peat (Gambut)'),
    ('ultisol',  'Ultisol (Podzolik Merah Kuning)'),
    ('latosol',  'Latosol'),
    ('andosol',  'Andosol'),
    ('alluvial', 'Alluvial (Aluvial)')
on conflict do nothing;

insert into soil_profile_versions (
    soil_profile_id, version, field_capacity_mm, wilting_point_mm,
    max_daily_drainage_rate_mm, readily_available_fraction, runoff_factor, notes
)
select p.id, 1,
       v.fc, v.wp, v.drain, v.raw_frac, v.runoff,
       'PLACEHOLDER pending agronomy/soil science review'
  from soil_profiles p
  join (values
      ('peat',     260.00, 120.00, 15.00, 0.500, 0.150),
      ('ultisol',  165.00,  85.00, 18.00, 0.450, 0.300),
      ('latosol',  175.00,  90.00, 20.00, 0.500, 0.250),
      ('andosol',  210.00,  95.00, 25.00, 0.550, 0.180),
      ('alluvial', 190.00,  90.00, 12.00, 0.500, 0.200)
  ) as v(code, fc, wp, drain, raw_frac, runoff) on v.code = p.code
 where p.organization_id is null
on conflict (soil_profile_id, version) do nothing;

-- ---------------------------------------------------------------------
-- 3. Tier 2 Indonesian species_profiles + v1 species_profile_versions
-- ---------------------------------------------------------------------
insert into species_profiles (code, name, category, species_key, purpose) values
    ('BUFFALO',         'Buffalo (Kerbau)',        'ruminant',  'buffalo', 'meat'),
    ('SHEEP',           'Sheep (Domba)',           'ruminant',  'sheep',   'meat'),
    ('POULTRY_KAMPUNG', 'Kampung Chicken',         'poultry',   'poultry', 'meat'),
    ('DUCK',            'Duck (Bebek / Itik)',     'poultry',   'poultry', 'egg'),
    ('QUAIL',           'Quail (Puyuh)',           'poultry',   'poultry', 'egg'),
    ('PIG',             'Pig (Babi — non-Halal)',  'monogastric', 'pig',   'meat')
on conflict do nothing;

insert into species_profile_versions (
    species_profile_id, version, params, notes,
    tracking_mode, tracking_unit, uses_feed, feed_mode, harvest_mode, output_types,
    gestation_days, oestrous_cycle_days
)
select p.id, 1, '{}'::jsonb,
       case p.code
           when 'PIG' then 'PLACEHOLDER pending veterinary/husbandry review — opt-in only, excluded from Halal estates'
           else 'PLACEHOLDER pending veterinary/husbandry review'
       end,
       v.tracking_mode, v.tracking_unit, true, v.feed_mode, v.harvest_mode, v.output_types,
       v.gestation_days, v.oestrous_cycle_days
  from species_profiles p
  join (values
      ('BUFFALO',         'individual',  'head', 'dmi_ration', 'mixed',     array['live_animal', 'milk']::text[], 310, 21),
      ('SHEEP',           'individual',  'head', 'dmi_ration', 'mixed',     array['live_animal', 'wool']::text[], 147, 17),
      ('POULTRY_KAMPUNG', 'batch_flock', 'head', 'fcr_batch',  'terminal',  array['live_animal']::text[],         null, null),
      ('DUCK',            'batch_flock', 'head', 'fcr_batch',  'recurring', array['egg']::text[],                 null, null),
      ('QUAIL',           'batch_flock', 'head', 'fcr_batch',  'recurring', array['egg']::text[],                 null, null),
      ('PIG',             'individual',  'head', 'fcr_batch',  'terminal',  array['live_animal']::text[],         114, 21)
  ) as v(code, tracking_mode, tracking_unit, feed_mode, harvest_mode, output_types, gestation_days, oestrous_cycle_days)
    on v.code = p.code
 where p.organization_id is null
on conflict (species_profile_id, version) do nothing;

-- ---------------------------------------------------------------------
-- 4. Tier 2 Indonesian aqua_profiles + v1 aqua_profile_versions (ALL limits NULL)
-- ---------------------------------------------------------------------
insert into aqua_profiles (code, name, commodity_group, uses_feed) values
    ('TILAPIA', 'Tilapia (Nila)',      'finfish_fresh_brackish', true),
    ('GURAME',  'Gourami (Gurame)',    'finfish_fresh_brackish', true),
    ('PATIN',   'Pangasius (Patin)',   'finfish_fresh_brackish', true),
    ('CARP',    'Common carp (Ikan Mas)', 'finfish_fresh_brackish', true)
on conflict do nothing;

-- All water-quality limits remain NULL (aqua_profile_versions has no notes column;
-- NULL limits trigger the PR 1 "no water-quality limits configured" warning).
insert into aqua_profile_versions (aqua_profile_id, version_no, effective_from)
select p.id, 1, '1970-01-01'
  from aqua_profiles p
 where p.organization_id is null
   and p.code in ('TILAPIA', 'GURAME', 'PATIN', 'CARP')
on conflict (aqua_profile_id, version_no) do nothing;

-- ---------------------------------------------------------------------
-- 5. Local Indonesian trade UOMs (respecting existing dimension CHECK)
-- ---------------------------------------------------------------------
insert into uom_definitions (code, name, dimension, base_uom_code, to_base_factor) values
    ('kuintal', 'Kuintal (100 kg)',    'mass',          'kg',     100),
    ('sak',     'Sack (Sak)',          'count',         'unit',   1),
    ('karung',  'Woven bag (Karung)',  'count',         'unit',   1),
    ('kg_ha',   'kg per hectare',      'concentration', 'kg_ha',  1),
    ('L_ha',    'Litre per hectare',   'concentration', 'L_ha',   1)
on conflict (code) do nothing;

-- ---------------------------------------------------------------------
-- 6. Append-only Shift Handover Logbook
-- ---------------------------------------------------------------------
create table if not exists shift_handovers (
    id            uuid primary key default gen_random_uuid(),
    farm_id       uuid not null references farms(id) on delete cascade,
    shift_label   text not null check (shift_label in ('morning', 'afternoon', 'night', 'daily')),
    domain        text not null default 'all' check (domain in ('all', 'crop', 'livestock', 'aquaculture', 'water', 'equipment', 'inventory')),
    note          text not null check (btrim(note) <> ''),
    snapshot_json jsonb not null default '{}'::jsonb,
    recorded_by   uuid not null,
    created_at    timestamptz not null default now()
);

create index if not exists ix_shift_handovers_farm_created
    on shift_handovers (farm_id, created_at desc);

drop trigger if exists trg_shift_handovers_immutable on shift_handovers;
create trigger trg_shift_handovers_immutable
    before update or delete on shift_handovers
    for each row execute function forbid_mutation();

alter table shift_handovers enable row level security;

drop policy if exists shift_handovers_read on shift_handovers;
create policy shift_handovers_read on shift_handovers
    for select to authenticated
    using (auth_has_farm_role(farm_id, 'field_operator'));

revoke insert, update, delete on shift_handovers from authenticated;
