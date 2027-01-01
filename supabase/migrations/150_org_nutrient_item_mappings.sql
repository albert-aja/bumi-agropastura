-- =====================================================================
-- 150_org_nutrient_item_mappings.sql
-- Preferred fertilizer stock-item mapping for Agri-MRP Lite (§4.3).
-- Org-scoped preference mapping each nutrient (N, P, K) to an inv_items
-- row with a recorded percentage, plus optional sack weight (kg) so the
-- 90-day MRP forecast can project product kg and sack counts read-only.
-- Zero stock mutations, zero automatic purchase orders.
-- =====================================================================

create table if not exists org_nutrient_item_mappings (
    id              uuid primary key default gen_random_uuid(),
    organization_id uuid not null references organizations(id),
    nutrient_code   text not null check (nutrient_code in ('N', 'P', 'K')),
    inv_item_id     uuid not null references inv_items(id),
    sack_weight_kg  numeric(10,2) check (sack_weight_kg is null or sack_weight_kg > 0),
    updated_by      uuid not null,
    updated_at      timestamptz not null default now(),
    unique (organization_id, nutrient_code)
);

create index if not exists ix_org_nutrient_item_mappings_item
    on org_nutrient_item_mappings (inv_item_id);

alter table org_nutrient_item_mappings enable row level security;

drop policy if exists org_nutrient_item_mappings_sel on org_nutrient_item_mappings;
create policy org_nutrient_item_mappings_sel on org_nutrient_item_mappings
    for select to authenticated
    using (auth_has_org_role(organization_id, 'field_operator'));

revoke insert, update, delete on org_nutrient_item_mappings from authenticated;
grant select on org_nutrient_item_mappings to authenticated;

call public.apply_api_policies();
