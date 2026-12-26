-- =====================================================================
-- 060_block_nutrient_plans.sql
-- Planned kg N/P/K per block and season. Plans are made or cancelled, never edited.
-- =====================================================================
create table block_nutrient_plans (
    id          uuid primary key default gen_random_uuid(),
    farm_id     uuid not null references farms(id),
    block_id    uuid not null,
    season      text not null check (length(btrim(season)) between 1 and 80),
    starts_on   date not null,
    ends_on     date not null,
    n_kg        numeric(14,4) not null check (n_kg >= 0),
    p_kg        numeric(14,4) not null check (p_kg >= 0),
    k_kg        numeric(14,4) not null check (k_kg >= 0),
    status      text not null default 'active' check (status in ('active', 'cancelled')),
    created_by  uuid not null,
    created_at  timestamptz not null default now(),
    updated_at  timestamptz not null default now(),
    foreign key (block_id, farm_id) references blocks(id, farm_id),
    constraint ck_block_nutrient_plan_dates check (ends_on >= starts_on),
    constraint ck_block_nutrient_plan_amount check (n_kg + p_kg + k_kg > 0),
    constraint block_nutrient_plans_no_overlap exclude using gist
        (block_id with =, daterange(starts_on, ends_on, '[]') with &&) where (status = 'active')
);
create index ix_block_nutrient_plans_farm on block_nutrient_plans (farm_id, block_id, starts_on);

alter table block_nutrient_plans enable row level security;
create policy block_nutrient_plans_sel on block_nutrient_plans for select
    using (auth_has_farm_role(farm_id, 'field_operator'));
grant select on block_nutrient_plans to authenticated;
