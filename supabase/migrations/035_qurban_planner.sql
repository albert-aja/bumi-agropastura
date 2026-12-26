-- 035_qurban_planner.sql
-- Idul Adha / Qurban planning for individual livestock.

alter table lvs_animals add unique (id, farm_id);

create table lvs_qurban_plans (
    id                 uuid primary key default gen_random_uuid(),
    farm_id            uuid not null references farms(id),
    name               text not null check (length(btrim(name)) between 1 and 120),
    target_date        date not null,
    species            text not null check (species in ('cattle', 'buffalo', 'goat', 'sheep')),
    min_age_months     int not null check (min_age_months >= 0),
    min_weight_kg      numeric(10,3) not null check (min_weight_kg > 0),
    adg_kg_day         numeric(8,4) not null check (adg_kg_day >= 0),
    created_by         uuid not null,
    created_at         timestamptz not null default now(),
    unique (id, farm_id)
);

create index ix_lvs_qurban_plans_farm on lvs_qurban_plans(farm_id, target_date desc);

create table lvs_qurban_reservations (
    id              uuid primary key default gen_random_uuid(),
    farm_id         uuid not null,
    plan_id         uuid not null,
    animal_id       uuid not null,
    buyer_name      text not null check (length(btrim(buyer_name)) between 1 and 120),
    buyer_contact   text check (buyer_contact is null or length(btrim(buyer_contact)) between 1 and 120),
    status          text not null default 'reserved'
                    check (status in ('reserved', 'cancelled', 'fulfilled')),
    created_by      uuid not null,
    created_at      timestamptz not null default now(),
    foreign key (plan_id, farm_id) references lvs_qurban_plans(id, farm_id),
    foreign key (animal_id, farm_id) references lvs_animals(id, farm_id)
);

create unique index ux_lvs_qurban_active_animal
    on lvs_qurban_reservations(plan_id, animal_id) where status = 'reserved';
create index ix_lvs_qurban_weighings on livestock_events(farm_id, animal_id, observed_at desc, created_at desc, id desc)
    where event_type = 'weighing' and animal_id is not null and uom = 'kg' and quantity > 0;

alter table lvs_qurban_plans enable row level security;
-- Buyer contacts are accessible only through the backend's scoped reservation endpoints.
alter table lvs_qurban_reservations enable row level security;

create policy lvs_qurban_plans_sel on lvs_qurban_plans
    for select using (auth_has_farm_role(farm_id, 'field_operator'));
grant select on lvs_qurban_plans to authenticated;
