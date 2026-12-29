-- =====================================================================
-- 107_phi_stock_hold_and_product_catalog.sql
-- PHI stock hold propagation metadata on inv_lot_hold_events and
-- versioned, org-overridable crop-protection product catalog.
--
-- Guardrails:
-- - Seeded global waiting days are starter PLACEHOLDER values only,
--   never legally certified product labels.
-- - Append-only: crop_protection_product_versions and
--   inv_lot_hold_events are protected by forbid_mutation().
-- - Tenant isolation: private org catalog rows are visible only to
--   members of that organization; direct authenticated writes revoked.
-- =====================================================================

-- 1. Extend inv_lot_hold_events with structured reason_code and optional reference
alter table inv_lot_hold_events
    add column if not exists reason_code text
        check (reason_code is null or reason_code in ('MANUAL_HOLD', 'QA_HOLD', 'PHI_HOLD', 'RETRO_PHI_HOLD', 'RETRO_WITHDRAWAL_HOLD', 'RELEASE')),
    add column if not exists reference_type text,
    add column if not exists reference_id uuid;

create index if not exists ix_inv_lot_hold_events_ref
    on inv_lot_hold_events (lot_id, reference_id, reason_code)
    where reference_id is not null;

-- Preserve 'manual' for legacy/manual holds while surfacing 'RETRO_PHI_HOLD' / 'PHI_HOLD'
-- for automated PHI stock holds.
create or replace function inv_lot_block_reason(p_lot uuid) returns text
    language sql stable
as $$
    with latest as (
        select h.action, h.reason_code
          from inv_lot_hold_events h
         where h.lot_id = p_lot
         order by h.created_at desc, h.id desc
         limit 1
    )
    select case
        when (select action from latest) = 'hold' then
            case
                when (select reason_code from latest) in ('RETRO_PHI_HOLD', 'PHI_HOLD')
                    then (select reason_code from latest)
                else 'manual'
            end
        when exists (
            with recursive ancestors(id) as (
                select tl.trace_lot_id
                  from inv_lot_trace_links tl
                 where tl.inv_lot_id = p_lot
                union
                select e.parent_lot_id
                  from trace_lot_edges e
                  join ancestors a on a.id = e.child_lot_id
                 where e.parent_lot_id is not null
            )
            select 1
              from ancestors a
              join trace_lots t on t.id = a.id
             where t.status in ('quarantined', 'voided')
        ) then 'trace_lot'
        else null
    end;
$$;

-- 2. Crop-protection product catalog (global templates + org-private products)
create table if not exists crop_protection_products (
    id                uuid primary key default gen_random_uuid(),
    organization_id   uuid references organizations(id),
    code              text not null check (length(btrim(code)) > 0 and length(btrim(code)) <= 64),
    name              text not null check (length(btrim(name)) > 0 and length(btrim(name)) <= 200),
    active_ingredient text not null check (length(btrim(active_ingredient)) > 0 and length(btrim(active_ingredient)) <= 200),
    category          text not null check (category in ('insecticide', 'fungicide', 'herbicide', 'bactericide', 'biological', 'other')),
    is_active         boolean not null default true,
    created_at        timestamptz not null default now()
);

create unique index if not exists ux_crop_protection_products_org_code
    on crop_protection_products (coalesce(organization_id, '00000000-0000-0000-0000-000000000000'::uuid), upper(code));

create index if not exists ix_crop_protection_products_org
    on crop_protection_products (organization_id, is_active);

-- 3. Immutable versioned waiting-day entries
create table if not exists crop_protection_product_versions (
    id                 uuid primary key default gen_random_uuid(),
    product_id         uuid not null references crop_protection_products(id),
    organization_id    uuid references organizations(id),
    version_no         integer not null check (version_no >= 1),
    effective_from     date not null default '1970-01-01',
    default_phi_days   integer not null check (default_phi_days >= 0),
    default_rei_hours  integer check (default_rei_hours is null or default_rei_hours >= 0),
    crop_phi_overrides jsonb not null default '{}'::jsonb,
    notes              text,
    is_placeholder     boolean generated always as (coalesce(notes, '') ilike '%PLACEHOLDER%') stored,
    created_by         uuid,
    created_at         timestamptz not null default now()
);

