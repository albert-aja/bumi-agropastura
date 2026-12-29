-- =====================================================================
-- 114_bioconversion_substrate.sql
-- Domain Follow-Up #4B: Phase 3 bioconversion_substrate
-- (Black Soldier Fly maggot waste-to-protein + frass, Jamur Tiram, Jamur Merang)
--
-- Advisory and record-keeping only:
--   * Zero mister, humidifier, fan, heater, or actuator control endpoints.
--   * Opt-in module gate: bioconversion_substrate (default false, matching aquaculture).
--   * Append-only & immutable: bioconversion_profile_versions, bioconversion_events,
--     and substrate_climate_readings use forbid_mutation(), SELECT-only RLS for
--     active members, and direct authenticated writes revoked.
--   * Every seeded global profile version is idempotent and marked:
--     'PLACEHOLDER pending entomology/mycology review'.
--   * Luwak, Crocodile, and field-grown Wheat remain permanently excluded.
-- =====================================================================

-- ---------------------------------------------------------------------
-- 1. Opt-in module flag (default false), farm scope, and ledger reference type
-- ---------------------------------------------------------------------
alter table org_module_configs drop constraint org_module_configs_module_key_check;
alter table org_module_configs add constraint org_module_configs_module_key_check check (module_key in (
    'crop_plantation', 'horticulture_hydroponics', 'livestock', 'water_iot',
    'field_ops', 'inventory', 'health_biosecurity',
    'post_production', 'commerce_b2b', 'ag_business', 'aquaculture',
    'bioconversion_substrate'));

create or replace function seed_default_org_modules()
returns trigger language plpgsql security definer set search_path = public as $$
begin
    insert into org_module_configs (organization_id, module_key, enabled)
    values
        (new.id, 'crop_plantation',          true),
        (new.id, 'horticulture_hydroponics', true),
        (new.id, 'livestock',                true),
        (new.id, 'water_iot',                true),
        (new.id, 'field_ops',                true),
        (new.id, 'inventory',                true),
        (new.id, 'health_biosecurity',       true),
        (new.id, 'ag_business',              true),
        (new.id, 'post_production',          false),
        (new.id, 'commerce_b2b',             false),
        (new.id, 'aquaculture',              false),
        (new.id, 'bioconversion_substrate',  false)
    on conflict (organization_id, module_key) do nothing;
    return new;
end $$;

insert into org_module_configs (organization_id, module_key, enabled)
select id, 'bioconversion_substrate', false from organizations
on conflict (organization_id, module_key) do nothing;

alter table farm_memberships drop constraint ck_fm_scopes;
alter table farm_memberships add constraint ck_fm_scopes check (
    cardinality(scopes) > 0
    and scopes <@ array['all', 'crop', 'livestock', 'inventory', 'equipment', 'post_production', 'commerce',
                        'water', 'sensors', 'map', 'field_ops', 'aquaculture', 'bioconversion']::text[]);

alter table org_member_invites drop constraint if exists ck_omi_scopes;
alter table org_member_invites add constraint ck_omi_scopes check (
    cardinality(scopes) > 0
    and scopes <@ array['all', 'crop', 'livestock', 'inventory', 'equipment', 'post_production', 'commerce',
                        'water', 'sensors', 'map', 'field_ops', 'aquaculture', 'bioconversion']::text[]);

alter table inv_ledger drop constraint if exists ck_inv_ledger_reference_type;
alter table inv_ledger
    add constraint ck_inv_ledger_reference_type
    check (reference_type in (
        'work_order', 'zone', 'herd', 'aqua_cohort', 'bioconversion_batch',
        'equipment', 'reservation', 'manual'
    ));

-- ---------------------------------------------------------------------
-- 2. Versioned catalog (bioconversion_profiles + bioconversion_profile_versions)
-- ---------------------------------------------------------------------
create table bioconversion_profiles (
    id              uuid primary key default gen_random_uuid(),
    organization_id uuid references organizations(id),
    code            text not null check (length(btrim(code)) between 1 and 60),
    name            text not null check (length(btrim(name)) between 1 and 160),
    category        text not null check (category in ('insect_protein', 'mushroom')),
    created_at      timestamptz not null default now()
);

create unique index ux_bioconversion_profiles_code_org
    on bioconversion_profiles (code, coalesce(organization_id, '00000000-0000-0000-0000-000000000000'::uuid));

