-- 092_carcass_and_cold_lots.sql
-- Slice 4A (F6 Part A): product_profile_versions templates, simple cold_chain_lots + append-only
-- cold_lot_movements ledger (with cut_breakdown), and meat.carcass@1 calc config.
-- Open without requiring post_production or water_iot. Advisory only (no equipment control).

-- =====================================================================
-- 1. Extend product_profiles & product_profile_versions
-- =====================================================================
alter table product_profiles
    add column if not exists organization_id uuid references organizations(id);

alter table product_profile_versions
    add column if not exists effective_from date not null default '1970-01-01';

alter table product_profile_versions
    add column if not exists is_placeholder boolean not null
        generated always as (coalesce(notes, '') ~* '(placeholder|pending)') stored;

drop policy if exists prod_p_read on product_profiles;
create policy prod_p_read on product_profiles
    for select to authenticated
    using (organization_id is null or auth_has_org_role(organization_id, 'field_operator'));

drop policy if exists prod_v_read on product_profile_versions;
create policy prod_v_read on product_profile_versions
    for select to authenticated
    using (exists (select 1 from product_profiles p where p.id = product_profile_id
                   and (p.organization_id is null or auth_has_org_role(p.organization_id, 'field_operator'))));

-- Seed global PLACEHOLDER product templates pending veterinary & refrigeration review.
insert into product_profiles (code, name, category)
select v.code, v.name, v.category
  from (values
    ('BEEF_CARCASS',       'Beef carcass',            'meat'),
    ('GOAT_SHEEP_CARCASS', 'Goat / sheep carcass',    'meat'),
    ('POULTRY_CARCASS',    'Poultry carcass',         'meat'),
    ('CHILLED_MILK',       'Chilled raw milk',        'dairy'),
    ('FRESH_PRODUCE',      'Chilled fresh produce',   'produce')
  ) as v(code, name, category)
 where not exists (select 1 from product_profiles p where p.code = v.code and p.organization_id is null);

insert into product_profile_versions (product_profile_id, version, effective_from, params, notes)
select p.id, 1, date '1970-01-01', v.params::jsonb,
       'PLACEHOLDER pending veterinary and refrigeration review'
  from product_profiles p
  join (values
    ('BEEF_CARCASS', '{
      "live_shrink_pct": 0.04,
      "dressing_pct_of_shrunk_lw": 0.56,
      "cooler_shrink_pct": 0.02,
      "saleable_yield_pct": 0.70,
      "bone_pct": 0.20,
      "trim_pct": 0.10,
      "offal_pct_of_shrunk_lw": 0.12,
      "mass_tolerance_kg": 0.5,
      "daily_storage_shrink_pct": 0.002,
      "cp_above_freezing_kj_kg_k": 3.5,
      "cp_below_freezing_kj_kg_k": 1.9,
      "latent_heat_kj_kg": 235.0,
      "freezing_point_c": -1.5,
      "temp_min_c": 0.0,
      "temp_max_c": 4.0,
      "rh_min_pct": 85.0,
      "max_hold_days": 14
    }'),
    ('GOAT_SHEEP_CARCASS', '{
      "live_shrink_pct": 0.04,
      "dressing_pct_of_shrunk_lw": 0.48,
      "cooler_shrink_pct": 0.025,
      "saleable_yield_pct": 0.68,
      "bone_pct": 0.22,
      "trim_pct": 0.10,
      "offal_pct_of_shrunk_lw": 0.14,
      "mass_tolerance_kg": 0.3,
      "daily_storage_shrink_pct": 0.003,
      "cp_above_freezing_kj_kg_k": 3.4,
      "cp_below_freezing_kj_kg_k": 1.9,
      "latent_heat_kj_kg": 230.0,
      "freezing_point_c": -1.5,
      "temp_min_c": 0.0,
      "temp_max_c": 4.0,
      "rh_min_pct": 85.0,
      "max_hold_days": 10
    }'),
    ('POULTRY_CARCASS', '{
      "live_shrink_pct": 0.03,
      "dressing_pct_of_shrunk_lw": 0.72,
      "cooler_shrink_pct": 0.015,
      "saleable_yield_pct": 0.76,
      "bone_pct": 0.16,
      "trim_pct": 0.08,
      "offal_pct_of_shrunk_lw": 0.08,
      "mass_tolerance_kg": 0.2,
      "daily_storage_shrink_pct": 0.002,
      "cp_above_freezing_kj_kg_k": 3.3,
      "cp_below_freezing_kj_kg_k": 1.8,
      "latent_heat_kj_kg": 247.0,
      "freezing_point_c": -2.8,
      "temp_min_c": 0.0,
      "temp_max_c": 4.0,
      "rh_min_pct": 85.0,
      "max_hold_days": 7
    }'),
    ('CHILLED_MILK', '{
      "daily_storage_shrink_pct": 0.0,
      "cp_above_freezing_kj_kg_k": 3.9,
      "temp_min_c": 1.0,
      "temp_max_c": 4.0,
      "max_hold_days": 3
    }'),
    ('FRESH_PRODUCE', '{
      "daily_storage_shrink_pct": 0.005,
      "cp_above_freezing_kj_kg_k": 3.8,
      "temp_min_c": 2.0,
      "temp_max_c": 8.0,
      "rh_min_pct": 90.0,
      "max_hold_days": 10
    }')
  ) as v(code, params) on v.code = p.code
