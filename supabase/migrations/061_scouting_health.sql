-- =====================================================================
-- 061_scouting_health.sql
-- H2 Slice 5: Pest scouting records, vet visits, stock-lot links on
-- crop and livestock treatments, and audit evidence support (D8).
-- Advisory observations and records only — never diagnoses.
-- Cost fields are optional tracking only; missing costs remain NULL.
-- =====================================================================

-- 1. Append-only pest scouting records
create table pest_scouting_records (
    id              uuid primary key,
    farm_id         uuid not null references farms(id),
    block_id        uuid,
    zone_id         uuid,
    scouted_at      timestamptz not null,
    scouted_date    date not null,
    category        text not null check (category in ('pest', 'disease', 'weed', 'nutrient_sign', 'other')),
    agent_name      text not null check (length(btrim(agent_name)) between 1 and 160),
    severity        text not null check (severity in ('low', 'medium', 'high', 'critical')),
    affected_pct    numeric(5,2) check (affected_pct >= 0 and affected_pct <= 100),
    sample_count    int check (sample_count >= 0),
    observed_signs  text check (observed_signs is null or length(observed_signs) <= 2000),
    advisory_action text check (advisory_action is null or length(advisory_action) <= 1000),
    recorded_by     uuid not null,
    created_at      timestamptz not null default now(),
    corrects_id     uuid references pest_scouting_records(id),
    voided          boolean not null default false,
    check (block_id is not null or zone_id is not null),
    foreign key (block_id, farm_id) references blocks(id, farm_id),
    foreign key (zone_id, farm_id) references zones(id, farm_id)
);

create unique index if not exists ux_pest_scouting_corrects
    on pest_scouting_records (corrects_id) where corrects_id is not null;

create index if not exists ix_pest_scouting_farm_date
    on pest_scouting_records (farm_id, scouted_date desc);

create trigger trg_pest_scouting_append_only
    before update or delete on pest_scouting_records
    for each row execute function forbid_mutation();

create or replace view current_pest_scouting_records with (security_invoker = true) as
select s.*
  from pest_scouting_records s
 where not s.voided
   and not exists (select 1 from pest_scouting_records c where c.corrects_id = s.id);

-- 2. Append-only vet visits
create table vet_visits (
    id              uuid primary key,
    farm_id         uuid not null references farms(id),
    group_id        uuid,
    animal_id       uuid references lvs_animals(id),
    visit_date      date not null,
    observed_at     timestamptz not null,
    vet_name        text not null check (length(btrim(vet_name)) between 1 and 160),
    vet_license     text check (vet_license is null or length(btrim(vet_license)) <= 80),
    reason          text not null check (length(btrim(reason)) between 1 and 200),
    observed_signs  text check (observed_signs is null or length(observed_signs) <= 2000),
    advisory_note   text check (advisory_note is null or length(advisory_note) <= 2000),
    follow_up_date  date,
    visit_cost_idr  numeric(14,2) check (visit_cost_idr >= 0),
    currency        text not null default 'IDR',
    inv_lot_id      uuid references inv_lots(id),
    inv_ledger_id   uuid references inv_ledger(id),
    withdrawal_days int check (withdrawal_days >= 0 and withdrawal_days <= 3650),
    recorded_by     uuid not null,
    created_at      timestamptz not null default now(),
    corrects_id     uuid references vet_visits(id),
    voided          boolean not null default false,
    foreign key (group_id, farm_id) references animal_groups(id, farm_id)
);

create unique index if not exists ux_vet_visits_corrects
    on vet_visits (corrects_id) where corrects_id is not null;

create index if not exists ix_vet_visits_farm_date
    on vet_visits (farm_id, visit_date desc);

create trigger trg_vet_visits_append_only
    before update or delete on vet_visits
    for each row execute function forbid_mutation();

create or replace view current_vet_visits with (security_invoker = true) as
select v.*
  from vet_visits v
 where not v.voided
   and not exists (select 1 from vet_visits c where c.corrects_id = v.id);

-- 3. Treatment links to inventory stock lots
alter table crop_treatments
    add column if not exists inv_lot_id    uuid references inv_lots(id),
    add column if not exists inv_ledger_id uuid references inv_ledger(id),
    add column if not exists quantity_used numeric(14,4) check (quantity_used > 0),
    add column if not exists uom_code      text references uom_definitions(code);

alter table livestock_events
    add column if not exists inv_lot_id    uuid references inv_lots(id),
    add column if not exists inv_ledger_id uuid references inv_ledger(id);

-- 4. RLS: read-only for authenticated role; all writes go through Java API
alter table pest_scouting_records enable row level security;
alter table vet_visits            enable row level security;

create policy pest_scouting_sel on pest_scouting_records for select
    using (auth_has_farm_role(farm_id, 'field_operator'));
create policy vet_visits_sel on vet_visits for select
    using (auth_has_farm_role(farm_id, 'field_operator'));

revoke insert, update, delete on pest_scouting_records, vet_visits from authenticated;
grant select on pest_scouting_records, vet_visits,
    current_pest_scouting_records, current_vet_visits to authenticated;