create unique index if not exists ux_crop_protection_product_versions_unique
    on crop_protection_product_versions (
        product_id,
        coalesce(organization_id, '00000000-0000-0000-0000-000000000000'::uuid),
        version_no
    );

create index if not exists ix_crop_protection_product_versions_lookup
    on crop_protection_product_versions (product_id, organization_id, effective_from desc, version_no desc);

drop trigger if exists trg_crop_protection_product_versions_immutable on crop_protection_product_versions;
create trigger trg_crop_protection_product_versions_immutable
    before update or delete on crop_protection_product_versions
    for each row execute function forbid_mutation();

-- 4. RLS & privilege hardening
alter table crop_protection_products enable row level security;
alter table crop_protection_product_versions enable row level security;

drop policy if exists crop_protection_products_sel on crop_protection_products;
create policy crop_protection_products_sel on crop_protection_products
    for select to authenticated using (
        organization_id is null
        or auth_has_org_role(organization_id, 'field_operator')
    );

drop policy if exists crop_protection_product_versions_sel on crop_protection_product_versions;
create policy crop_protection_product_versions_sel on crop_protection_product_versions
    for select to authenticated using (
        organization_id is null
        or auth_has_org_role(organization_id, 'field_operator')
    );

revoke insert, update, delete on crop_protection_products, crop_protection_product_versions from authenticated;
grant select on crop_protection_products, crop_protection_product_versions to authenticated;

-- 5. Optional additive provenance links
alter table crop_treatments
    add column if not exists product_version_id uuid references crop_protection_product_versions(id);

alter table inv_items
    add column if not exists crop_protection_product_id uuid references crop_protection_products(id);

-- 6. Idempotent global starter seeds (all explicitly flagged as PLACEHOLDER)
with seed(code, name, active_ingredient, category, default_phi_days, default_rei_hours) as (
    values
        ('CP_MANCOZEB',         'Mancozeb 80 WP',              'Mancozeb',             'fungicide',   14, 24),
        ('CP_AZOXYSTROBIN',     'Azoxystrobin 250 SC',         'Azoxystrobin',         'fungicide',    7, 12),
        ('CP_COPPER_HYDROXIDE', 'Copper Hydroxide',            'Copper Hydroxide',     'bactericide',  7, 24),
        ('CP_ABAMECTIN',        'Abamectin 18 EC',             'Abamectin',            'insecticide', 14, 12),
        ('CP_EMAMECTIN',        'Emamectin Benzoate',          'Emamectin Benzoate',   'insecticide',  7, 12),
        ('CP_IMIDACLOPRID',     'Imidacloprid 200 SL',         'Imidacloprid',         'insecticide', 21, 12),
        ('CP_GLUFOSINATE',      'Glufosinate-Ammonium',        'Glufosinate-Ammonium', 'herbicide',   14, 12),
        ('CP_NEEM_BIO',         'Azadirachtin / Neem Extract', 'Azadirachtin',         'biological',   3,  4)
),
ins_products as (
    insert into crop_protection_products (organization_id, code, name, active_ingredient, category, is_active)
    select null, s.code, s.name, s.active_ingredient, s.category, true
      from seed s
    on conflict ((coalesce(organization_id, '00000000-0000-0000-0000-000000000000'::uuid)), (upper(code))) do nothing
    returning id, code
)
insert into crop_protection_product_versions (
    product_id, organization_id, version_no, effective_from,
    default_phi_days, default_rei_hours, crop_phi_overrides, notes
)
select p.id, null, 1, '1970-01-01',
       s.default_phi_days, s.default_rei_hours, '{}'::jsonb,
       'PLACEHOLDER pending agronomy & label review'
  from seed s
  join crop_protection_products p
    on p.organization_id is null
   and upper(p.code) = upper(s.code)
on conflict (product_id, (coalesce(organization_id, '00000000-0000-0000-0000-000000000000'::uuid)), version_no) do nothing;

call public.apply_api_policies();
