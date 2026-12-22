-- =====================================================================
-- 009_h1_foundation_hooks.sql
-- Bumi Agropastura H1 Foundation Hardening & Architectural Hooks
--
-- Additive migration preserving 001..008, Flora water balance, IoT, and GIS:
--   1. Universal plant systems (gardens, vegetables, fruits, herbs, hydroponics)
--      + growing_medium_profiles / versions + nullable soil_profile_version_id
--   2. Extended GIS spatial taxonomy (livestock, greenhouse, hydroponic, post-prod)
--   3. Tenant module feature flags (org_module_configs)
--   4. Org-scoped master profiles (nullable organization_id; NULL = global template)
--   5. RBAC domain scopes on farm_memberships + auth_has_farm_scope()
--   6. Shared kernel hooks: uom_definitions, trace_lots, trace_lot_edges,
--      internal_transfers, domain_events_outbox, api_idempotency_keys
-- =====================================================================

-- ---------------------------------------------------------------------
-- 1. Universal Plant Systems & Soilless / Hydroponics
-- ---------------------------------------------------------------------
do $$
declare
    c record;
begin
    for c in
        select conname
          from pg_constraint
         where conrelid = 'crop_profiles'::regclass
           and contype = 'c'
           and pg_get_constraintdef(oid) ilike '%category%'
    loop
        execute format('alter table crop_profiles drop constraint %I', c.conname);
    end loop;
end $$;

alter table crop_profiles
    add constraint ck_crop_profiles_category check (category in (
        'perennial_tree', 'annual_row', 'forage_grass',
        'vegetable', 'fruit_orchard', 'berry_vine', 'herb_spice',
        'hydroponic_leafy', 'hydroponic_fruiting', 'ornamental_nursery', 'other'
    ));

create table growing_medium_profiles (
    id              uuid primary key default gen_random_uuid(),
    organization_id uuid references organizations(id),
    code            text not null,
    name            text not null,
    medium_kind     text not null check (medium_kind in (
        'nft_solution', 'dwc_solution', 'aeroponic_mist',
        'coco_coir', 'rockwool', 'perlite_mix', 'peat_mix', 'sand_gravel', 'other'
    )),
    created_at      timestamptz not null default now()
);

create unique index ux_growing_medium_code_global
    on growing_medium_profiles (code) where organization_id is null;
create unique index ux_growing_medium_code_org
    on growing_medium_profiles (organization_id, code) where organization_id is not null;

create table growing_medium_profile_versions (
    id                        uuid primary key default gen_random_uuid(),
    growing_medium_profile_id uuid not null references growing_medium_profiles(id),
    version                   int not null check (version > 0),
    params                    jsonb not null,
    notes                     text,
    created_at                timestamptz not null default now(),
    unique (growing_medium_profile_id, version)
);

create trigger trg_growing_medium_versions_immutable
    before update or delete on growing_medium_profile_versions
    for each row execute function forbid_mutation();

alter table zones
    alter column soil_profile_version_id drop not null,
    add column growing_medium_profile_version_id uuid references growing_medium_profile_versions(id),
    add constraint ck_zones_soil_or_soilless check (
        soil_profile_version_id is not null
        or zone_type in ('hydroponic', 'aeroponic', 'substrate', 'greenhouse_soilless', 'nursery_tray')
    );

-- ---------------------------------------------------------------------
-- 2. Extended GIS Spatial Taxonomy (Livestock, Gardens, Hydro, Post-Prod)
-- ---------------------------------------------------------------------
do $$
declare
    c record;
begin
    for c in
        select conname
          from pg_constraint
         where conrelid = 'spatial_hierarchy_nodes'::regclass
           and contype = 'c'
           and pg_get_constraintdef(oid) ilike '%node_type%'
    loop
        execute format('alter table spatial_hierarchy_nodes drop constraint %I', c.conname);
    end loop;

    for c in
        select conname
          from pg_constraint
         where conrelid = 'spatial_assets'::regclass
           and contype = 'c'
           and pg_get_constraintdef(oid) ilike '%asset_category%'
    loop
        execute format('alter table spatial_assets drop constraint %I', c.conname);
    end loop;
end $$;

alter table spatial_hierarchy_nodes
    add constraint ck_shn_node_type check (node_type in (
        'farm', 'estate', 'sub_estate', 'division', 'block', 'plot', 'zone', 'agricultural_zone',
        'pasture', 'paddock', 'barn', 'pen', 'greenhouse', 'polyhouse', 'hydroponic_bay',
        'nursery', 'processing_facility'
    ));

