-- Bumi Agropastura - push notification tokens, preferences and outbox-backed deliveries.
-- push_tokens and notification_deliveries are backend-only (not readable by authenticated users).

create table push_tokens (
    token        text primary key,
    user_id      uuid not null references auth.users(id) on delete cascade,
    platform     text not null check (platform in ('android', 'ios')),
    locale       text not null check (locale in ('en', 'id')),
    last_seen_at timestamptz not null default now()
);
create index ix_push_tokens_user on push_tokens (user_id);

create table notification_prefs (
    user_id    uuid primary key references auth.users(id) on delete cascade,
    fire       boolean not null default true,
    updated_at timestamptz not null default now()
);

create table notification_deliveries (
    id              uuid primary key default gen_random_uuid(),
    event_id        uuid not null,
    farm_id         uuid not null references farms(id) on delete cascade,
    user_id         uuid not null,
    channel         text not null check (channel in ('push', 'whatsapp')),
    address         text not null,
    title           text not null,
    body            text not null,
    route           text not null,
    status          text not null default 'pending' check (status in ('pending', 'sent', 'failed', 'expired')),
    attempts        int not null default 0,
    next_attempt_at timestamptz not null default now(),
    expires_at      timestamptz not null,
    last_error      text,
    created_at      timestamptz not null default now(),
    unique (event_id, channel, address)
);
create index ix_notification_deliveries_due on notification_deliveries (next_attempt_at) where status = 'pending';

alter table push_tokens enable row level security;
revoke all on push_tokens from authenticated;

alter table notification_deliveries enable row level security;
revoke all on notification_deliveries from authenticated;

alter table notification_prefs enable row level security;
create policy notification_prefs_sel on notification_prefs for select
    using (user_id = auth.uid());
revoke insert, update, delete on notification_prefs from authenticated;
grant select on notification_prefs to authenticated;
