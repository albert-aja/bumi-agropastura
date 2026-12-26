create table setup_codes (
    id              uuid primary key default gen_random_uuid(),
    code_hash       text not null unique,
    note            text,
    created_at      timestamptz not null default now(),
    expires_at      timestamptz not null,
    used_at         timestamptz,
    used_by         uuid references auth.users(id),
    organization_id uuid references organizations(id),
    check ((used_at is null) = (used_by is null)),
    check ((used_at is null) = (organization_id is null))
);

-- backend only: no policy on purpose
alter table setup_codes enable row level security;