alter table spatial_assets
    add constraint ck_sa_asset_category check (asset_category in (
        'warehouse', 'water_source', 'reservoir', 'water_storage', 'irrigation_canal',
        'pipeline', 'pump_station', 'manifold_node', 'irrigation_line', 'irrigation_outlet',
        'irrigation_zone', 'drainage_channel', 'road', 'sensor_station', 'custom',
        'livestock_barn', 'milking_parlor', 'feedlot_pen', 'quarantine_pen',
        'cold_room', 'silo', 'weighbridge', 'processing_plant', 'greenhouse_structure',
        'nutrient_tank'
    ));

-- ---------------------------------------------------------------------
-- 3. Tenant Module Feature Flags
-- ---------------------------------------------------------------------
create table org_module_configs (
    id              uuid primary key default gen_random_uuid(),
    organization_id uuid not null references organizations(id) on delete cascade,
    module_key      text not null check (module_key in (
        'crop_plantation', 'horticulture_hydroponics', 'livestock', 'water_iot',
        'field_ops', 'inventory', 'health_biosecurity',
        'post_production', 'commerce_b2b', 'ag_business'
    )),
    enabled         boolean not null default true,
    config_json     jsonb not null default '{}'::jsonb,
    updated_by      uuid,
    updated_at      timestamptz not null default now(),
    unique (organization_id, module_key)
);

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
        (new.id, 'commerce_b2b',             false)
    on conflict (organization_id, module_key) do nothing;
    return new;
end $$;

create trigger trg_orgs_default_modules
    after insert on organizations
    for each row execute function seed_default_org_modules();

-- Backfill existing organizations
insert into org_module_configs (organization_id, module_key, enabled)
select o.id, m.module_key, m.enabled
  from organizations o
 cross join (values
        ('crop_plantation',          true),
        ('horticulture_hydroponics', true),
        ('livestock',                true),
        ('water_iot',                true),
        ('field_ops',                true),
        ('inventory',                true),
        ('health_biosecurity',       true),
        ('ag_business',              true),
        ('post_production',          false),
        ('commerce_b2b',             false)
 ) as m(module_key, enabled)
on conflict (organization_id, module_key) do nothing;

-- ---------------------------------------------------------------------
-- 4. Org-Scoped Master Profiles (NULL organization_id = Global Template)
-- ---------------------------------------------------------------------
alter table crop_profiles        add column organization_id uuid references organizations(id);
alter table soil_profiles        add column organization_id uuid references organizations(id);
alter table species_profiles     add column organization_id uuid references organizations(id);
alter table product_profiles     add column organization_id uuid references organizations(id);
alter table calc_config_versions add column organization_id uuid references organizations(id);

do $$
declare
    tbl text;
    c record;
begin
    foreach tbl in array array['crop_profiles', 'soil_profiles', 'species_profiles', 'product_profiles']
    loop
        for c in
            select conname
              from pg_constraint
             where conrelid = tbl::regclass
               and contype = 'u'
               and pg_get_constraintdef(oid) = 'UNIQUE (code)'
        loop
            execute format('alter table %I drop constraint %I', tbl, c.conname);
        end loop;
        execute format('create unique index ux_%s_code_global on %I (code) where organization_id is null', tbl, tbl);
        execute format('create unique index ux_%s_code_org on %I (organization_id, code) where organization_id is not null', tbl, tbl);
    end loop;
end $$;

drop policy if exists crop_p_read on crop_profiles;
drop policy if exists soil_p_read on soil_profiles;
drop policy if exists spec_p_read on species_profiles;
drop policy if exists prod_p_read on product_profiles;
drop policy if exists cfg_read    on calc_config_versions;

create policy crop_p_read on crop_profiles for select to authenticated
    using (organization_id is null or auth_has_org_role(organization_id, 'field_operator'));
create policy soil_p_read on soil_profiles for select to authenticated
    using (organization_id is null or auth_has_org_role(organization_id, 'field_operator'));
create policy spec_p_read on species_profiles for select to authenticated
    using (organization_id is null or auth_has_org_role(organization_id, 'field_operator'));
create policy prod_p_read on product_profiles for select to authenticated
    using (organization_id is null or auth_has_org_role(organization_id, 'field_operator'));
create policy cfg_read on calc_config_versions for select to authenticated
    using (organization_id is null or auth_has_org_role(organization_id, 'field_operator'));

-- ---------------------------------------------------------------------
-- 5. RBAC Domain Scopes on farm_memberships
-- ---------------------------------------------------------------------
alter table farm_memberships
    add column scopes text[] not null default array['all']::text[],
    add constraint ck_fm_scopes check (
        cardinality(scopes) > 0
        and scopes <@ array['all', 'crop', 'livestock', 'inventory', 'equipment', 'post_production', 'commerce']::text[]
    );

