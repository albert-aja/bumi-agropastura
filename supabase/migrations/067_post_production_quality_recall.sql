-- =====================================================================
-- 067_post_production_quality_recall.sql
-- H4 Slice 13: Certificates of Analysis (CoA), forward/backward recall,
-- and bulk handoff to PT Surya Boga Nusantara.
-- Records and traceability only; no banking or payment disbursement.
-- =====================================================================

create table pp_coa_records (
    id             uuid primary key,
    farm_id        uuid not null references farms(id),
    coa_number     text not null check (length(btrim(coa_number)) between 1 and 60),
    trace_lot_id   uuid not null references trace_lots(id),
    lab_name       text not null check (length(btrim(lab_name)) between 1 and 160),
    tested_on      date not null,
    status         text not null check (status in ('pass', 'fail', 'pending')),
    moisture_pct   numeric(5,2) check (moisture_pct is null or moisture_pct between 0 and 100),
    impurities_pct numeric(5,2) check (impurities_pct is null or impurities_pct between 0 and 100),
    ffa_pct        numeric(5,2) check (ffa_pct is null or ffa_pct between 0 and 100),
    aflatoxin_ppb  numeric(8,2) check (aflatoxin_ppb is null or aflatoxin_ppb >= 0),
    extra_metrics  jsonb not null default '{}'::jsonb,
    notes          text check (notes is null or length(notes) <= 1000),
    recorded_by    uuid not null,
    created_at     timestamptz not null default now(),
    corrects_id    uuid references pp_coa_records(id),
    voided         boolean not null default false,
    unique (farm_id, coa_number)
);

create unique index if not exists ux_pp_coa_corrects
    on pp_coa_records (corrects_id) where corrects_id is not null;

create index if not exists ix_pp_coa_farm_lot
    on pp_coa_records (farm_id, trace_lot_id, tested_on desc);

create trigger trg_pp_coa_records_append_only
    before update or delete on pp_coa_records
    for each row execute function forbid_mutation();

create view current_pp_coa_records with (security_invoker = true) as
    select c.*
      from pp_coa_records c
     where not c.voided
       and not exists (select 1 from pp_coa_records r where r.corrects_id = c.id);

create table pp_bulk_handoffs (
    id               uuid primary key,
    farm_id          uuid not null references farms(id),
    handoff_code     text not null check (length(btrim(handoff_code)) between 1 and 40),
    recipient_name   text not null default 'PT Surya Boga Nusantara' check (length(btrim(recipient_name)) between 1 and 160),
    dispatched_on    date not null,
    vehicle_plate    text check (vehicle_plate is null or length(btrim(vehicle_plate)) <= 40),
    seal_number      text check (seal_number is null or length(btrim(seal_number)) <= 60),
    delivery_doc_ref text check (delivery_doc_ref is null or length(btrim(delivery_doc_ref)) <= 80),
    total_weight_kg  numeric(14,3) not null check (total_weight_kg > 0),
    coa_id           uuid references pp_coa_records(id),
    total_value_idr  numeric(16,2) check (total_value_idr is null or total_value_idr >= 0),
    currency         text not null default 'IDR',
    status           text not null default 'dispatched' check (status in ('dispatched', 'received', 'recalled')),
    notes            text check (notes is null or length(notes) <= 1000),
    recorded_by      uuid not null,
    created_at       timestamptz not null default now(),
    unique (farm_id, handoff_code),
    unique (id, farm_id)
);

create table pp_bulk_handoff_lots (
    id           uuid primary key default gen_random_uuid(),
    farm_id      uuid not null references farms(id),
    handoff_id   uuid not null,
    trace_lot_id uuid not null references trace_lots(id),
    quantity_kg  numeric(14,3) not null check (quantity_kg > 0),
    foreign key (handoff_id, farm_id) references pp_bulk_handoffs(id, farm_id)
);

create trigger trg_pp_bulk_handoff_lots_append_only
    before update or delete on pp_bulk_handoff_lots
    for each row execute function forbid_mutation();

-- RLS: read-only for authenticated role; all writes go through Java API
alter table pp_coa_records       enable row level security;
alter table pp_bulk_handoffs     enable row level security;
alter table pp_bulk_handoff_lots enable row level security;

create policy pp_coa_records_sel on pp_coa_records for select using (auth_has_farm_role(farm_id, 'field_operator'));
create policy pp_bulk_handoffs_sel on pp_bulk_handoffs for select using (auth_has_farm_role(farm_id, 'field_operator'));
create policy pp_bulk_handoff_lots_sel on pp_bulk_handoff_lots for select using (auth_has_farm_role(farm_id, 'field_operator'));

revoke insert, update, delete on pp_coa_records, pp_bulk_handoffs, pp_bulk_handoff_lots from authenticated;
grant select on pp_coa_records, current_pp_coa_records, pp_bulk_handoffs, pp_bulk_handoff_lots to authenticated;
