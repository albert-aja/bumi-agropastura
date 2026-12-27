-- Wave 1, PR 3: Team & Membership Management
-- Soft deactivation on memberships (audit-safe), user_profiles.email lookup,
-- RLS helper updates requiring revoked_at IS NULL, and DB-only pending invites.

-- ---------------------------------------------------------------------
-- 1. Soft deactivation columns on organization_memberships & farm_memberships
-- ---------------------------------------------------------------------
alter table organization_memberships
    add column if not exists revoked_at timestamptz,
    add column if not exists revoked_by uuid;

alter table farm_memberships
    add column if not exists revoked_at timestamptz,
    add column if not exists revoked_by uuid;

-- ---------------------------------------------------------------------
-- 2. Email column on user_profiles for DB-only existing-user matching
-- ---------------------------------------------------------------------
alter table user_profiles
    add column if not exists email text;

create index if not exists ix_user_profiles_email_lower
    on user_profiles (lower(email))
    where email is not null;

-- ---------------------------------------------------------------------
-- 3. Update RLS helper functions to ignore revoked memberships
-- ---------------------------------------------------------------------
create or replace function auth_farm_role_rank(p_farm_id uuid) returns int
language sql stable security definer set search_path = public as $$
    select coalesce(max(r), 0) from (
        select role_rank(m.role) as r
          from farms f
          join organization_memberships m on m.organization_id = f.organization_id
         where f.id = p_farm_id
           and m.user_id = auth.uid()
           and m.revoked_at is null
           and m.role in ('owner', 'manager')
        union all
        select role_rank(fm.role)
          from farm_memberships fm
          join farms f on f.id = fm.farm_id
          join organization_memberships m on m.organization_id = f.organization_id and m.user_id = fm.user_id
         where fm.farm_id = p_farm_id
           and fm.user_id = auth.uid()
           and fm.revoked_at is null
           and m.revoked_at is null
    ) s
$$;

create or replace function auth_has_farm_role(p_farm_id uuid, p_min_role text) returns boolean
language sql stable security definer set search_path = public as $$
    select auth_farm_role_rank(p_farm_id) >= role_rank(p_min_role)
$$;

create or replace function auth_has_org_role(p_org_id uuid, p_min_role text) returns boolean
language sql stable security definer set search_path = public as $$
    select exists (
        select 1 from organization_memberships m
         where m.organization_id = p_org_id
           and m.user_id = auth.uid()
           and m.revoked_at is null
           and role_rank(m.role) >= role_rank(p_min_role)
    )
$$;

create or replace function auth_has_farm_scope(p_farm_id uuid, p_scope text)
returns boolean language sql stable security definer set search_path = public as $$
    select exists (
        select 1
          from farms f
          join organization_memberships m on m.organization_id = f.organization_id
         where f.id = p_farm_id
           and m.user_id = auth.uid()
           and m.revoked_at is null
           and m.role in ('owner', 'manager')
    )
    or exists (
        select 1
          from farm_memberships fm
          join farms f on f.id = fm.farm_id
          join organization_memberships m on m.organization_id = f.organization_id and m.user_id = fm.user_id
         where fm.farm_id = p_farm_id
           and fm.user_id = auth.uid()
           and fm.revoked_at is null
           and m.revoked_at is null
           and ('all' = any(fm.scopes) or p_scope = any(fm.scopes))
    )
$$;

-- ---------------------------------------------------------------------
-- 4. DB-only pending invites (auto-claimed on first /me/bootstrap)
-- ---------------------------------------------------------------------
create table if not exists org_member_invites (
    id               uuid primary key default gen_random_uuid(),
    organization_id  uuid not null references organizations(id) on delete cascade,
    email            text not null check (email = lower(btrim(email)) and email <> ''),
    org_role         text not null check (org_role in ('owner', 'manager', 'supervisor', 'field_operator')),
    farm_id          uuid null references farms(id) on delete cascade,
    farm_role        text null check (farm_role is null or farm_role in ('manager', 'supervisor', 'field_operator')),
    scopes           text[] not null default array['all']::text[],
    status           text not null default 'pending' check (status in ('pending', 'accepted', 'revoked')),
    invited_by       uuid not null,
    created_at       timestamptz not null default now(),
    accepted_at      timestamptz,
    accepted_by      uuid,
    revoked_at       timestamptz,
    revoked_by       uuid,
    constraint ck_omi_scopes check (
        cardinality(scopes) > 0
        and scopes <@ array['all', 'crop', 'livestock', 'inventory', 'equipment', 'post_production', 'commerce',
                            'water', 'sensors', 'map', 'field_ops', 'aquaculture']::text[]
    )
);

create unique index if not exists ux_org_member_invites_pending
    on org_member_invites (
        organization_id,
        email,
        coalesce(farm_id, '00000000-0000-0000-0000-000000000000'::uuid)
    )
    where status = 'pending';

alter table org_member_invites enable row level security;

drop policy if exists org_member_invites_owner_read on org_member_invites;
create policy org_member_invites_owner_read on org_member_invites
    for select
    using (auth_has_org_role(organization_id, 'owner'));

revoke insert, update, delete on org_member_invites from authenticated;
