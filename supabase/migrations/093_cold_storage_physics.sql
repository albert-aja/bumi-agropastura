-- 093_cold_storage_physics.sql
-- Slice 4B (F6 Part B): effective-dated append-only cold_room_spec_versions,
-- cold_room_rate_versions, manual daily cold_room_energy_logs fallback, and calc_config_versions
-- for cold.heat_load@1, cold.storage@1, and cold.unit_cost@1.
-- Advisory only: zero chiller, compressor, defrost, or actuator control.

-- =====================================================================
-- 1. Effective-dated, append-only cold_room_spec_versions
-- =====================================================================
create table cold_room_spec_versions (
    id                    uuid primary key default gen_random_uuid(),
    cold_room_id          uuid not null,
    farm_id               uuid not null references farms(id),
    version               int not null check (version >= 1),
    effective_from        date not null,
    volume_m3             numeric(12,3) not null check (volume_m3 > 0),
    surfaces              jsonb not null default '[]'::jsonb,
    design_temp_c         numeric(5,2) not null check (design_temp_c between -40 and 40),
    design_rh_pct         numeric(5,2) check (design_rh_pct is null or design_rh_pct between 0 and 100),
    installed_capacity_w  numeric(14,2) check (installed_capacity_w is null or installed_capacity_w > 0),
    compressor_run_time_h numeric(4,2) not null default 18.0 check (compressor_run_time_h between 1 and 24),
    ach_per_day           numeric(8,3) not null default 0 check (ach_per_day >= 0),
    equip_load_w          numeric(12,2) not null default 0 check (equip_load_w >= 0),
    pulldown_hours        numeric(5,2) not null default 18.0 check (pulldown_hours > 0 and pulldown_hours <= 168),
    defrost_windows       jsonb not null default '[]'::jsonb,
    defrost_heat_kwh_day  numeric(10,3) not null default 0 check (defrost_heat_kwh_day >= 0),
    notes                 text check (notes is null or length(notes) <= 1000),
    is_placeholder        boolean not null
        generated always as (coalesce(notes, '') ~* '(placeholder|pending)') stored,
    created_by            uuid not null,
    created_at            timestamptz not null default now(),
    unique (cold_room_id, version),
    unique (cold_room_id, effective_from),
    foreign key (cold_room_id, farm_id) references cold_rooms(id, farm_id)
);

create index ix_cold_room_spec_versions_lookup
    on cold_room_spec_versions (farm_id, cold_room_id, effective_from desc, version desc);

create trigger trg_cold_room_spec_versions_append_only
    before update or delete on cold_room_spec_versions
    for each row execute function forbid_mutation();

alter table cold_room_spec_versions enable row level security;
create policy cold_room_spec_versions_sel on cold_room_spec_versions
    for select to authenticated using (auth_has_farm_role(farm_id, 'field_operator'));
revoke insert, update, delete on cold_room_spec_versions from authenticated;
grant select on cold_room_spec_versions to authenticated;

-- =====================================================================
-- 2. Effective-dated, append-only cold_room_rate_versions
-- =====================================================================
create table cold_room_rate_versions (
    id                  uuid primary key default gen_random_uuid(),
    cold_room_id        uuid not null,
    farm_id             uuid not null references farms(id),
    version             int not null check (version >= 1),
    effective_from      date not null,
    tariff_per_kwh      numeric(14,4) check (tariff_per_kwh is null or tariff_per_kwh >= 0),
    maintenance_per_day numeric(14,2) not null default 0 check (maintenance_per_day >= 0),
    labor_per_day       numeric(14,2) not null default 0 check (labor_per_day >= 0),
    currency            text not null default 'IDR' check (length(currency) = 3),
    notes               text check (notes is null or length(notes) <= 1000),
    is_placeholder      boolean not null
        generated always as (coalesce(notes, '') ~* '(placeholder|pending)') stored,
    created_by          uuid not null,
    created_at          timestamptz not null default now(),
    unique (cold_room_id, version),
    unique (cold_room_id, effective_from),
    foreign key (cold_room_id, farm_id) references cold_rooms(id, farm_id)
);

create index ix_cold_room_rate_versions_lookup
    on cold_room_rate_versions (farm_id, cold_room_id, effective_from desc, version desc);

create trigger trg_cold_room_rate_versions_append_only
    before update or delete on cold_room_rate_versions
    for each row execute function forbid_mutation();

alter table cold_room_rate_versions enable row level security;
create policy cold_room_rate_versions_sel on cold_room_rate_versions
    for select to authenticated using (auth_has_farm_role(farm_id, 'field_operator'));
revoke insert, update, delete on cold_room_rate_versions from authenticated;
grant select on cold_room_rate_versions to authenticated;

-- =====================================================================
-- 3. Append-only cold_room_energy_logs (manual daily kWh fallback)
-- =====================================================================
create table cold_room_energy_logs (
    id           uuid primary key,
    farm_id      uuid not null references farms(id),
    cold_room_id uuid not null,
    log_date     date not null,
    kwh          numeric(12,3) not null check (kwh >= 0),
    source       text not null default 'manual' check (source in ('manual', 'meter_photo', 'utility_bill')),
    notes        text check (notes is null or length(notes) <= 500),
    recorded_by  uuid not null,
    created_at   timestamptz not null default now(),
    foreign key (cold_room_id, farm_id) references cold_rooms(id, farm_id)
);

create index ix_cold_room_energy_logs_lookup
    on cold_room_energy_logs (farm_id, cold_room_id, log_date desc, created_at desc);

create trigger trg_cold_room_energy_logs_append_only
    before update or delete on cold_room_energy_logs
    for each row execute function forbid_mutation();

alter table cold_room_energy_logs enable row level security;
create policy cold_room_energy_logs_sel on cold_room_energy_logs
    for select to authenticated using (auth_has_farm_role(farm_id, 'field_operator'));
revoke insert, update, delete on cold_room_energy_logs from authenticated;
grant select on cold_room_energy_logs to authenticated;

-- =====================================================================
-- 4. Widen run_input_refs and seed cold.*@1 calc_config_versions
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
    'product_profile_version', 'cold_chain_lot', 'cold_lot_movement',
    'cold_room_spec_version', 'cold_room_rate_version', 'cold_room_energy_log'));

insert into calc_config_versions (module, version, module_version, effective_from, organization_id, config, notes)
values
    (
        'cold.heat_load',
        1,
        1,
        '1970-01-01',
        null,
        '{"air_density_kg_m3": 1.25, "default_ambient_temp_c": 30.0, "default_ambient_rh_pct": 75.0, "atm_pressure_kpa": 101.325}'::jsonb,
        'PLACEHOLDER pending refrigeration review'
    ),
    (
        'cold.storage',
        1,
        1,
        '1970-01-01',
        null,
        '{"mkt_delta_h_kj_mol": 83.144, "door_open_spike_min": 30.0, "hold_aging_warn_ratio": 0.8, "stale_hours_threshold": 6}'::jsonb,
        'PLACEHOLDER pending refrigeration review'
    ),
    (
        'cold.unit_cost',
        1,
        1,
        '1970-01-01',
        null,
        '{"currency": "IDR"}'::jsonb,
        'PLACEHOLDER pending refrigeration review'
    )
on conflict do nothing;

-- Refresh bumi_api policies/grants.
call public.apply_api_policies();
