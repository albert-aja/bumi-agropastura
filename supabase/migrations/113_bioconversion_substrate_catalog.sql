-- =====================================================================
-- 113_bioconversion_substrate_catalog.sql
-- Phase 3 bioconversion_substrate biological catalog profiles & lots:
--   * bioconversion_substrate_profiles (global + org-scoped)
--   * bioconversion_substrate_profile_versions (immutable via forbid_mutation())
--   * bioconversion_lots (farm-scoped waste-to-protein / mushroom batches)
--   * bioconversion_lot_outputs (append-only output weighings via forbid_mutation())
-- Every seeded global version carries PLACEHOLDER notes and leaves all numeric
-- temperature, humidity, cycle-day, and yield targets NULL until expert review.
-- Advisory/record-keeping only; zero actuator or payment execution.
-- Never seeds Luwak, Crocodile, or field-grown Wheat.
-- =====================================================================

-- ---------------------------------------------------------------------
-- 1. Catalog profiles & immutable version history
-- ---------------------------------------------------------------------
create table bioconversion_substrate_profiles (
    id              uuid primary key default gen_random_uuid(),
    organization_id uuid references organizations(id),
    code            text not null check (length(btrim(code)) between 1 and 60),
    name            text not null check (length(btrim(name)) between 1 and 160),
    substrate_kind  text not null check (substrate_kind in (
        'insect_bioconversion', 'mushroom_substrate', 'other'
    )),
    primary_outputs text[] not null default '{}'::text[] check (
        primary_outputs <@ array['larvae_protein', 'frass', 'mushroom_fresh', 'spent_substrate', 'other']::text[]
    ),
    is_active       boolean not null default true,
    created_at      timestamptz not null default now()
);

create unique index ux_bioconv_profile_code_global
    on bioconversion_substrate_profiles (code) where organization_id is null;
create unique index ux_bioconv_profile_code_org
    on bioconversion_substrate_profiles (organization_id, code) where organization_id is not null;

create table bioconversion_substrate_profile_versions (
    id                                  uuid primary key default gen_random_uuid(),
    bioconversion_substrate_profile_id  uuid not null references bioconversion_substrate_profiles(id),
    version                             int not null check (version > 0),
    effective_from                      date not null default date '1970-01-01',
    feedstock_examples                  text[],
    cycle_days_min                      int check (cycle_days_min is null or cycle_days_min > 0),
    cycle_days_max                      int check (cycle_days_max is null or cycle_days_max > 0),
    expected_temp_min_c                 numeric(5,2),
    expected_temp_max_c                 numeric(5,2),
    expected_rh_min_pct                 numeric(5,2) check (expected_rh_min_pct is null or expected_rh_min_pct between 0 and 100),
    expected_rh_max_pct                 numeric(5,2) check (expected_rh_max_pct is null or expected_rh_max_pct between 0 and 100),
    expected_yield_pct                  numeric(6,2) check (expected_yield_pct is null or expected_yield_pct between 0 and 100),
    params                              jsonb not null default '{}'::jsonb,
    notes                               text,
    is_placeholder                      boolean not null
        generated always as (coalesce(notes, '') ~* '(placeholder|pending)') stored,
    created_at                          timestamptz not null default now(),
    unique (bioconversion_substrate_profile_id, version),
    check (cycle_days_min is null or cycle_days_max is null or cycle_days_max >= cycle_days_min),
    check (expected_temp_min_c is null or expected_temp_max_c is null or expected_temp_max_c >= expected_temp_min_c),
    check (expected_rh_min_pct is null or expected_rh_max_pct is null or expected_rh_max_pct >= expected_rh_min_pct)
);

create trigger trg_bioconv_profile_versions_immutable
    before update or delete on bioconversion_substrate_profile_versions
    for each row execute function forbid_mutation();

-- ---------------------------------------------------------------------
-- 2. Farm-scoped bioconversion lots & append-only output weighings
-- ---------------------------------------------------------------------
create table bioconversion_lots (
    id                                      uuid primary key default gen_random_uuid(),
    farm_id                                 uuid not null references farms(id),
    lot_code                                text not null check (length(btrim(lot_code)) between 1 and 60),
    bioconversion_substrate_profile_ver_id  uuid not null references bioconversion_substrate_profile_versions(id),
    started_on                              date not null,
    expected_harvest_on                     date,
    closed_on                               date,
    feedstock_source                        text check (feedstock_source is null or length(btrim(feedstock_source)) <= 200),
    feedstock_kg                            numeric(14,3) check (feedstock_kg is null or feedstock_kg >= 0),
    substrate_units                         int check (substrate_units is null or substrate_units >= 0),
    status                                  text not null default 'active' check (status in (
        'active', 'harvested', 'cancelled'
    )),
    notes                                   text check (notes is null or length(notes) <= 1000),
    created_by                              uuid not null,
    created_at                              timestamptz not null default now(),
    updated_at                              timestamptz not null default now(),
    unique (farm_id, lot_code),
    unique (id, farm_id),
    check (expected_harvest_on is null or expected_harvest_on >= started_on),
    check (closed_on is null or closed_on >= started_on)
);

create index if not exists ix_bioconv_lots_farm_status
    on bioconversion_lots (farm_id, status, started_on desc);

