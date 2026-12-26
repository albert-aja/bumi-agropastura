-- Bumi Agropastura - fixed fire patrol points and optional point references on stops.
-- Points are retired, never deleted, so historical patrol stops keep their names.

create table fire_patrol_points (
    id         uuid primary key default gen_random_uuid(),
    farm_id    uuid not null references farms(id) on delete cascade,
    name       text not null check (char_length(trim(name)) between 1 and 100),
    latitude   numeric(9,6) not null,
    longitude  numeric(9,6) not null,
    radius_m   int not null default 50 check (radius_m between 10 and 500),
    note       text,
    created_by uuid not null,
    created_at timestamptz not null default now(),
    retired_at timestamptz,
    unique (id, farm_id)
);
create unique index uq_fire_patrol_points_active_name
    on fire_patrol_points (farm_id, lower(trim(name))) where retired_at is null;

alter table fire_patrol_stops
    add column point_id uuid,
    add column point_distance_m numeric(8,1),
    add constraint fk_fire_patrol_stops_point
        foreign key (point_id, farm_id) references fire_patrol_points (id, farm_id);
create index ix_fire_patrol_stops_point on fire_patrol_stops (point_id, at desc) where point_id is not null;

alter table fire_patrol_points enable row level security;
create policy fire_patrol_points_sel on fire_patrol_points for select
    using (auth_has_farm_role(farm_id, 'field_operator'));
revoke insert, update, delete on fire_patrol_points from authenticated;
grant select on fire_patrol_points to authenticated;
