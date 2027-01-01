-- =====================================================================
-- 153_shared_space_cost_rules.sql
-- Shared-space / polyculture cost splitting rules (§4.3 Part A).
--
-- Supports co-located operations:
--   * Silvopasture (cattle/poultry under oil palm)
--   * Mina padi (rice + fish co-located)
--   * Polyculture ponds (multi-cohort water units)
--
-- Advisory & immutable only:
--   * Never mutates historical calculation_runs, calculation_results,
--     inv_ledger, or costing.batch@1 rows.
--   * Missing basis inputs (area, biomass, head count, weight_pct) stay
--     NULL and surface as incomplete rather than coercing to 0.
-- =====================================================================

create table if not exists shared_space_cost_rules (
    id               uuid primary key default gen_random_uuid(),
    farm_id          uuid not null references farms(id),
    space_type       text not null check (space_type in (
                         'silvopasture', 'mina_padi', 'polyculture_pond', 'other')),
    space_ref_type   text not null check (space_ref_type in (
                         'block', 'zone', 'water_unit', 'hierarchy_node')),
    space_ref_id     uuid not null,
    name             text not null check (length(btrim(name)) between 1 and 120),
    allocation_basis text not null check (allocation_basis in (
                         'area_share', 'biomass_share', 'head_share', 'weight_pct')),
    effective_from   date not null default current_date,
    effective_to     date,
    notes            text check (notes is null or length(btrim(notes)) <= 500),
    active           boolean not null default true,
    created_by       uuid not null,
    created_at       timestamptz not null default now(),
    unique (id, farm_id),
    check (effective_to is null or effective_to >= effective_from)
);

create index if not exists ix_shared_space_rules_farm_ref
    on shared_space_cost_rules (farm_id, space_ref_type, space_ref_id)
    where active = true;

create table if not exists shared_space_cost_rule_layers (
    id           uuid primary key default gen_random_uuid(),
    farm_id      uuid not null references farms(id),
    rule_id      uuid not null,
    layer_label  text not null check (length(btrim(layer_label)) between 1 and 80),
    subject_type text not null check (subject_type in ('batch', 'herd', 'aqua_cohort')),
    subject_id   uuid not null,
    weight_pct   numeric(7,4) check (weight_pct is null or (weight_pct >= 0 and weight_pct <= 100)),
    created_at   timestamptz not null default now(),
    unique (rule_id, subject_type, subject_id),
    foreign key (rule_id, farm_id) references shared_space_cost_rules(id, farm_id) on delete cascade
);

create index if not exists ix_shared_space_layers_subject
    on shared_space_cost_rule_layers (farm_id, subject_type, subject_id);

drop trigger if exists trg_shared_space_rule_layers_immutable on shared_space_cost_rule_layers;
create trigger trg_shared_space_rule_layers_immutable
    before update or delete on shared_space_cost_rule_layers
    for each row execute function forbid_mutation();

alter table shared_space_cost_rules enable row level security;
alter table shared_space_cost_rule_layers enable row level security;

drop policy if exists shared_space_cost_rules_sel on shared_space_cost_rules;
create policy shared_space_cost_rules_sel on shared_space_cost_rules
    for select to authenticated
    using (auth_has_farm_role(farm_id, 'manager'));

drop policy if exists shared_space_cost_rule_layers_sel on shared_space_cost_rule_layers;
create policy shared_space_cost_rule_layers_sel on shared_space_cost_rule_layers
    for select to authenticated
    using (auth_has_farm_role(farm_id, 'manager'));

revoke insert, update, delete on shared_space_cost_rules, shared_space_cost_rule_layers from authenticated;
grant select on shared_space_cost_rules, shared_space_cost_rule_layers to authenticated;

call public.apply_api_policies();
