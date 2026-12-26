-- Bumi Agropastura - fire watch settings per organization.
-- No row means the defaults (10 km, watch from 7 dry days, high from 14). The 1 mm wet-day rule is fixed.
-- The backend is the only writer; anyone who may see a farm of the organization may read.

create table fire_settings (
    organization_id uuid primary key references organizations(id) on delete cascade,
    radius_km       numeric(4,1) not null check (radius_km between 1 and 50),
    watch_days      int not null check (watch_days between 1 and 60),
    high_days       int not null check (high_days between 2 and 60),
    updated_by      uuid,
    updated_at      timestamptz not null default now(),
    check (watch_days < high_days)
);

alter table fire_settings enable row level security;
create policy fire_settings_select on fire_settings for select using (
    auth_has_org_role(organization_id, 'field_operator')
    or exists (select 1 from farms f where f.organization_id = fire_settings.organization_id
               and auth_has_farm_role(f.id, 'field_operator')));
grant select on fire_settings to authenticated;
