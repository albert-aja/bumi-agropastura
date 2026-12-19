-- 003_iot.sql: F1 schema (devices, attachments, telemetry, features) + device-type seed + aggregation config.
-- Advisory only: nothing here controls an actuator. Telemetry/features are written by the backend only.

-- =====================================================================
-- 1. device types (versioned, immutable versions)
-- =====================================================================
create table device_types (
    id    uuid primary key default gen_random_uuid(),
    code  text not null unique,
    name  text not null
);

create table device_type_versions (
    id              uuid primary key default gen_random_uuid(),
    device_type_id  uuid not null references device_types(id),
    version         int  not null check (version > 0),
    -- array of {"channel","unit","min","max","agg":[min,max,mean,sum,time_above],"threshold"?,"interval_s"?}
    -- interval_s: optional per-channel sample interval (seconds); absent -> sample_interval_s of the version
    channels        jsonb not null check (jsonb_typeof(channels) = 'array'),
    sample_interval_s int not null check (sample_interval_s > 0),
    stale_after_min   int not null check (stale_after_min > 0),
    battery         jsonb not null default '{}'::jsonb,
    created_at      timestamptz not null default now(),
    unique (device_type_id, version)
);
create trigger trg_device_type_versions_immutable before update or delete on device_type_versions
    for each row execute function forbid_mutation();

-- =====================================================================
-- 2. devices and attachments
-- =====================================================================
create table devices (
    id                     uuid primary key default gen_random_uuid(),
    farm_id                uuid not null references farms(id),
    device_type_version_id uuid not null references device_type_versions(id),
    serial                 text not null unique,
    name                   text not null,
    status                 text not null default 'active' check (status in ('active', 'retired')),
    is_simulated           boolean not null,
    key_hash               text not null,
    key_rotated_at         timestamptz,
    created_at             timestamptz not null default now(),
    unique (id, farm_id)
);

create table device_attachments (
    id           uuid primary key default gen_random_uuid(),
    farm_id      uuid not null references farms(id),
    device_id    uuid not null,
    target_type  text not null check (target_type in ('zone', 'irrigation_line', 'pump', 'cold_room', 'tank', 'herd_pen')),
    target_id    uuid not null,
    meter_role   text check (meter_role in ('line_meter', 'zone_meter')),
    valid_during tstzrange not null,
    created_at   timestamptz not null default now(),
    foreign key (device_id, farm_id) references devices(id, farm_id),
    exclude using gist (device_id with =, valid_during with &&)
);
create index idx_device_attachments_target on device_attachments (target_type, target_id);

-- =====================================================================
-- 3. raw telemetry (append-only)
-- =====================================================================
create table telemetry_readings (
    id            bigserial primary key,
    farm_id       uuid not null references farms(id),
    device_id     uuid not null,
    channel       text not null,
    ts            timestamptz not null,
    seq           int not null default 0,
    value         numeric,
    raw_value     numeric,
    unit          text,
    source        text not null check (source in ('iot_sensor', 'simulated')),
    quality       text not null check (quality in ('measured', 'missing')),
    reject_reason text,
    received_at   timestamptz not null default now(),
    unique (device_id, channel, ts, seq),
    check ((quality = 'missing') = (value is null)),
    foreign key (device_id, farm_id) references devices(id, farm_id)
);
create index idx_telemetry_readings_dev_ch_ts on telemetry_readings (device_id, channel, ts);
create index idx_telemetry_readings_received on telemetry_readings (received_at);
create index idx_telemetry_readings_dev_received on telemetry_readings (device_id, received_at);
create trigger trg_telemetry_readings_append_only before update or delete on telemetry_readings
    for each row execute function forbid_mutation();

-- =====================================================================
-- 4. features (hourly / daily aggregates); only is_current true -> false may change
-- =====================================================================
create table telemetry_features (
    id               bigserial primary key,
    farm_id          uuid not null references farms(id),
    subject_type     text not null,
    subject_id       uuid not null,
    channel          text not null,
    period_type      text not null check (period_type in ('hour', 'day')),
    period_start     timestamptz not null,
    period_end       timestamptz not null,
    revision         int not null default 1,
    is_current       boolean not null default true,
    min_value        numeric,
    max_value        numeric,
    mean_value       numeric,
    sum_value        numeric,
    time_above_min   numeric,
    sample_count     int not null default 0,
    expected_count   numeric,
    completeness     numeric(5,4),
    quality          text not null check (quality in ('measured', 'missing')),
    device_ids       uuid[] not null default '{}',
    first_reading_id bigint,
    last_reading_id  bigint,
    created_at       timestamptz not null default now(),
    unique (farm_id, subject_type, subject_id, channel, period_type, period_start, revision)
);
-- farm_id is part of the key: a subject id is only meaningful inside its farm
create unique index uq_telemetry_features_current
    on telemetry_features (farm_id, subject_type, subject_id, channel, period_type, period_start) where is_current;

create function telemetry_feature_guard() returns trigger language plpgsql as $$
begin
    if tg_op = 'DELETE' then
        raise exception 'telemetry features cannot be deleted' using errcode = '55000';
    end if;
    if (to_jsonb(new) - 'is_current') is distinct from (to_jsonb(old) - 'is_current')
       or (new.is_current and not old.is_current) then
        raise exception 'telemetry features are immutable except demotion of is_current' using errcode = '55000';
    end if;
    return new;