create or replace function auth_has_farm_scope(p_farm_id uuid, p_scope text)
returns boolean language sql stable security definer set search_path = public as $$
    select exists (
        select 1
          from farms f
          join organization_memberships m on m.organization_id = f.organization_id
         where f.id = p_farm_id
           and m.user_id = auth.uid()
           and m.role in ('owner', 'manager')
    )
    or exists (
        select 1
          from farm_memberships fm
          join farms f on f.id = fm.farm_id
          join organization_memberships m on m.organization_id = f.organization_id and m.user_id = fm.user_id
         where fm.farm_id = p_farm_id
           and fm.user_id = auth.uid()
           and ('all' = any(fm.scopes) or p_scope = any(fm.scopes))
    )
$$;

-- ---------------------------------------------------------------------
-- 6. Shared Kernel Hooks (UoM, Traceability, Internal Transfers, Outbox, Idempotency)
-- ---------------------------------------------------------------------
create table uom_definitions (
    code           text primary key,
    name           text not null,
    dimension      text not null check (dimension in (
        'mass', 'volume', 'area', 'count', 'time', 'length',
        'concentration', 'temperature', 'ph', 'conductivity'
    )),
    base_uom_code  text not null,
    to_base_factor numeric(18,8) not null check (to_base_factor > 0)
);

insert into uom_definitions (code, name, dimension, base_uom_code, to_base_factor) values
    ('kg',    'Kilogram',              'mass',          'kg',    1),
    ('g',     'Gram',                  'mass',          'kg',    0.001),
    ('t',     'Metric ton',            'mass',          'kg',    1000),
    ('L',     'Litre',                 'volume',        'L',     1),
    ('mL',    'Millilitre',            'volume',        'L',     0.001),
    ('m3',    'Cubic metre',           'volume',        'L',     1000),
    ('m2',    'Square metre',          'area',          'm2',    1),
    ('ha',    'Hectare',               'area',          'm2',    10000),
    ('head',  'Animal head',           'count',         'head',  1),
    ('unit',  'Unit / piece',          'count',         'unit',  1),
    ('hour',  'Hour',                  'time',          'hour',  1),
    ('min',   'Minute',                'time',          'hour',  0.01666667),
    ('mm',    'Millimetre',            'length',        'mm',    1),
    ('mS_cm', 'Millisiemens per cm',   'conductivity',  'mS_cm', 1),
    ('pH',    'pH',                    'ph',            'pH',    1),
    ('mg_L',  'Milligram per litre',   'concentration', 'mg_L',  1),
    ('C',     'Degree Celsius',        'temperature',   'C',     1)
on conflict (code) do nothing;

create table trace_lots (
    id                         uuid primary key default gen_random_uuid(),
    organization_id            uuid not null references organizations(id),
    farm_id                    uuid not null references farms(id),
    lot_code                   text not null,
    lot_kind                   text not null check (lot_kind in (
        'crop_harvest', 'livestock_output', 'bulk_processed', 'input_batch', 'internal_transfer'
    )),
    origin_domain              text not null,
    origin_entity_id           uuid,
    product_profile_version_id uuid references product_profile_versions(id),
    quantity                   numeric(14,4) not null check (quantity >= 0),
    uom_code                   text not null references uom_definitions(code),
    container_type             text check (container_type in (
        'loose', 'sack', 'drum', 'tanker', 'ibc_tote', 'crate', 'bin', 'other'
    )),
    status                     text not null default 'active' check (status in (
        'active', 'quarantined', 'consumed', 'dispatched', 'voided'
    )),
    metadata                   jsonb not null default '{}'::jsonb,
    created_by                 uuid,
    created_at                 timestamptz not null default now(),
    unique (farm_id, lot_code)
);

create index ix_trace_lots_farm_status on trace_lots (farm_id, status);

create table trace_lot_edges (
    id              uuid primary key default gen_random_uuid(),
    organization_id uuid not null references organizations(id),
    farm_id         uuid not null references farms(id),
    parent_lot_id   uuid references trace_lots(id),
    child_lot_id    uuid not null references trace_lots(id),
    relation_type   text not null check (relation_type in (
        'harvest_origin', 'input_applied', 'treatment_applied',
        'split', 'merge', 'processed_into', 'internal_transfer', 'dispatched_to'
    )),
    source_domain   text not null,
    source_event_id uuid,
    quantity        numeric(14,4) check (quantity >= 0),
    uom_code        text references uom_definitions(code),
    created_at      timestamptz not null default now()
);

create index ix_trace_edges_parent on trace_lot_edges (parent_lot_id);
create index ix_trace_edges_child  on trace_lot_edges (child_lot_id);

create trigger trg_trace_lot_edges_append_only
    before update or delete on trace_lot_edges
    for each row execute function forbid_mutation();