on conflict (product_profile_id, version) do nothing;

-- =====================================================================
-- 2. Simple cold_chain_lots (1:1 backed by trace_lots)
-- =====================================================================
create table cold_chain_lots (
    id                         uuid primary key,
    farm_id                    uuid not null references farms(id),
    trace_lot_id               uuid not null unique references trace_lots(id),
    product_profile_version_id uuid not null references product_profile_versions(id),
    source_group_id            uuid,
    source_animal_id           uuid,
    slaughtered_or_packed_on   date not null,
    head_count                 int check (head_count is null or head_count > 0),
    live_weight_kg             numeric(14,3) check (live_weight_kg is null or live_weight_kg > 0),
    entry_temp_c               numeric(5,2),
    notes                      text check (notes is null or length(notes) <= 1000),
    created_by                 uuid not null,
    created_at                 timestamptz not null default now(),
    unique (id, farm_id),
    foreign key (source_group_id, farm_id) references animal_groups(id, farm_id)
);

create index ix_cold_chain_lots_farm_date
    on cold_chain_lots (farm_id, slaughtered_or_packed_on desc, created_at desc);

alter table cold_chain_lots enable row level security;
create policy cold_chain_lots_sel on cold_chain_lots
    for select to authenticated using (auth_has_farm_role(farm_id, 'field_operator'));
revoke insert, update, delete on cold_chain_lots from authenticated;
grant select on cold_chain_lots to authenticated;

-- =====================================================================
-- 3. Append-only cold_lot_movements (with cut_breakdown jsonb)
-- =====================================================================
create table cold_lot_movements (
    id                   uuid primary key,
    farm_id              uuid not null references farms(id),
    lot_id               uuid not null,
    cold_room_id         uuid,
    movement_type        text not null check (movement_type in (
        'PROCESS_OUT', 'CHILL_IN', 'SHRINK_ADJ', 'DISPATCH_OUT', 'RETURN_IN', 'REVERSAL')),
    moved_at             timestamptz not null,
    calc_date            date,
    quantity_kg          numeric(14,3) not null check (quantity_kg <> 0),
    cut_breakdown        jsonb,
    entry_temp_c         numeric(5,2),
    reverses_movement_id uuid references cold_lot_movements(id),
    source_run_id        uuid references calculation_runs(id),
    recorded_by          uuid,
    reason               text check (reason is null or length(reason) <= 500),
    created_at           timestamptz not null default now(),
    foreign key (lot_id, farm_id) references cold_chain_lots(id, farm_id),
    foreign key (cold_room_id, farm_id) references cold_rooms(id, farm_id),
    constraint ck_cold_mov_recorder
        check (recorded_by is not null or (movement_type = 'SHRINK_ADJ' and source_run_id is not null))
);

-- Guarantees idempotent daily shrink posting per lot.
create unique index ux_cold_shrink_per_day
    on cold_lot_movements (lot_id, calc_date)
    where movement_type = 'SHRINK_ADJ' and reverses_movement_id is null;

create index ix_cold_lot_movements_lot
    on cold_lot_movements (farm_id, lot_id, moved_at desc);

create trigger trg_cold_lot_movements_append_only
    before update or delete on cold_lot_movements
    for each row execute function forbid_mutation();

alter table cold_lot_movements enable row level security;
create policy cold_lot_movements_sel on cold_lot_movements
    for select to authenticated using (auth_has_farm_role(farm_id, 'field_operator'));
revoke insert, update, delete on cold_lot_movements from authenticated;
grant select on cold_lot_movements to authenticated;

-- =====================================================================
-- 4. Widen run_input_refs and seed meat.carcass@1 calc_config_versions
-- =====================================================================
alter table run_input_refs drop constraint run_input_refs_ref_type_check;
alter table run_input_refs add constraint run_input_refs_ref_type_check check (ref_type in (
    'field_reading', 'irrigation_plan', 'irrigation_event', 'batch', 'storage_baseline',
    'prior_snapshot', 'soil_profile_version', 'crop_profile_version', 'calc_config_version',
    'spatial_feature_version', 'zone_attribute_version', 'irrigation_line_attribute_version',
    'crop_water_param_version', 'soil_water_param_version', 'soil_test',
    'power_supply_version', 'pump_power_version', 'truck_load', 'mill_ticket', 'bunch_weight',
    'water_quality_reading', 'aqua_cohort', 'aqua_profile_version',
    'crop_agronomy_param_version', 'telemetry_feature', 'water_balance_snapshot', 'prior_result',
    'hort_cycle', 'hort_nutrient_reading', 'growing_medium_profile_version',
    'product_profile_version', 'cold_chain_lot', 'cold_lot_movement'));

insert into calc_config_versions (module, version, module_version, effective_from, organization_id, config, notes)
values (
    'meat.carcass',
    1,
    1,
    '1970-01-01',
    null,
    '{"mass_tolerance_kg": 0.5}'::jsonb,
    'PLACEHOLDER pending veterinary review'
)
on conflict do nothing;

-- Refresh bumi_api policies/grants.
call public.apply_api_policies();
