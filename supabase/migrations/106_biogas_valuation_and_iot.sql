-- =====================================================================
-- 106_biogas_valuation_and_iot.sql
-- Core Operations PR D:
--   1. Dated, append-only biogas energy rates (farm rate overrides the organisation rate).
--   2. Gas meter device type (BIOGAS_METER) attachable to a digester.
--   3. Nutrient credits from manure or digestate spread straight onto a block.
--   4. Thresholds of the BIOGAS_OUTPUT_DROP alert.
-- =====================================================================

-- 1. Rates. No rate is seeded: without one a day is unpriced, never zero.
create table biogas_energy_rates (
    id              uuid primary key default gen_random_uuid(),
    organization_id uuid not null references organizations(id),
    farm_id         uuid references farms(id),                 -- null = every farm of the organisation
    effective_from  date not null,
    idr_per_m3      numeric(14,4) not null check (idr_per_m3 >= 0),
    kwh_per_m3      numeric(10,4) not null check (kwh_per_m3 >= 0),
    idr_per_kwh     numeric(14,4) not null check (idr_per_kwh >= 0),
    notes           text check (notes is null or length(notes) <= 1000),
    is_placeholder  boolean generated always as (coalesce(notes like 'PLACEHOLDER%', false)) stored,
    created_by      uuid not null,
    created_at      timestamptz not null default clock_timestamp()
);
create index ix_biogas_energy_rates on biogas_energy_rates (organization_id, farm_id, effective_from desc);
create trigger trg_biogas_energy_rates_append_only before update or delete on biogas_energy_rates
    for each row execute function forbid_mutation();

alter table biogas_energy_rates enable row level security;
-- money: supervisors and above
create policy biogas_energy_rates_sel on biogas_energy_rates for select using (
    case when farm_id is null then auth_has_org_role(organization_id, 'supervisor')
         else auth_has_farm_role(farm_id, 'supervisor') end);
grant select on biogas_energy_rates to authenticated;
revoke insert, update, delete on biogas_energy_rates from authenticated;

-- 2. Gas meter. gas_m3 is the gas made since the previous reading, not a totaliser.
insert into device_types (code, name) values ('BIOGAS_METER', 'Biogas meter')
on conflict (code) do nothing;

insert into device_type_versions (device_type_id, version, channels, sample_interval_s, stale_after_min, battery)
select id, 1,
       '[
          {"channel": "gas_m3",    "unit": "m³", "min": 0, "max": 1000, "agg": ["sum"]},
          {"channel": "battery_v", "unit": "V",  "min": 0, "max": 15,   "agg": ["min"], "interval_s": 3600}
        ]'::jsonb,
       900, 60, '{"v_min":3.3,"v_max":4.2}'::jsonb
from device_types where code = 'BIOGAS_METER'
on conflict (device_type_id, version) do nothing;

alter table device_attachments drop constraint device_attachments_target_type_check;
alter table device_attachments add constraint device_attachments_target_type_check check (
    target_type = any (array[
        'zone', 'irrigation_line', 'pump', 'cold_room', 'tank',
        'herd_pen', 'warehouse', 'animal', 'equipment', 'water_unit', 'biogas_digester'
    ]::text[])
);

-- 3. A credit comes from exactly one source: a fertilizer batch, or a manure / digestate lot.
alter table fertilizer_nutrient_credits alter column batch_id drop not null;
alter table fertilizer_nutrient_credits add column manure_lot_id uuid;
alter table fertilizer_nutrient_credits
    add constraint fk_fert_credits_manure_lot foreign key (manure_lot_id, farm_id) references manure_lots(id, farm_id),
    add constraint ck_fert_credits_source check (num_nonnulls(batch_id, manure_lot_id) = 1);

-- 4. Alert thresholds.
insert into calc_config_versions (module, version, config, notes, effective_from)
values ('biogas_output_alert', 1,
        '{"recent_days":3,"min_recent_days":2,"baseline_days":14,"min_baseline_days":7,"drop_pct":30}'::jsonb,
        'PLACEHOLDER pending estate ops review', '1970-01-01')
on conflict do nothing;

call public.apply_api_policies();
