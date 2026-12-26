-- Bumi Agropastura Phase 4C - flora.npk@1: circular soil nutrient balance. Advisory only.
-- Depends on nothing above 042 (must NOT reference ledger tables 058-060).
-- A lasting database already past 043 has to apply this out of order.

-- =====================================================================
-- 1. soil tests: optional N/P/K (elemental kg/ha) and optional EC_e. raw_input keeps what was typed in.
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
-- 2. lineage: append flora.npk ref types without clobbering types added by other migrations.
--    Note: on a fresh DB, 052 replaces this check with a hardcoded list; 061 appends them again.
-- =====================================================================
do $$
declare
    def text;
    t text;
begin
    foreach t in array array['prior_result', 'water_balance_snapshot', 'fertilizer_nutrient_credit', 'block_nutrient_entry']
    loop
        select pg_get_constraintdef(oid) into strict def from pg_constraint
         where conrelid = 'run_input_refs'::regclass and conname = 'run_input_refs_ref_type_check';
        if def not like '%' || quote_literal(t) || '%' then
            alter table run_input_refs drop constraint run_input_refs_ref_type_check;
            execute 'alter table run_input_refs add constraint run_input_refs_ref_type_check '
                || replace(def, 'ARRAY[', 'ARRAY[' || quote_literal(t) || '::text, ');
        end if;
    end loop;
end $$;

-- =====================================================================
-- 3. calc config
-- =====================================================================
-- Every number below is a PLACEHOLDER DEFAULT pending agronomist review. daily_uptake_kg_ha is elemental kg/ha/day
-- per crop and stage; P and K have direct availability (no separate organic P/K pool) in version 1.
-- Nitrogen loss rates come from the fertilizer ledger policy (fertilizer_policy_versions, default 30% solid / 15% liquid).
insert into calc_config_versions (module, version, module_version, effective_from, organization_id, config, notes)
values ('flora.npk', 1, 1, '1970-01-01', null, '{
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
        'PLACEHOLDER: mineralization, leaching, uptake and deficit thresholds pending agronomist review');