create table internal_transfers (
    id               uuid primary key default gen_random_uuid(),
    organization_id  uuid not null references organizations(id),
    farm_id          uuid not null references farms(id),
    transfer_date    date not null,
    origin_domain    text not null check (origin_domain in (
        'crop', 'horticulture_hydroponics', 'livestock', 'post_production', 'inventory'
    )),
    origin_entity_id uuid,
    dest_domain      text not null check (dest_domain in (
        'crop', 'horticulture_hydroponics', 'livestock', 'post_production', 'inventory'
    )),
    dest_entity_id   uuid,
    transfer_kind    text not null check (transfer_kind in (
        'residue_to_feed', 'manure_to_soil', 'byproduct_to_feed', 'shared_resource', 'other'
    )),
    item_label       text not null,
    quantity         numeric(14,4) not null check (quantity > 0),
    uom_code         text not null references uom_definitions(code),
    unit_cost        numeric(14,4) check (unit_cost >= 0),
    total_cost       numeric(16,4) check (total_cost >= 0),
    currency         text not null default 'IDR',
    trace_lot_id     uuid references trace_lots(id),
    notes            text,
    recorded_by      uuid,
    created_at       timestamptz not null default now()
);

create index ix_internal_transfers_farm_date on internal_transfers (farm_id, transfer_date);

create trigger trg_internal_transfers_append_only
    before update or delete on internal_transfers
    for each row execute function forbid_mutation();

create table domain_events_outbox (
    id              uuid primary key default gen_random_uuid(),
    organization_id uuid not null references organizations(id),
    farm_id         uuid references farms(id),
    event_type      text not null,
    aggregate_type  text not null,
    aggregate_id    uuid not null,
    payload         jsonb not null,
    status          text not null default 'pending' check (status in ('pending', 'published', 'failed')),
    attempt_count   int not null default 0,
    next_attempt_at timestamptz not null default now(),
    created_at      timestamptz not null default now(),
    published_at    timestamptz
);

create index ix_outbox_pending on domain_events_outbox (status, next_attempt_at) where status = 'pending';

create table api_idempotency_keys (
    id              uuid primary key default gen_random_uuid(),
    farm_id         uuid not null references farms(id),
    user_id         uuid not null,
    endpoint        text not null,
    idempotency_key text not null,
    request_hash    text not null,
    response_status int not null,
    response_body   jsonb not null,
    created_at      timestamptz not null default now(),
    unique (farm_id, endpoint, idempotency_key)
);

-- ---------------------------------------------------------------------
-- 7. Row Level Security on all new tables
-- ---------------------------------------------------------------------
alter table growing_medium_profiles         enable row level security;
alter table growing_medium_profile_versions enable row level security;
alter table org_module_configs              enable row level security;
alter table uom_definitions                 enable row level security;
alter table trace_lots                      enable row level security;
alter table trace_lot_edges                 enable row level security;
alter table internal_transfers              enable row level security;
alter table domain_events_outbox            enable row level security;
alter table api_idempotency_keys            enable row level security;

create policy gmp_read on growing_medium_profiles for select to authenticated
    using (organization_id is null or auth_has_org_role(organization_id, 'field_operator'));

create policy gmpv_read on growing_medium_profile_versions for select to authenticated
    using (exists (
        select 1 from growing_medium_profiles p
         where p.id = growing_medium_profile_id
           and (p.organization_id is null or auth_has_org_role(p.organization_id, 'field_operator'))
    ));

create policy omc_sel on org_module_configs for select
    using (auth_has_org_role(organization_id, 'field_operator'));
create policy omc_ins on org_module_configs for insert
    with check (auth_has_org_role(organization_id, 'owner'));
create policy omc_upd on org_module_configs for update
    using (auth_has_org_role(organization_id, 'owner'))
    with check (auth_has_org_role(organization_id, 'owner'));
create policy omc_del on org_module_configs for delete
    using (auth_has_org_role(organization_id, 'owner'));

create policy uom_read on uom_definitions for select to authenticated using (true);

create policy trace_lots_sel on trace_lots for select
    using (auth_has_farm_role(farm_id, 'field_operator'));
create policy trace_lots_ins on trace_lots for insert
    with check (auth_has_farm_role(farm_id, 'supervisor'));

create policy trace_edges_sel on trace_lot_edges for select
    using (auth_has_farm_role(farm_id, 'field_operator'));
create policy trace_edges_ins on trace_lot_edges for insert
    with check (auth_has_farm_role(farm_id, 'supervisor'));

create policy internal_transfers_sel on internal_transfers for select
    using (auth_has_farm_role(farm_id, 'field_operator'));
create policy internal_transfers_ins on internal_transfers for insert
    with check (auth_has_farm_role(farm_id, 'supervisor'));

-- domain_events_outbox and api_idempotency_keys intentionally have zero policies (backend only).