create table bioconversion_lot_outputs (
    id              uuid primary key default gen_random_uuid(),
    farm_id         uuid not null references farms(id),
    lot_id          uuid not null,
    recorded_on     date not null,
    output_kind     text not null check (output_kind in (
        'larvae_protein', 'frass', 'mushroom_fresh', 'spent_substrate', 'other'
    )),
    qty_kg          numeric(14,3) check (qty_kg is null or qty_kg >= 0),
    moisture_pct    numeric(5,2) check (moisture_pct is null or moisture_pct between 0 and 100),
    note            text check (note is null or length(note) <= 1000),
    recorded_by     uuid not null,
    created_at      timestamptz not null default now(),
    foreign key (lot_id, farm_id) references bioconversion_lots(id, farm_id)
);

create index if not exists ix_bioconv_lot_outputs_lot_date
    on bioconversion_lot_outputs (farm_id, lot_id, recorded_on desc);

create trigger trg_bioconv_lot_outputs_immutable
    before update or delete on bioconversion_lot_outputs
    for each row execute function forbid_mutation();

-- ---------------------------------------------------------------------
-- 3. Row-Level Security (defense-in-depth)
-- ---------------------------------------------------------------------
alter table bioconversion_substrate_profiles         enable row level security;
alter table bioconversion_substrate_profile_versions enable row level security;
alter table bioconversion_lots                       enable row level security;
alter table bioconversion_lot_outputs                enable row level security;

create policy bioconv_p_read on bioconversion_substrate_profiles
    for select to authenticated
    using (organization_id is null or auth_has_org_role(organization_id, 'field_operator'));

create policy bioconv_p_insert on bioconversion_substrate_profiles
    for insert to authenticated
    with check (organization_id is not null and auth_has_org_role(organization_id, 'manager'));

create policy bioconv_pv_read on bioconversion_substrate_profile_versions
    for select to authenticated
    using (exists (
        select 1 from bioconversion_substrate_profiles p
         where p.id = bioconversion_substrate_profile_id
           and (p.organization_id is null or auth_has_org_role(p.organization_id, 'field_operator'))
    ));

create policy bioconv_pv_insert on bioconversion_substrate_profile_versions
    for insert to authenticated
    with check (exists (
        select 1 from bioconversion_substrate_profiles p
         where p.id = bioconversion_substrate_profile_id
           and p.organization_id is not null
           and auth_has_org_role(p.organization_id, 'manager')
    ));

create policy bioconv_lots_read on bioconversion_lots
    for select to authenticated
    using (auth_has_farm_role(farm_id, 'field_operator'));

create policy bioconv_lots_insert on bioconversion_lots
    for insert to authenticated
    with check (auth_has_farm_role(farm_id, 'field_operator'));

create policy bioconv_lots_update on bioconversion_lots
    for update to authenticated
    using (auth_has_farm_role(farm_id, 'supervisor'))
    with check (auth_has_farm_role(farm_id, 'supervisor'));

create policy bioconv_out_read on bioconversion_lot_outputs
    for select to authenticated
    using (auth_has_farm_role(farm_id, 'field_operator'));

create policy bioconv_out_insert on bioconversion_lot_outputs
    for insert to authenticated
    with check (auth_has_farm_role(farm_id, 'field_operator'));

-- ---------------------------------------------------------------------
-- 4. Seed 3 global Phase 3 bioconversion_substrate profiles + v1 PLACEHOLDERs
--    All numeric thresholds stay NULL until domain-expert review.
-- ---------------------------------------------------------------------
insert into bioconversion_substrate_profiles (organization_id, code, name, substrate_kind, primary_outputs)
values
    (null, 'BSF_MAGGOT',   'Black Soldier Fly (BSF / Maggot)',               'insect_bioconversion', array['larvae_protein', 'frass']::text[]),
    (null, 'JAMUR_TIRAM',  'Oyster Mushroom (Jamur Tiram / Pleurotus)',      'mushroom_substrate',   array['mushroom_fresh']::text[]),
    (null, 'JAMUR_MERANG', 'Straw Mushroom (Jamur Merang / Volvariella)',    'mushroom_substrate',   array['mushroom_fresh']::text[])
on conflict do nothing;

insert into bioconversion_substrate_profile_versions (
    bioconversion_substrate_profile_id, version, effective_from,
    feedstock_examples,
    cycle_days_min, cycle_days_max,
    expected_temp_min_c, expected_temp_max_c,
    expected_rh_min_pct, expected_rh_max_pct,
    expected_yield_pct, params, notes
)
select p.id, 1, date '1970-01-01', v.feedstock_examples,
       null, null, null, null, null, null, null,
       '{}'::jsonb, 'PLACEHOLDER pending bioconversion/agronomy review'
  from bioconversion_substrate_profiles p
  join (values
    ('BSF_MAGGOT',   array['organic_kitchen_waste', 'palm_kernel_meal', 'market_produce_waste']::text[]),
    ('JAMUR_TIRAM',  array['hardwood_sawdust', 'rice_bran', 'agricultural_lime']::text[]),
    ('JAMUR_MERANG', array['rice_straw', 'oil_palm_efb_fiber', 'cotton_waste']::text[])
  ) as v(code, feedstock_examples) on v.code = p.code
 where p.organization_id is null
   and p.code in ('BSF_MAGGOT', 'JAMUR_TIRAM', 'JAMUR_MERANG')
on conflict (bioconversion_substrate_profile_id, version) do nothing;

call public.apply_api_policies();