create table bioconversion_profile_versions (
    id                              uuid primary key default gen_random_uuid(),
    profile_id                      uuid not null references bioconversion_profiles(id),
    version_no                      int not null check (version_no > 0),
    tracking_unit                   text not null check (tracking_unit in ('tray', 'bag', 'kg', 'unit')),
    harvest_mode                    text not null check (harvest_mode in ('terminal', 'recurring', 'mixed')),
    primary_output_type             text not null check (length(btrim(primary_output_type)) between 1 and 60),
    byproduct_output_types          text[] not null default '{}'::text[],
    cycle_days_est                  int check (cycle_days_est is null or cycle_days_est > 0),
    target_temp_min_c               numeric(5,2),
    target_temp_max_c               numeric(5,2),
    target_rh_min_pct               numeric(5,2) check (target_rh_min_pct is null or target_rh_min_pct between 0 and 100),
    target_rh_max_pct               numeric(5,2) check (target_rh_max_pct is null or target_rh_max_pct between 0 and 100),
    target_co2_max_ppm              numeric(7,1) check (target_co2_max_ppm is null or target_co2_max_ppm >= 0),
    target_substrate_moisture_min_pct numeric(5,2) check (target_substrate_moisture_min_pct is null or target_substrate_moisture_min_pct between 0 and 100),
    target_substrate_moisture_max_pct numeric(5,2) check (target_substrate_moisture_max_pct is null or target_substrate_moisture_max_pct between 0 and 100),
    notes                           text,
    created_at                      timestamptz not null default now(),
    unique (profile_id, version_no),
    check (target_temp_min_c is null or target_temp_max_c is null or target_temp_max_c >= target_temp_min_c),
    check (target_rh_min_pct is null or target_rh_max_pct is null or target_rh_max_pct >= target_rh_min_pct),
    check (target_substrate_moisture_min_pct is null or target_substrate_moisture_max_pct is null or target_substrate_moisture_max_pct >= target_substrate_moisture_min_pct)
);

create trigger trg_bioconversion_profile_versions_immutable
    before update or delete on bioconversion_profile_versions
    for each row execute function forbid_mutation();

-- Seed 3 global v1 profiles (idempotent; NULL targets until entomology/mycology review)
insert into bioconversion_profiles (organization_id, code, name, category)
values
    (null, 'BSF_MAGGOT',   'Magot BSF / Black Soldier Fly',         'insect_protein'),
    (null, 'JAMUR_TIRAM',  'Jamur Tiram / Oyster Mushroom',         'mushroom'),
    (null, 'JAMUR_MERANG', 'Jamur Merang / Straw Mushroom',         'mushroom')
on conflict (code, coalesce(organization_id, '00000000-0000-0000-0000-000000000000'::uuid)) do nothing;

insert into bioconversion_profile_versions (
    profile_id, version_no, tracking_unit, harvest_mode,
    primary_output_type, byproduct_output_types,
    cycle_days_est,
    target_temp_min_c, target_temp_max_c,
    target_rh_min_pct, target_rh_max_pct,
    target_co2_max_ppm,
    target_substrate_moisture_min_pct, target_substrate_moisture_max_pct,
    notes
)
select p.id, 1, v.tracking_unit, v.harvest_mode,
       v.primary_output_type, v.byproduct_output_types,
       null, null, null, null, null, null, null, null,
       'PLACEHOLDER pending entomology/mycology review'
  from bioconversion_profiles p
  join (values
    ('BSF_MAGGOT',   'tray', 'terminal',  'fresh_larvae',   array['frass']::text[]),
    ('JAMUR_TIRAM',  'bag',  'recurring', 'fresh_mushroom', array['spent_substrate']::text[]),
    ('JAMUR_MERANG', 'bag',  'recurring', 'fresh_mushroom', array['spent_substrate']::text[])
  ) as v(code, tracking_unit, harvest_mode, primary_output_type, byproduct_output_types) on v.code = p.code
 where p.organization_id is null
on conflict (profile_id, version_no) do nothing;

-- ---------------------------------------------------------------------
-- 3. Spatial units, batches, append-only events, and append-only climate readings
-- ---------------------------------------------------------------------
create table substrate_units (
    id             uuid primary key default gen_random_uuid(),
    farm_id        uuid not null references farms(id),
    code           text not null check (length(btrim(code)) between 1 and 60),
    name           text not null check (length(btrim(name)) between 1 and 160),
    unit_type      text not null check (unit_type in ('tray_rack', 'biopod', 'mushroom_house', 'bunker')),
    capacity_units int check (capacity_units is null or capacity_units > 0),
    active         boolean not null default true,
    created_at     timestamptz not null default now(),
    unique (farm_id, code),
    unique (id, farm_id)
);

create index ix_substrate_units_farm on substrate_units (farm_id, active, code);

create table bioconversion_batches (
    id                     uuid primary key default gen_random_uuid(),
    farm_id                uuid not null references farms(id),
    substrate_unit_id      uuid not null references substrate_units(id),
    profile_version_id     uuid not null references bioconversion_profile_versions(id),
    batch_code             text not null check (length(btrim(batch_code)) between 1 and 60),
    started_on             date not null,
    status                 text not null default 'active' check (status in ('active', 'harvested', 'cancelled')),
    substrate_input_kg     numeric(12,3) check (substrate_input_kg is null or substrate_input_kg >= 0),
    substrate_source_notes text check (substrate_source_notes is null or length(substrate_source_notes) <= 500),
    unit_count             int check (unit_count is null or unit_count > 0),
    notes                  text check (notes is null or length(notes) <= 1000),
    created_by             uuid not null,
    created_at             timestamptz not null default now(),
    unique (farm_id, batch_code),
    unique (id, farm_id),
    foreign key (substrate_unit_id, farm_id) references substrate_units(id, farm_id)
);

