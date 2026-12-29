-- =====================================================================
-- 111_automated_npk_ledger_feeds.sql
-- Automated Fertilizer & Crop-Removal Ledger Feeds (§4.2):
--   1. Additive provenance/idempotency columns on block_nutrient_entries
--      so inventory fertilizer issues and harvest weight removals post
--      append-only, deduplicated elemental NPK rows.
--   2. Optional nullable NPK composition metadata on inv_items
--      (NULL = unmeasured/unknown; never coerced to 0).
--   3. Effective-dated, append-only crop_nutrient_removal_versions table
--      with global PLACEHOLDER seeds (org overrides supported via
--      nullable organization_id).
-- =====================================================================

-- 1. Provenance & idempotency columns on block_nutrient_entries
alter table block_nutrient_entries
    add column if not exists source_type text
        check (source_type is null or source_type in ('manual', 'inventory_issue', 'harvest_report', 'palm_harvest')),
    add column if not exists source_id uuid,
    add column if not exists source_revision_no int
        check (source_revision_no is null or source_revision_no >= 1),
    add column if not exists is_placeholder boolean not null default false,
    add column if not exists metadata jsonb;

alter table block_nutrient_entries
    drop constraint if exists ck_block_nutrient_source_pair;

alter table block_nutrient_entries
    add constraint ck_block_nutrient_source_pair check (
        (source_type is null or source_type = 'manual') = (source_id is null)
    );

create unique index if not exists ux_block_nutrient_source_idempotent
    on block_nutrient_entries (farm_id, source_type, source_id, coalesce(source_revision_no, 1))
    where source_type is not null
      and source_type <> 'manual'
      and kind <> 'void';

create index if not exists ix_block_nutrient_source_lookup
    on block_nutrient_entries (farm_id, source_type, source_id)
    where source_type is not null and source_type <> 'manual';

-- 2. Nullable NPK composition metadata on inv_items (NULL = unknown)
alter table inv_items
    add column if not exists n_pct numeric(7,4)
        check (n_pct is null or (n_pct >= 0 and n_pct <= 100)),
    add column if not exists p_pct numeric(7,4)
        check (p_pct is null or (p_pct >= 0 and p_pct <= 100)),
    add column if not exists k_pct numeric(7,4)
        check (k_pct is null or (k_pct >= 0 and k_pct <= 100)),
    add column if not exists pk_unit text
        check (pk_unit is null or pk_unit in ('element', 'oxide'));

-- 3. Effective-dated, append-only crop nutrient removal coefficients (kg elemental per metric ton)
create table if not exists crop_nutrient_removal_versions (
    id              uuid primary key default gen_random_uuid(),
    organization_id uuid references organizations(id),
    crop_profile_id uuid not null references crop_profiles(id),
    effective_from  date not null,
    n_kg_per_t      numeric(10,4) not null check (n_kg_per_t >= 0),
    p_kg_per_t      numeric(10,4) not null check (p_kg_per_t >= 0),
    k_kg_per_t      numeric(10,4) not null check (k_kg_per_t >= 0),
    pk_unit         text not null default 'element' check (pk_unit in ('element', 'oxide')),
    notes           text check (notes is null or length(notes) <= 1000),
    is_placeholder  boolean not null
        generated always as (coalesce(notes, '') ~* '(placeholder|pending)') stored,
    created_at      timestamptz not null default now()
);

create unique index if not exists ux_crop_nutrient_removal_scope_date
    on crop_nutrient_removal_versions (
        coalesce(organization_id, '00000000-0000-0000-0000-000000000000'::uuid),
        crop_profile_id,
        effective_from
    );

drop trigger if exists trg_crop_nutrient_removal_immutable on crop_nutrient_removal_versions;
create trigger trg_crop_nutrient_removal_immutable
    before update or delete on crop_nutrient_removal_versions
    for each row execute function forbid_mutation();

alter table crop_nutrient_removal_versions enable row level security;

drop policy if exists crop_nutrient_removal_sel on crop_nutrient_removal_versions;
create policy crop_nutrient_removal_sel on crop_nutrient_removal_versions
    for select to authenticated
    using (
        organization_id is null
        or auth_has_org_role(organization_id, 'field_operator')
    );

revoke insert, update, delete on crop_nutrient_removal_versions from authenticated;
grant select on crop_nutrient_removal_versions to authenticated;

-- Global starter seeds (explicitly marked PLACEHOLDER pending agronomy review).
-- Unseeded crops intentionally stay missing so feeds skip removal instead of coercing to 0.
insert into crop_nutrient_removal_versions (
    organization_id, crop_profile_id, effective_from, n_kg_per_t, p_kg_per_t, k_kg_per_t, pk_unit, notes
)
select null, p.id, '1970-01-01', v.n_kg_per_t, v.p_kg_per_t, v.k_kg_per_t, 'element',
       'PLACEHOLDER pending agronomy review'
  from crop_profiles p
  join (values
    ('OIL_PALM',     2.9400, 0.4400, 3.7100),
    ('CORN',        14.0000, 2.5000, 3.5000),
    ('NAPIER_GRASS', 3.5000, 0.6000, 4.2000),
    ('PADI',        13.5000, 2.4000, 2.8000),
    ('CASSAVA',      2.3000, 0.5000, 3.4000),
    ('CHILI',        3.8000, 0.6000, 4.4000),
    ('COCOA',       20.0000, 4.0000, 10.0000),
    ('COFFEE',      22.0000, 2.0000, 18.0000),
    ('COCONUT',      5.5000, 0.8000, 7.2000),
    ('BANANA',       1.9000, 0.2600, 4.8000)
  ) as v(code, n_kg_per_t, p_kg_per_t, k_kg_per_t) on v.code = p.code
on conflict do nothing;

call public.apply_api_policies();