end $$;
create trigger trg_telemetry_feature_guard before update or delete on telemetry_features
    for each row execute function telemetry_feature_guard();

-- =====================================================================
-- 5. aggregation watermark (single row)
-- =====================================================================
create table aggregation_state (
    id               int primary key check (id = 1),
    last_received_at timestamptz,
    last_hour_end    timestamptz
);
insert into aggregation_state (id) values (1);

-- re-aggregation requests: a back-dated attachment change (DeviceService.attach with from < last_hour_end) records
-- [from_ts, to_ts) for the old and the new subject; the next aggregation pass recomputes those closed hours and
-- local days (bounded slices per pass) and deletes the request once covered. Backend only.
create table aggregation_requests (
    id           bigserial primary key,
    farm_id      uuid not null references farms(id),
    subject_type text not null,
    subject_id   uuid not null,
    from_ts      timestamptz not null,
    to_ts        timestamptz not null,
    created_at   timestamptz not null default now(),
    check (from_ts < to_ts)
);

-- =====================================================================
-- 6. RLS: members read; the backend is the sole writer of devices, attachments, telemetry and features
--    (DeviceService checks farm ownership of the attachment target; a PostgREST write could not)
-- =====================================================================
alter table device_types          enable row level security;
alter table device_type_versions  enable row level security;
alter table devices               enable row level security;
alter table device_attachments    enable row level security;
alter table telemetry_readings    enable row level security;
alter table telemetry_features    enable row level security;
alter table aggregation_state     enable row level security;
alter table aggregation_requests  enable row level security;

create policy dtype_read   on device_types         for select to authenticated using (true);
create policy dtypev_read  on device_type_versions for select to authenticated using (true);
create policy devices_sel  on devices              for select using (auth_has_farm_role(farm_id, 'field_operator'));
create policy dattach_sel  on device_attachments   for select using (auth_has_farm_role(farm_id, 'field_operator'));
create policy treadings_sel on telemetry_readings  for select using (auth_has_farm_role(farm_id, 'field_operator'));
create policy tfeatures_sel on telemetry_features  for select using (auth_has_farm_role(farm_id, 'field_operator'));
-- no policies on aggregation_state / aggregation_requests: backend only

-- =====================================================================
-- 7. seeds: device types and aggregation config
-- =====================================================================
insert into device_types (code, name) values
    ('WEATHER_STATION', 'Weather station'),
    ('SOIL_PROBE', 'Soil probe'),
    ('FLOW_METER', 'Flow meter');

insert into device_type_versions (device_type_id, version, channels, sample_interval_s, stale_after_min, battery)
select id, 1, '[
  {"channel":"temp_c","unit":"°C","min":-20,"max":60,"agg":["min","max","mean"]},
  {"channel":"rh_pct","unit":"%","min":0,"max":100,"agg":["min","max","mean"]},
  {"channel":"rain_mm","unit":"mm","min":0,"max":200,"agg":["sum"]},
  {"channel":"leaf_wetness_pct","unit":"%","min":0,"max":100,"agg":["mean","time_above"],"threshold":50},
  {"channel":"battery_v","unit":"V","min":0,"max":15,"agg":["min"],"interval_s":3600}
]'::jsonb, 300, 30, '{"v_min":3.3,"v_max":4.2}'::jsonb
from device_types where code = 'WEATHER_STATION';

insert into device_type_versions (device_type_id, version, channels, sample_interval_s, stale_after_min, battery)
select id, 1, '[
  {"channel":"soil_moisture_mm","unit":"mm","min":0,"max":500,"agg":["min","max","mean"]},
  {"channel":"soil_ec_ds_m","unit":"dS/m","min":0,"max":20,"agg":["mean"]},
  {"channel":"battery_v","unit":"V","min":0,"max":15,"agg":["min"],"interval_s":3600}
]'::jsonb, 900, 60, '{"v_min":3.3,"v_max":4.2}'::jsonb
from device_types where code = 'SOIL_PROBE';

insert into device_type_versions (device_type_id, version, channels, sample_interval_s, stale_after_min, battery)
select id, 1, '[
  {"channel":"flow_l_min","unit":"L/min","min":0,"max":5000,"agg":["mean","max"]},
  {"channel":"volume_l","unit":"L","min":0,"max":1000000,"agg":["sum"]},
  {"channel":"pressure_kpa","unit":"kPa","min":0,"max":1000,"agg":["mean","min","max"]},
  {"channel":"battery_v","unit":"V","min":0,"max":15,"agg":["min"],"interval_s":3600}
]'::jsonb, 60, 15, '{"v_min":3.3,"v_max":4.2}'::jsonb
from device_types where code = 'FLOW_METER';

-- effective_from explicit: resolves for any date (new rows would otherwise default to 2026-01-01)
insert into calc_config_versions (module, version, config, notes, effective_from)
values ('telemetry_aggregation', 1,
        '{"min_completeness":0.8,"future_skew_min":5,"max_batch":1000}'::jsonb,
        'F1 aggregation defaults', '1970-01-01');