create index ix_bioconversion_batches_farm_status
    on bioconversion_batches (farm_id, status, started_on desc);
create index ix_bioconversion_batches_unit
    on bioconversion_batches (farm_id, substrate_unit_id, status);

create table bioconversion_events (
    id           uuid primary key default gen_random_uuid(),
    farm_id      uuid not null references farms(id),
    batch_id     uuid not null references bioconversion_batches(id),
    event_type   text not null check (event_type in (
        'substrate_feed', 'harvest_primary', 'harvest_byproduct', 'contamination_discard', 'close'
    )),
    occurred_on  date not null,
    quantity_kg  numeric(12,3) check (quantity_kg is null or quantity_kg >= 0),
    output_type  text check (output_type is null or length(btrim(output_type)) between 1 and 60),
    trace_lot_id uuid references trace_lots(id),
    inv_item_id  uuid references inv_items(id),
    notes        text check (notes is null or length(notes) <= 1000),
    recorded_by  uuid not null,
    created_at   timestamptz not null default now(),
    foreign key (batch_id, farm_id) references bioconversion_batches(id, farm_id)
);

create index ix_bioconversion_events_batch
    on bioconversion_events (farm_id, batch_id, occurred_on desc, created_at desc);

create trigger trg_bioconversion_events_immutable
    before update or delete on bioconversion_events
    for each row execute function forbid_mutation();

create table substrate_climate_readings (
    id                     uuid primary key default gen_random_uuid(),
    farm_id                uuid not null references farms(id),
    substrate_unit_id      uuid not null references substrate_units(id),
    measured_at            timestamptz not null,
    temp_c                 numeric(5,2),
    rh_pct                 numeric(5,2) check (rh_pct is null or rh_pct between 0 and 100),
    co2_ppm                numeric(7,1) check (co2_ppm is null or co2_ppm >= 0),
    substrate_moisture_pct numeric(5,2) check (substrate_moisture_pct is null or substrate_moisture_pct between 0 and 100),
    recorded_by            uuid not null,
    created_at             timestamptz not null default now(),
    foreign key (substrate_unit_id, farm_id) references substrate_units(id, farm_id),
    check (temp_c is not null or rh_pct is not null or co2_ppm is not null or substrate_moisture_pct is not null)
);

create index ix_substrate_climate_readings_unit
    on substrate_climate_readings (farm_id, substrate_unit_id, measured_at desc, created_at desc);

create trigger trg_substrate_climate_readings_immutable
    before update or delete on substrate_climate_readings
    for each row execute function forbid_mutation();

-- ---------------------------------------------------------------------
-- 4. Row-Level Security (defense-in-depth; direct writes revoked on append-only tables)
-- ---------------------------------------------------------------------
alter table bioconversion_profiles         enable row level security;
alter table bioconversion_profile_versions enable row level security;
alter table substrate_units                enable row level security;
alter table bioconversion_batches          enable row level security;
alter table bioconversion_events           enable row level security;
alter table substrate_climate_readings     enable row level security;

create policy bioconversion_profiles_sel on bioconversion_profiles
    for select to authenticated
    using (organization_id is null or auth_has_org_role(organization_id, 'field_operator'));

create policy bioconversion_profile_versions_sel on bioconversion_profile_versions
    for select to authenticated
    using (exists (
        select 1 from bioconversion_profiles p
         where p.id = profile_id
           and (p.organization_id is null or auth_has_org_role(p.organization_id, 'field_operator'))
    ));

create policy substrate_units_sel on substrate_units
    for select to authenticated
    using (auth_has_farm_role(farm_id, 'field_operator'));

create policy bioconversion_batches_sel on bioconversion_batches
    for select to authenticated
    using (auth_has_farm_role(farm_id, 'field_operator'));

create policy bioconversion_events_sel on bioconversion_events
    for select to authenticated
    using (auth_has_farm_role(farm_id, 'field_operator'));

create policy substrate_climate_readings_sel on substrate_climate_readings
    for select to authenticated
    using (auth_has_farm_role(farm_id, 'field_operator'));

revoke insert, update, delete on
    bioconversion_profiles,
    bioconversion_profile_versions,
    substrate_units,
    bioconversion_batches,
    bioconversion_events,
    substrate_climate_readings
from authenticated;

grant select on
    bioconversion_profiles,
    bioconversion_profile_versions,
    substrate_units,
    bioconversion_batches,
    bioconversion_events,
    substrate_climate_readings
to authenticated;

call public.apply_api_policies();
