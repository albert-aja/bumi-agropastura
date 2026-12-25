-- =====================================================================
-- 037_unify_ops.sql
-- Web field operations, livestock and equipment screens: pen capacity,
-- work order targets, attachment storage location and display names.
-- 036 is reserved for the weather bundle.
-- =====================================================================

alter table livestock_pens add column capacity int check (capacity > 0);

alter table work_orders add column equipment_id uuid;
alter table work_orders add column group_id uuid;
alter table work_orders add constraint fk_work_orders_equipment
    foreign key (equipment_id, farm_id) references equipment(id, farm_id);
alter table work_orders add constraint fk_work_orders_group
    foreign key (group_id, farm_id) references animal_groups(id, farm_id);
alter table work_orders add constraint ck_work_orders_one_target
    check (num_nonnulls(zone_id, equipment_id, group_id) <= 1);

-- A null storage_key means the attachment id, which covers every existing row.
alter table attachments add column storage_provider text not null default 'local'
    check (storage_provider in ('local', 's3'));
alter table attachments add column storage_key text;

-- Written by the backend from the sign-in token; RLS with no policy keeps PostgREST out.
create table user_profiles (
    user_id      uuid primary key,
    display_name text not null check (length(btrim(display_name)) between 1 and 100),
    updated_at   timestamptz not null default now()
);
alter table user_profiles enable row level security;
