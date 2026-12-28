-- Water quality probes for aquaculture water units.
-- Widens device_attachments target_type check with 'water_unit'.
-- Seeds device type WATER_QUALITY v1 (no NH3 channel: manual/lab only).
-- Allows null recorded_by on water_quality_readings ONLY when source = 'iot_sensor'.

alter table device_attachments drop constraint device_attachments_target_type_check;
alter table device_attachments add constraint device_attachments_target_type_check check (
    target_type = any (array[
        'zone', 'irrigation_line', 'pump', 'cold_room', 'tank',
        'herd_pen', 'warehouse', 'animal', 'equipment', 'water_unit'
    ]::text[])
);

insert into device_types (code, name)
values ('WATER_QUALITY', 'Water quality probe')
on conflict (code) do nothing;

-- WATER_QUALITY v1 already exists for irrigation/hydroponics (water_ph, water_ec_ds_m, water_temp_c).
-- Insert v2 for aquaculture probes (temp_c, do_mg_l, ph, salinity_psu, battery_v; no NH3 channel).
insert into device_type_versions (device_type_id, version, channels, sample_interval_s, stale_after_min, battery)
select id, 2,
       '[
          {"channel": "temp_c",       "unit": "°C",   "min": -5, "max": 60,  "agg": ["min", "max", "mean"]},
          {"channel": "do_mg_l",      "unit": "mg/L", "min": 0,  "max": 50,  "agg": ["min", "max", "mean"]},
          {"channel": "ph",           "unit": "pH",   "min": 0,  "max": 14,  "agg": ["min", "max", "mean"]},
          {"channel": "salinity_psu", "unit": "psu",  "min": 0,  "max": 100, "agg": ["min", "max", "mean"]},
          {"channel": "battery_v",    "unit": "V",    "min": 0,  "max": 15,  "agg": ["min"], "interval_s": 3600}
        ]'::jsonb,
       900,
       60,
       '{"low_v": 3.5}'::jsonb
from device_types where code = 'WATER_QUALITY'
on conflict (device_type_id, version) do nothing;

alter table water_quality_readings alter column recorded_by drop not null;
alter table water_quality_readings add constraint ck_wqr_recorded_by
    check (recorded_by is not null or source = 'iot_sensor');
