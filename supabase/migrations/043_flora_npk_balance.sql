-- Bumi Agropastura Phase 4C - flora.npk@1: circular soil nutrient balance. Advisory only.
-- Depends on nothing above 042. A lasting database already at 044/045 has to apply this one out of order.

-- =====================================================================
-- 1. P/K basis of homemade fertilizer BOM ingredients (label values are oxide: P2O5, K2O)
-- =====================================================================
alter table fertilizer_bom_lines
    add column pk_basis text not null default 'oxide' check (pk_basis in ('elemental', 'oxide'));

-- =====================================================================
-- 2. the split of a block's fertilizer credit over its zones, fixed when the credit is posted (append-only).
--    Credits posted before this migration have no rows here and never reach flora.npk.
-- =====================================================================
create table fertilizer_credit_zone_allocations (
    id                  uuid primary key default gen_random_uuid(),
    farm_id             uuid not null references farms(id),
    credit_id           uuid not null references fertilizer_nutrient_credits(id),
    zone_id             uuid not null references zones(id),
    credit_date         date not null,
    allocation_fraction numeric not null check (allocation_fraction > 0 and allocation_fraction <= 1),
    allocated_n_kg      numeric not null check (allocated_n_kg >= 0),
    allocated_p_kg      numeric not null check (allocated_p_kg >= 0),
    allocated_k_kg      numeric not null check (allocated_k_kg >= 0),
    created_at          timestamptz not null default now(),
    unique (credit_id, zone_id)
);
create index ix_fert_alloc_zone_date on fertilizer_credit_zone_allocations (zone_id, credit_date);
create trigger trg_fertilizer_credit_zone_allocations_append_only
    before update or delete on fertilizer_credit_zone_allocations for each row execute function forbid_mutation();
alter table fertilizer_credit_zone_allocations enable row level security;
create policy fertilizer_credit_zone_allocations_sel on fertilizer_credit_zone_allocations
    for select using (auth_has_farm_role(farm_id, 'field_operator'));
grant select on fertilizer_credit_zone_allocations to authenticated;

-- =====================================================================
-- 3. soil tests: optional N/P/K (elemental kg/ha) and optional EC_e. raw_input keeps what was typed in.
-- =====================================================================
alter table soil_tests alter column ec_e_ds_m drop not null;
alter table soil_tests
    add column available_n_kg_ha  numeric check (available_n_kg_ha >= 0),
    add column available_p_kg_ha  numeric check (available_p_kg_ha >= 0),
    add column available_k_kg_ha  numeric check (available_k_kg_ha >= 0),
    add column organic_n_kg_ha    numeric check (organic_n_kg_ha >= 0),
    add column sample_depth_cm    numeric check (sample_depth_cm > 0),
    add column bulk_density_g_cm3 numeric check (bulk_density_g_cm3 > 0),
    add column input_unit         text check (input_unit in ('kg_ha', 'mg_kg')),
    add column pk_basis           text check (pk_basis in ('elemental', 'oxide')),
    add column raw_input          jsonb;
alter table soil_tests add constraint ck_soil_tests_has_measurement check (
    ec_e_ds_m is not null or available_n_kg_ha is not null
    or available_p_kg_ha is not null or available_k_kg_ha is not null);

-- =====================================================================
-- 4. mineral applications (append-only; the one allowed update voids a mistaken entry)
-- =====================================================================
create table zone_nutrient_applications (
    id                uuid primary key default gen_random_uuid(),
    farm_id           uuid not null references farms(id),
    zone_id           uuid not null,
    applied_date      date not null,
    product_name      text not null check (length(btrim(product_name)) > 0),
    inventory_item_id uuid references inv_items(id),
    n_kg              numeric not null check (n_kg >= 0),
    p_kg              numeric not null check (p_kg >= 0),
    k_kg              numeric not null check (k_kg >= 0),
    pk_basis          text not null check (pk_basis in ('elemental', 'oxide')),
    elemental_n_kg_ha numeric not null check (elemental_n_kg_ha >= 0),
    elemental_p_kg_ha numeric not null check (elemental_p_kg_ha >= 0),
    elemental_k_kg_ha numeric not null check (elemental_k_kg_ha >= 0),
    source            text not null check (source in ('manual', 'weather_api', 'simulated', 'iot_sensor')),
    quality           text not null check (quality in ('measured', 'imported', 'estimated')),
    notes             text,
    is_voided         boolean not null default false,
    voided_at         timestamptz,
    voided_by         uuid,
    void_reason       text,
    created_by        uuid,
    created_at        timestamptz not null default now(),
    foreign key (zone_id, farm_id) references zones(id, farm_id)
);
create index ix_zone_nutrient_apps_live on zone_nutrient_applications (zone_id, applied_date desc) where not is_voided;

