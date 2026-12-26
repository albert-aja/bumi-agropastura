-- =====================================================================
-- 058_crews_attendance.sql
-- H2 Slice 2: Crews, contractors, daily attendance, piece-rate output,
-- versioned piece rates, and payroll earnings export (D5).
-- Records and earnings only; no payment or banking disbursement.
-- =====================================================================

-- Idempotently ensure count UOMs exist even if 057 has not merged yet.
insert into uom_definitions (code, name, dimension, base_uom_code, to_base_factor) values
    ('bunch', 'Bunch', 'count', 'bunch', 1),
    ('crate', 'Crate', 'count', 'crate', 1),
    ('piece', 'Piece', 'count', 'piece', 1)
on conflict (code) do nothing;

create table crews (
    id           uuid primary key default gen_random_uuid(),
    farm_id      uuid not null references farms(id),
    code         text not null check (length(btrim(code)) between 1 and 40),
    name         text not null check (length(btrim(name)) between 1 and 120),
    foreman_name text check (foreman_name is null or length(btrim(foreman_name)) <= 120),
    active       boolean not null default true,
    created_by   uuid,
    created_at   timestamptz not null default now(),
    unique (farm_id, code),
    unique (id, farm_id)
);

create table crew_workers (
    id                 uuid primary key default gen_random_uuid(),
    farm_id            uuid not null references farms(id),
    crew_id            uuid,
    code               text not null check (length(btrim(code)) between 1 and 40),
    name               text not null check (length(btrim(name)) between 1 and 120),
    worker_kind        text not null check (worker_kind in ('employee', 'contractor')),
    contractor_company text check (contractor_company is null or length(btrim(contractor_company)) <= 120),
    user_id            uuid references auth.users(id),
    pay_basis          text not null default 'daily' check (pay_basis in ('daily', 'piece', 'mixed')),
    daily_rate_idr     numeric(14,2) check (daily_rate_idr >= 0),
    currency           text not null default 'IDR',
    active             boolean not null default true,
    created_by         uuid,
    created_at         timestamptz not null default now(),
    unique (farm_id, code),
    unique (id, farm_id),
    foreign key (crew_id, farm_id) references crews(id, farm_id)
);

create table crew_piece_rates (
    id             uuid primary key default gen_random_uuid(),
    farm_id        uuid not null references farms(id),
    crew_id        uuid,
    task_code      text not null check (length(btrim(task_code)) between 1 and 60),
    uom_code       text not null references uom_definitions(code),
    rate_per_unit  numeric(14,2) not null check (rate_per_unit >= 0),
    currency       text not null default 'IDR',
    effective_from date not null,
    note           text check (note is null or length(note) <= 500),
    created_by     uuid,
    created_at     timestamptz not null default now(),
    foreign key (crew_id, farm_id) references crews(id, farm_id)
);

create unique index ux_crew_piece_rates_key
    on crew_piece_rates (farm_id, coalesce(crew_id, '00000000-0000-0000-0000-000000000000'::uuid),
                         task_code, uom_code, effective_from);

create trigger trg_crew_piece_rates_append_only
    before update or delete on crew_piece_rates
    for each row execute function forbid_mutation();

create table crew_attendance (
    id           uuid primary key,
    farm_id      uuid not null references farms(id),
    worker_id    uuid not null,
    crew_id      uuid,
    work_date    date not null,
    status       text not null check (status in ('present', 'half_day', 'absent', 'leave')),
    hours_worked numeric(5,2) check (hours_worked >= 0 and hours_worked <= 24),
    block_id     uuid,
    zone_id      uuid,
    note         text check (note is null or length(note) <= 1000),
    recorded_by  uuid not null,
    created_at   timestamptz not null default now(),
    corrects_id  uuid references crew_attendance(id),
    voided       boolean not null default false,
    foreign key (worker_id, farm_id) references crew_workers(id, farm_id),
    foreign key (crew_id, farm_id) references crews(id, farm_id),
    foreign key (block_id, farm_id) references blocks(id, farm_id),
    foreign key (zone_id, farm_id) references zones(id, farm_id)
);

create unique index ux_crew_attendance_corrects
    on crew_attendance (corrects_id) where corrects_id is not null;
create index ix_crew_attendance_farm_date
    on crew_attendance (farm_id, work_date desc, worker_id);

create trigger trg_crew_attendance_append_only
    before update or delete on crew_attendance
    for each row execute function forbid_mutation();

create view current_crew_attendance with (security_invoker = true) as
    select a.*
      from crew_attendance a
     where not a.voided
       and not exists (select 1 from crew_attendance c where c.corrects_id = a.id);

create table crew_piece_entries (
    id            uuid primary key,
    farm_id       uuid not null references farms(id),
    worker_id     uuid not null,
    crew_id       uuid,
    work_date     date not null,
    task_code     text not null check (length(btrim(task_code)) between 1 and 60),
    quantity      numeric(14,3) not null check (quantity >= 0),
    uom_code      text not null references uom_definitions(code),
    block_id      uuid,
    zone_id       uuid,
    work_order_id uuid references work_orders(id),
    note          text check (note is null or length(note) <= 1000),
    recorded_by   uuid not null,
    created_at    timestamptz not null default now(),
    corrects_id   uuid references crew_piece_entries(id),
    voided        boolean not null default false,
    foreign key (worker_id, farm_id) references crew_workers(id, farm_id),
    foreign key (crew_id, farm_id) references crews(id, farm_id),
    foreign key (block_id, farm_id) references blocks(id, farm_id),
    foreign key (zone_id, farm_id) references zones(id, farm_id)
);

create unique index ux_crew_piece_entries_corrects
    on crew_piece_entries (corrects_id) where corrects_id is not null;
create index ix_crew_piece_entries_farm_date
    on crew_piece_entries (farm_id, work_date desc, worker_id);

create trigger trg_crew_piece_entries_append_only
    before update or delete on crew_piece_entries
    for each row execute function forbid_mutation();

create view current_crew_piece_entries with (security_invoker = true) as
    select e.*
      from crew_piece_entries e
     where not e.voided
       and not exists (select 1 from crew_piece_entries c where c.corrects_id = e.id);

-- RLS: read-only for authenticated role; all writes go through Java API.
alter table crews              enable row level security;
alter table crew_workers       enable row level security;
alter table crew_piece_rates   enable row level security;
alter table crew_attendance    enable row level security;
alter table crew_piece_entries enable row level security;

create policy crews_sel on crews for select using (auth_has_farm_role(farm_id, 'supervisor'));
create policy crew_workers_sel on crew_workers for select using (auth_has_farm_role(farm_id, 'supervisor'));
create policy crew_piece_rates_sel on crew_piece_rates for select using (auth_has_farm_role(farm_id, 'manager'));
create policy crew_attendance_sel on crew_attendance for select using (auth_has_farm_role(farm_id, 'supervisor'));
create policy crew_piece_entries_sel on crew_piece_entries for select using (auth_has_farm_role(farm_id, 'supervisor'));

revoke insert, update, delete on crews, crew_workers, crew_piece_rates, crew_attendance, crew_piece_entries from authenticated;
grant select on crews, crew_workers, crew_piece_rates, crew_attendance, crew_piece_entries,
    current_crew_attendance, current_crew_piece_entries to authenticated;
