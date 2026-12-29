-- Allow attaching IoT devices (e.g. RAIN_GAUGE) directly to blocks so block-level daily rainfall
-- can take precedence over farm-centroid Open-Meteo imports for all zones inside that block.

alter table device_attachments drop constraint device_attachments_target_type_check;
alter table device_attachments add constraint device_attachments_target_type_check check (
    target_type = any (array[
        'zone', 'block', 'irrigation_line', 'pump', 'cold_room', 'tank',
        'herd_pen', 'warehouse', 'animal', 'equipment', 'water_unit', 'biogas_digester'
    ]::text[])
);
