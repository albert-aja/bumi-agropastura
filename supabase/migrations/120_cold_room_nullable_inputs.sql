-- D13: Preserve blank (NULL) cold-room heat, maintenance, and labor inputs instead of coercing to 0.
-- Existing rows are unchanged; only future inserts may leave these columns NULL when unrecorded.

alter table cold_room_spec_versions
    alter column ach_per_day drop not null,
    alter column ach_per_day drop default,
    alter column equip_load_w drop not null,
    alter column equip_load_w drop default,
    alter column defrost_heat_kwh_day drop not null,
    alter column defrost_heat_kwh_day drop default;

alter table cold_room_rate_versions
    alter column maintenance_per_day drop not null,
    alter column maintenance_per_day drop default,
    alter column labor_per_day drop not null,
    alter column labor_per_day drop default;