create function guard_nutrient_application() returns trigger language plpgsql as $$
begin
    if tg_op = 'UPDATE' and not old.is_voided and new.is_voided
       and new.voided_at is not null and length(btrim(coalesce(new.void_reason, ''))) > 0
       and to_jsonb(new) - 'is_voided' - 'voided_at' - 'voided_by' - 'void_reason'
           is not distinct from to_jsonb(old) - 'is_voided' - 'voided_at' - 'voided_by' - 'void_reason' then
        return new;
    end if;
    raise exception '% on zone_nutrient_applications is not allowed (append-only, voiding only)', tg_op
        using errcode = '55000';
end $$;
create trigger trg_zone_nutrient_applications_guard before update or delete on zone_nutrient_applications
    for each row execute function guard_nutrient_application();

alter table zone_nutrient_applications enable row level security;
create policy zone_nutrient_applications_sel on zone_nutrient_applications
    for select using (auth_has_farm_role(farm_id, 'field_operator'));
grant select on zone_nutrient_applications to authenticated;

-- =====================================================================
-- 5. lineage
-- =====================================================================
alter table run_input_refs drop constraint run_input_refs_ref_type_check;
alter table run_input_refs add constraint run_input_refs_ref_type_check check (ref_type in (
    'field_reading', 'irrigation_plan', 'irrigation_event', 'batch', 'storage_baseline',
    'prior_snapshot', 'soil_profile_version', 'crop_profile_version', 'calc_config_version',
    'spatial_feature_version',
    'zone_attribute_version', 'irrigation_line_attribute_version', 'crop_water_param_version',
    'soil_water_param_version', 'soil_test', 'power_supply_version', 'pump_power_version',
    'prior_result', 'water_balance_snapshot', 'nutrient_application', 'nutrient_credit_allocation'));

-- =====================================================================
-- 6. calc config
-- =====================================================================
-- Every number below is a PLACEHOLDER DEFAULT pending agronomist review. daily_uptake_kg_ha is elemental kg/ha/day
-- per crop and stage; P and K have direct availability (no separate organic P/K pool) in version 1.
insert into calc_config_versions (module, version, module_version, effective_from, organization_id, config, notes)
values ('flora.npk', 1, 1, '1970-01-01', null, '{
    "organic_n_loss_factor": 0.25,
    "organic_n_release_rate": 0.005,
    "organic_p_availability": 0.80,
    "organic_k_availability": 0.90,
    "k_leach": 0.30,
    "leach_warn_kg_ha": 5.0,
    "min_n_kg_ha": 20.0,
    "min_p_kg_ha": 10.0,
    "min_k_kg_ha": 30.0,
    "daily_uptake_kg_ha": {
        "OIL_PALM": {
            "mature":        {"n": 0.50, "p": 0.07, "k": 0.70}
        },
        "CORN": {
            "seedling":      {"n": 0.50, "p": 0.08, "k": 0.40},
            "growing":       {"n": 2.50, "p": 0.45, "k": 2.00},
            "harvest_ready": {"n": 0.80, "p": 0.20, "k": 0.60}
        },
        "NAPIER_GRASS": {
            "seedling":      {"n": 0.60, "p": 0.10, "k": 0.80},
            "growing":       {"n": 2.00, "p": 0.30, "k": 2.50},
            "harvest_ready": {"n": 1.20, "p": 0.20, "k": 1.50}
        },
        "DEFAULT":           {"n": 1.00, "p": 0.15, "k": 1.00}
    }
}'::jsonb,
        'PLACEHOLDER: N loss, mineralization, leaching, uptake and deficit thresholds pending agronomist review');
