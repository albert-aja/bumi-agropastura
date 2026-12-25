-- IoT simulator part 3: GPS fixes of animal collars and tractor trackers. Advisory only: trackers are sensors.

create table device_positions (
    id          bigserial primary key,
    farm_id     uuid not null references farms(id),
    device_id   uuid not null references devices(id),
    ts          timestamptz not null,
    received_at timestamptz not null default now(),
    lat         double precision not null check (lat between -90 and 90),
    lon         double precision not null check (lon between -180 and 180),
    accuracy_m  double precision check (accuracy_m >= 0),
    source      text not null check (source in ('iot_sensor', 'simulated')),
    unique (device_id, ts)
);
create index ix_device_positions_farm on device_positions (farm_id, ts);
create trigger trg_device_positions_append_only
    before update or delete on device_positions
    for each row execute function forbid_mutation();

alter table device_positions enable row level security;
create policy device_positions_sel on device_positions for select
    using (auth_has_farm_role(farm_id, 'field_operator'));
grant select on device_positions to authenticated;

alter table device_attachments drop constraint device_attachments_target_type_check;
alter table device_attachments add constraint device_attachments_target_type_check
    check (target_type in ('zone', 'irrigation_line', 'pump', 'cold_room', 'tank', 'herd_pen', 'warehouse',
                           'animal', 'equipment'));

insert into device_types (code, name) values
    ('ANIMAL_COLLAR', 'Animal GPS collar'),
    ('TRACTOR_TRACKER', 'Tractor GPS tracker');

-- Positions have their own table; the only reading is the hourly battery, so device health waits 3 hours.
insert into device_type_versions (device_type_id, version, channels, sample_interval_s, stale_after_min, battery)
select t.id, 1,
       '[{"channel":"battery_v","unit":"V","min":0,"max":15,"agg":["min"],"interval_s":3600}]'::jsonb,
       case t.code when 'ANIMAL_COLLAR' then 60 else 30 end, 180, '{"v_min":3.3,"v_max":4.2}'::jsonb
from device_types t where t.code in ('ANIMAL_COLLAR', 'TRACTOR_TRACKER');
