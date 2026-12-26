-- IoT simulator part 1: tanks, cold rooms, the warehouse attachment target and 13 sensor types.
-- Advisory only: every device here is a sensor.

create table tanks (
    id          uuid primary key default gen_random_uuid(),
    farm_id     uuid not null references farms(id),
    code        text not null,
    name        text not null,
    contents    text not null check (contents in ('water', 'fuel')),
    capacity_l  numeric(12,2) check (capacity_l > 0),
    unique (farm_id, code),
    unique (id, farm_id)
);

create table cold_rooms (
    id       uuid primary key default gen_random_uuid(),
    farm_id  uuid not null references farms(id),
    code     text not null,
    name     text not null,
    unique (farm_id, code),
    unique (id, farm_id)
);

create function forbid_row_delete() returns trigger language plpgsql as $$
begin
    raise exception '% rows cannot be deleted', tg_table_name using errcode = '55000';
end $$;

do $$
declare t text;
begin
    foreach t in array array['tanks', 'cold_rooms'] loop
        execute format('create trigger trg_%s_no_delete before delete on %I'
                       || ' for each row execute function forbid_row_delete()', t, t);
        execute format('alter table %I enable row level security', t);
        execute format('create policy %I on %I for select using (auth_has_farm_role(farm_id, ''field_operator''))',
                       t || '_sel', t);
        execute format('grant select on %I to authenticated', t);
    end loop;
end $$;

alter table device_attachments drop constraint device_attachments_target_type_check;
alter table device_attachments add constraint device_attachments_target_type_check
    check (target_type in ('zone', 'irrigation_line', 'pump', 'cold_room', 'tank', 'herd_pen', 'warehouse'));

insert into device_types (code, name) values
    ('RAIN_GAUGE', 'Rain gauge'),
    ('WATER_QUALITY', 'Water quality sensor'),
    ('PUMP_MONITOR', 'Pump monitor'),
    ('TANK_LEVEL', 'Tank level sensor'),
    ('WATER_METER', 'Water meter'),
    ('COLD_ROOM_SENSOR', 'Cold room sensor'),
    ('SILO_SENSOR', 'Silo sensor'),
    ('PEN_CLIMATE', 'Pen climate sensor'),
    ('ANIMAL_SCALE', 'Animal scale'),
    ('WIND_SENSOR', 'Wind sensor'),
    ('SUNLIGHT_SENSOR', 'Sunlight sensor'),
    ('FUEL_TANK', 'Fuel tank sensor'),
    ('EGG_COUNTER', 'Egg counter');

insert into device_type_versions (device_type_id, version, channels, sample_interval_s, stale_after_min, battery)
select t.id, 1,
       x.channels::jsonb || '[{"channel":"battery_v","unit":"V","min":0,"max":15,"agg":["min"],"interval_s":3600}]'::jsonb,
       x.interval_s, greatest(x.interval_s * 3 / 60, 15), '{"v_min":3.3,"v_max":4.2}'::jsonb
from (values
    ('RAIN_GAUGE', 300, '[
      {"channel":"gauge_rain_mm","unit":"mm","min":0,"max":200,"agg":["sum"]}]'),
    ('WATER_QUALITY', 900, '[
      {"channel":"water_ph","unit":"pH","min":0,"max":14,"agg":["min","max","mean"]},
      {"channel":"water_ec_ds_m","unit":"dS/m","min":0,"max":20,"agg":["min","max","mean"]},
      {"channel":"water_temp_c","unit":"°C","min":0,"max":60,"agg":["min","max","mean"]}]'),
    ('PUMP_MONITOR', 60, '[
      {"channel":"power_kw","unit":"kW","min":0,"max":500,"agg":["min","max","mean"]},
      {"channel":"vibration_mm_s","unit":"mm/s","min":0,"max":50,"agg":["min","max","mean"]},
      {"channel":"motor_temp_c","unit":"°C","min":-20,"max":150,"agg":["min","max","mean"]},
      {"channel":"running","unit":"flag","min":0,"max":1,"agg":["mean","time_above"],"threshold":0.5}]'),
    ('TANK_LEVEL', 300, '[
      {"channel":"level_pct","unit":"%","min":0,"max":100,"agg":["min","max","mean"]}]'),
    ('WATER_METER', 300, '[
      {"channel":"flow_l_min","unit":"L/min","min":0,"max":5000,"agg":["min","max","mean"]},
      {"channel":"volume_l","unit":"L","min":0,"max":1000000,"agg":["sum"]}]'),
    ('COLD_ROOM_SENSOR', 300, '[
      {"channel":"temp_c","unit":"°C","min":-30,"max":60,"agg":["min","max","mean"]},
      {"channel":"rh_pct","unit":"%","min":0,"max":100,"agg":["min","max","mean"]},
      {"channel":"door_open","unit":"flag","min":0,"max":1,"agg":["mean","time_above"],"threshold":0.5}]'),
    ('SILO_SENSOR', 900, '[
      {"channel":"temp_c","unit":"°C","min":-30,"max":60,"agg":["min","max","mean"]},
      {"channel":"rh_pct","unit":"%","min":0,"max":100,"agg":["min","max","mean"]},
      {"channel":"fill_pct","unit":"%","min":0,"max":100,"agg":["min","max","mean"]}]'),
    ('PEN_CLIMATE', 300, '[
      {"channel":"temp_c","unit":"°C","min":-30,"max":60,"agg":["min","max","mean"]},
      {"channel":"rh_pct","unit":"%","min":0,"max":100,"agg":["min","max","mean"]},
      {"channel":"nh3_ppm","unit":"ppm","min":0,"max":100,"agg":["min","max","mean"]},
      {"channel":"co2_ppm","unit":"ppm","min":0,"max":10000,"agg":["min","max","mean"]}]'),
    ('ANIMAL_SCALE', 900, '[
      {"channel":"last_weight_kg","unit":"kg","min":0,"max":2000,"agg":["min","max","mean"]}]'),
    ('WIND_SENSOR', 300, '[
      {"channel":"wind_speed_m_s","unit":"m/s","min":0,"max":60,"agg":["min","max","mean"]},
      {"channel":"wind_dir_deg","unit":"deg","min":0,"max":360,"agg":["min","max","mean"]}]'),
    ('SUNLIGHT_SENSOR', 300, '[
      {"channel":"solar_w_m2","unit":"W/m2","min":0,"max":1400,"agg":["min","max","mean"]}]'),
    ('FUEL_TANK', 900, '[
      {"channel":"fuel_level_pct","unit":"%","min":0,"max":100,"agg":["min","max","mean"]}]'),
    ('EGG_COUNTER', 900, '[
      {"channel":"egg_count","unit":"eggs","min":0,"max":100000,"agg":["sum"]}]')
) as x(code, interval_s, channels)
join device_types t on t.code = x.code;
