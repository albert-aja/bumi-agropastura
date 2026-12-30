-- Opt-in Field Drill badge sharing (per person, per farm).
-- Voluntary personal data: turning sharing off deletes the share row and cascades badge rows.

create table field_drill_shares (
    farm_id    uuid not null references farms(id),
    user_id    uuid not null references auth.users(id),
    shared_at  timestamptz not null default now(),
    primary key (farm_id, user_id)
);

create table field_drill_badges (
    farm_id           uuid not null,
    user_id           uuid not null,
    drill_id          text not null check (drill_id ~ '^[a-z0-9_]{1,40}$'),
    last_practised_at timestamptz not null,
    primary key (farm_id, user_id, drill_id),
    foreign key (farm_id, user_id)
        references field_drill_shares(farm_id, user_id) on delete cascade
);

alter table field_drill_shares enable row level security;
alter table field_drill_badges enable row level security;

create policy field_drill_shares_sel on field_drill_shares
    for select using (
        user_id = auth.uid()
        or auth_has_farm_role(farm_id, 'supervisor')
    );

create policy field_drill_badges_sel on field_drill_badges
    for select using (
        user_id = auth.uid()
        or auth_has_farm_role(farm_id, 'supervisor')
    );

revoke insert, update, delete on field_drill_shares, field_drill_badges from authenticated;
grant select on field_drill_shares, field_drill_badges to authenticated;

call public.apply_api_policies();
