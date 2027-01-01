-- Biosecurity gate and visitor log: a record of who came through a farm gate. Record keeping only; nothing here
-- opens a barrier or judges whether a visitor is safe. A check-in is never edited, and leaving is a second row.
create table if not exists biosecurity_gate_logs (
    id                  uuid primary key,   -- client-supplied for offline entry
    organization_id     uuid not null references organizations(id),
    farm_id             uuid not null references farms(id),
    gate_code           text check (gate_code is null or length(btrim(gate_code)) between 1 and 60),
    gate_name           text check (gate_name is null or length(btrim(gate_name)) between 1 and 120),
    visitor_category    text not null
        check (visitor_category in ('feed_truck', 'buyer', 'contractor', 'vet', 'visitor', 'other')),
    visitor_name        text check (visitor_name is null or length(btrim(visitor_name)) between 1 and 120),
    organization_name   text check (organization_name is null or length(btrim(organization_name)) between 1 and 160),
    vehicle_plate       text check (vehicle_plate is null or length(btrim(vehicle_plate)) between 1 and 20),
    wheel_dip_verified  boolean not null default false,
    disinfection_method text check (disinfection_method is null or length(disinfection_method) <= 120),
    notes               text check (notes is null or length(notes) <= 1000),
    prior_farm_visited  text check (prior_farm_visited is null or length(btrim(prior_farm_visited)) between 1 and 160),
    risk_focus          text[] check (risk_focus is null
        or (cardinality(risk_focus) > 0 and risk_focus <@ array['PMK', 'ASF', 'WSSV', 'GENERAL']::text[])),
    qr_payload_ref      text check (qr_payload_ref is null or length(qr_payload_ref) <= 1024),
    checked_in_at       timestamptz not null,
    recorded_by         uuid not null,
    source_client       text not null check (source_client in ('web', 'mobile')),
    created_at          timestamptz not null default now(),
    unique (id, farm_id),
    check (visitor_name is not null or vehicle_plate is not null)
);
create index if not exists ix_biosecurity_gate_logs_farm_time
    on biosecurity_gate_logs (farm_id, checked_in_at desc);
create index if not exists ix_biosecurity_gate_logs_farm_plate
    on biosecurity_gate_logs (farm_id, vehicle_plate);
create trigger trg_biosecurity_gate_logs_append_only
    before update or delete on biosecurity_gate_logs
    for each row execute function forbid_mutation();

create table if not exists biosecurity_gate_checkouts (
    id             uuid primary key default gen_random_uuid(),
    farm_id        uuid not null references farms(id),
    gate_log_id    uuid not null unique,
    checked_out_at timestamptz not null,
    notes          text check (notes is null or length(notes) <= 1000),
    recorded_by    uuid not null,
    source_client  text not null check (source_client in ('web', 'mobile')),
    created_at     timestamptz not null default now(),
    foreign key (gate_log_id, farm_id) references biosecurity_gate_logs (id, farm_id)
);
create index if not exists ix_biosecurity_gate_checkouts_farm on biosecurity_gate_checkouts (farm_id);
create trigger trg_biosecurity_gate_checkouts_append_only
    before update or delete on biosecurity_gate_checkouts
    for each row execute function forbid_mutation();

alter table biosecurity_gate_logs enable row level security;
alter table biosecurity_gate_checkouts enable row level security;

create policy biosecurity_gate_logs_sel on biosecurity_gate_logs for select
    using (auth_has_farm_role(farm_id, 'field_operator'));
-- The organization on a row must be the farm's own.
create policy biosecurity_gate_logs_api_ins on biosecurity_gate_logs for insert to bumi_api
    with check (auth_has_farm_role(farm_id, 'field_operator')
        and organization_id = (select f.organization_id from farms f where f.id = farm_id));
create policy biosecurity_gate_checkouts_sel on biosecurity_gate_checkouts for select
    using (auth_has_farm_role(farm_id, 'field_operator'));
create policy biosecurity_gate_checkouts_api_ins on biosecurity_gate_checkouts for insert to bumi_api
    with check (auth_has_farm_role(farm_id, 'field_operator'));

grant select on biosecurity_gate_logs, biosecurity_gate_checkouts to authenticated;
revoke insert, update, delete on biosecurity_gate_logs, biosecurity_gate_checkouts from authenticated;

call public.apply_api_policies();
