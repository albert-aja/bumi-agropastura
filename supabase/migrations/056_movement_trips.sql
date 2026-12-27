-- 056_movement_trips.sql
-- Movement trips, papers, linked animal history across farms, and trip_paper attachments.

create table lvs_trips (
    id              uuid primary key,
    organization_id uuid not null references organizations(id),
    farm_id         uuid not null references farms(id),
    code            text not null check (length(btrim(code)) > 0),
    purpose         text not null check (purpose in ('sale', 'slaughter', 'own_farm', 'there_and_back')),
    route           text not null check (route in ('within_regency', 'between_regencies', 'between_provinces', 'between_islands')),
    species         text not null check (length(btrim(species)) > 0),
    dest_farm_id    uuid references farms(id),
    dest_name       text,
    dest_address    text,
    dest_regency    text,
    dest_province   text,
    vehicle_type    text,
    vehicle_plate   text,
    driver          text,
    planned_on      date,
    note            text,
    status          text not null default 'draft' check (status in ('draft', 'left', 'closed', 'cancelled')),
    left_on         date,
    left_by         uuid,
    left_warnings   jsonb,
    closed_on       date,
    closed_by       uuid,
    created_by      uuid not null,
    created_at      timestamptz not null default clock_timestamp(),
    check ((purpose = 'own_farm') = (dest_farm_id is not null)),
    check (dest_farm_id is null or dest_farm_id <> farm_id),
    check ((status in ('left', 'closed')) = (left_on is not null)),
    unique (farm_id, code),
    unique (id, farm_id)
);
create index ix_lvs_trips_farm on lvs_trips (farm_id, status, planned_on desc);
create index ix_lvs_trips_dest on lvs_trips (dest_farm_id, status) where dest_farm_id is not null;

create table lvs_trip_animals (
    trip_id        uuid not null,
    farm_id        uuid not null,
    animal_id      uuid not null,
    group_id       uuid not null,
    open           boolean not null default true,
    outcome        text check (outcome in ('came_back', 'arrived', 'died', 'missing')),
    outcome_reason text,
    new_animal_id  uuid references lvs_animals(id),
    primary key (trip_id, animal_id),
    foreign key (trip_id, farm_id) references lvs_trips(id, farm_id),
    foreign key (animal_id, farm_id) references lvs_animals(id, farm_id),
    foreign key (group_id, farm_id) references animal_groups(id, farm_id)
);
create unique index ux_lvs_trip_animals_open on lvs_trip_animals (animal_id) where open;
create index ix_lvs_trip_animals_trip on lvs_trip_animals (trip_id);

create table lvs_trip_heads (
    trip_id     uuid not null,
    farm_id     uuid not null,
    group_id    uuid not null,
    heads       int not null check (heads > 0),
    came_back   int not null default 0 check (came_back >= 0),
    arrived     int not null default 0 check (arrived >= 0),
    lost        int not null default 0 check (lost >= 0),
    lost_reason text,
    check (came_back + arrived + lost <= heads),
    primary key (trip_id, group_id),
    foreign key (trip_id, farm_id) references lvs_trips(id, farm_id),
    foreign key (group_id, farm_id) references animal_groups(id, farm_id)
);
create index ix_lvs_trip_heads_group on lvs_trip_heads (group_id);

create table lvs_trip_papers (
    id          uuid primary key,
    trip_id     uuid not null,
    farm_id     uuid not null,
    type        text not null check (type in ('vet_certificate', 'entry_letter', 'exit_letter', 'quarantine', 'health_letter', 'other')),
    name        text,
    number      text,
    issuer      text,
    issued_on   date,
    valid_until date,
    created_by  uuid not null,
    created_at  timestamptz not null default clock_timestamp(),
    check (type <> 'other' or (name is not null and length(btrim(name)) > 0)),
    check (type <> 'vet_certificate' or (
        issued_on is not null and valid_until is not null
        and valid_until >= issued_on and valid_until <= issued_on + 30
    )),
    check (issued_on is null or valid_until is null or valid_until >= issued_on),
    foreign key (trip_id, farm_id) references lvs_trips(id, farm_id)
);
create index ix_lvs_trip_papers_trip on lvs_trip_papers (trip_id);
create index ix_lvs_trip_papers_number on lvs_trip_papers (type, number) where number is not null;

-- Ledger link to the trip that caused the event.
alter table livestock_events add column trip_id uuid references lvs_trips(id);
create index ix_livestock_events_trip on livestock_events (trip_id) where trip_id is not null;

-- Linked animal history: returning or arriving animals get a new row pointing at the old one.
alter table lvs_animals add column previous_id uuid unique references lvs_animals(id);
alter table lvs_animals drop constraint lvs_animals_status_check;
alter table lvs_animals add constraint lvs_animals_status_check
    check (status in ('active', 'sold', 'dead', 'culled', 'moved'));
alter table lvs_animals drop constraint lvs_animals_farm_id_tag_key;
alter table lvs_animals drop constraint lvs_animals_organization_id_rfid_key;
create unique index ux_lvs_animals_active_tag on lvs_animals (farm_id, tag) where status = 'active';
create unique index ux_lvs_animals_active_rfid on lvs_animals (organization_id, rfid)
    where status = 'active' and rfid is not null;

-- An animal and all its earlier records across farms.
create function lvs_animal_line(start_id uuid) returns setof uuid language sql stable as $$
    with recursive line as (
        select id, previous_id from lvs_animals where id = start_id
        union all
        select a.id, a.previous_id from lvs_animals a join line l on a.id = l.previous_id
    )
    select id from line;
$$;

-- Allow photos of trip papers (preserving mill_ticket added in 041).
alter table attachments drop constraint attachments_subject_type_check;
alter table attachments add constraint attachments_subject_type_check check (subject_type in (
    'work_order', 'field_report', 'fire_stop', 'mill_ticket', 'trip_paper'
));

-- Guards: trips are never deleted; closed/cancelled are frozen; leaving stamps never change.
create function guard_lvs_trip() returns trigger language plpgsql as $$
begin
    if tg_op = 'DELETE' then
        raise exception 'movement trips cannot be deleted' using errcode = '55000';
    end if;
    if old.status in ('closed', 'cancelled') then
        raise exception 'trip is % and cannot change', old.status using errcode = '55000';
    end if;
    if old.left_on is not null and (
        new.left_on is distinct from old.left_on
        or new.left_by is distinct from old.left_by
        or new.left_warnings is distinct from old.left_warnings
    ) then
        raise exception 'trip departure facts are immutable' using errcode = '55000';
    end if;
    return new;
end $$;
create trigger trg_lvs_trips_guard before update or delete on lvs_trips
    for each row execute function guard_lvs_trip();

-- Animals, heads and papers can only be removed while the trip is a draft.
create function guard_lvs_trip_child_delete() returns trigger language plpgsql as $$
declare st text;
begin
    select status into st from lvs_trips where id = old.trip_id;
    if st is distinct from 'draft' then
        raise exception 'cannot remove rows from a trip in status %', st using errcode = '55000';
    end if;
    return old;
end $$;

create trigger trg_lvs_trip_animals_delete before delete on lvs_trip_animals
    for each row execute function guard_lvs_trip_child_delete();
create trigger trg_lvs_trip_heads_delete before delete on lvs_trip_heads
    for each row execute function guard_lvs_trip_child_delete();
create trigger trg_lvs_trip_papers_delete before delete on lvs_trip_papers
    for each row execute function guard_lvs_trip_child_delete();

-- Papers are immutable once added (delete allowed only while trip is a draft).
create trigger trg_lvs_trip_papers_update before update on lvs_trip_papers
    for each row execute function forbid_mutation();

-- RLS: field_operator on owning farm; trips, animals and heads also readable by destination farm.
alter table lvs_trips enable row level security;
create policy lvs_trips_sel on lvs_trips for select
    using (auth_has_farm_role(farm_id, 'field_operator')
        or (dest_farm_id is not null and auth_has_farm_role(dest_farm_id, 'field_operator')));
grant select on lvs_trips to authenticated;

alter table lvs_trip_animals enable row level security;
create policy lvs_trip_animals_sel on lvs_trip_animals for select
    using (auth_has_farm_role(farm_id, 'field_operator')
        or exists (select 1 from lvs_trips t
                   where t.id = trip_id and t.dest_farm_id is not null
                     and auth_has_farm_role(t.dest_farm_id, 'field_operator')));
grant select on lvs_trip_animals to authenticated;

alter table lvs_trip_heads enable row level security;
create policy lvs_trip_heads_sel on lvs_trip_heads for select
    using (auth_has_farm_role(farm_id, 'field_operator')
        or exists (select 1 from lvs_trips t
                   where t.id = trip_id and t.dest_farm_id is not null
                     and auth_has_farm_role(t.dest_farm_id, 'field_operator')));
grant select on lvs_trip_heads to authenticated;

alter table lvs_trip_papers enable row level security;
create policy lvs_trip_papers_sel on lvs_trip_papers for select
    using (auth_has_farm_role(farm_id, 'field_operator'));
grant select on lvs_trip_papers to authenticated;

