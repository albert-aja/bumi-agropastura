-- =====================================================================
-- 011_fertilizer_dual_track.sql
-- Homemade fertilizer: (1) internal circular loop (block NPK credits + cost),
-- (2) optional B2B/retail surplus (module commerce_b2b).
-- Stock is an append-only movement ledger; on hand = sum(movements).
-- All writes go through the Java API; RLS grants read only.
-- =====================================================================

create table fertilizer_batches (
    id              uuid primary key default gen_random_uuid(),
    organization_id uuid not null references organizations(id),
    farm_id         uuid not null references farms(id),
    batch_code      text not null check (length(btrim(batch_code)) between 1 and 80),
    form            text not null check (form in ('solid', 'liquid')),
    uom_code        text not null references uom_definitions(code) check (uom_code in ('kg', 'L')),
    started_on      date not null,
    input_quantity  numeric(14,4) not null check (input_quantity > 0),
    output_quantity numeric(14,4) not null check (output_quantity > 0),
    yield_pct       numeric(9,4) generated always as (output_quantity * 100 / input_quantity) stored,
    -- internal ESTIMATES only; lab-verified values live on fertilizer_qa_logs
    est_n_pct       numeric(7,4) not null default 0 check (est_n_pct between 0 and 100),
    est_p_pct       numeric(7,4) not null default 0 check (est_p_pct between 0 and 100),
    est_k_pct       numeric(7,4) not null default 0 check (est_k_pct between 0 and 100),
    input_cost      numeric(16,4) not null check (input_cost >= 0),
    labor_cost      numeric(16,4) not null default 0 check (labor_cost >= 0),
    freight_cost    numeric(16,4) not null default 0 check (freight_cost >= 0),
    unit_cost       numeric(14,4) not null check (unit_cost >= 0),
    currency        text not null default 'IDR',
    disposition     text not null default 'CURING'
                    check (disposition in ('CURING', 'QA_HOLD', 'INTERNAL_READY', 'SELLABLE', 'DEPLETED')),
    trace_lot_id    uuid not null references trace_lots(id),
    created_by      uuid not null,
    created_at      timestamptz not null default now(),
    unique (farm_id, batch_code)
);

-- Only disposition and unit_cost (curing shrinkage) may change; disposition follows the state machine.
create function guard_fertilizer_batch() returns trigger language plpgsql as $$
begin
    if tg_op = 'DELETE' then
        raise exception 'fertilizer batches cannot be deleted' using errcode = '55000';
    end if;
    -- yield_pct is generated, so it is not yet set on NEW in a before trigger
    if to_jsonb(new) - 'disposition' - 'unit_cost' - 'yield_pct'
       is distinct from to_jsonb(old) - 'disposition' - 'unit_cost' - 'yield_pct' then
        raise exception 'fertilizer batch facts are immutable' using errcode = '55000';
    end if;
    if new.disposition <> old.disposition and not (
           (old.disposition = 'CURING'         and new.disposition in ('QA_HOLD', 'INTERNAL_READY', 'SELLABLE'))
        or (old.disposition = 'QA_HOLD'        and new.disposition in ('CURING', 'INTERNAL_READY', 'SELLABLE'))
        or (old.disposition = 'INTERNAL_READY' and new.disposition in ('QA_HOLD', 'SELLABLE', 'DEPLETED'))
        or (old.disposition = 'SELLABLE'       and new.disposition in ('QA_HOLD', 'INTERNAL_READY', 'DEPLETED'))
    ) then
        raise exception 'illegal disposition change % -> %', old.disposition, new.disposition using errcode = '23514';
    end if;
    return new;
end $$;
create trigger trg_fertilizer_batches_guard before update or delete on fertilizer_batches
    for each row execute function guard_fertilizer_batch();

create table fertilizer_bom_lines (
    id                  uuid primary key default gen_random_uuid(),
    batch_id            uuid not null references fertilizer_batches(id),
    farm_id             uuid not null references farms(id),
    source_kind         text not null check (source_kind in ('internal_manure', 'internal_residue', 'purchased_booster')),
    item_label          text not null check (length(btrim(item_label)) > 0),
    source_trace_lot_id uuid references trace_lots(id),
    quantity            numeric(14,4) not null check (quantity > 0),
    unit_cost           numeric(14,4) not null default 0 check (unit_cost >= 0),
    n_pct               numeric(7,4) not null default 0 check (n_pct between 0 and 100),
    p_pct               numeric(7,4) not null default 0 check (p_pct between 0 and 100),
    k_pct               numeric(7,4) not null default 0 check (k_pct between 0 and 100)
);
create index ix_fert_bom_batch on fertilizer_bom_lines (batch_id);

create table fertilizer_qa_logs (
    id                  uuid primary key default gen_random_uuid(),
    batch_id            uuid not null references fertilizer_batches(id),
    farm_id             uuid not null references farms(id),
    logged_on           date not null,
    curing_days         int not null check (curing_days >= 0),
    temperature_c       numeric(6,2),
    moisture_pct        numeric(6,2) check (moisture_pct between 0 and 100),
    cn_ratio            numeric(6,2) check (cn_ratio > 0),
    lab_certificate_ref text,
    lab_n_pct           numeric(7,4) check (lab_n_pct between 0 and 100),
    lab_p_pct           numeric(7,4) check (lab_p_pct between 0 and 100),
    lab_k_pct           numeric(7,4) check (lab_k_pct between 0 and 100),
    expires_on          date,
    logged_by           uuid not null,
    -- clock_timestamp: "latest log" must stay ordered inside one transaction
    created_at          timestamptz not null default clock_timestamp()
);
create index ix_fert_qa_batch on fertilizer_qa_logs (batch_id, created_at desc);

create table fertilizer_lot_transitions (
    id               uuid primary key default gen_random_uuid(),
    batch_id         uuid not null references fertilizer_batches(id),
    farm_id          uuid not null references farms(id),
    from_disposition text,
    to_disposition   text not null,
    reason           text,
    qa_log_id        uuid references fertilizer_qa_logs(id),
    changed_by       uuid not null,
    changed_at       timestamptz not null default clock_timestamp()
);
create index ix_fert_transitions_batch on fertilizer_lot_transitions (batch_id, changed_at);

create table fertilizer_skus (
    id              uuid primary key default gen_random_uuid(),
    organization_id uuid not null references organizations(id),
    code            text not null check (length(btrim(code)) between 1 and 60),
    name            text not null,
    pack_type       text not null check (pack_type in ('bulk', 'tote', 'bag')),
    net_quantity    numeric(14,4) not null check (net_quantity > 0),
    uom_code        text not null references uom_definitions(code) check (uom_code in ('kg', 'L')),
    loss_pct        numeric(5,2) not null default 0 check (loss_pct >= 0 and loss_pct < 100),
    created_by      uuid not null,
    created_at      timestamptz not null default now(),
    unique (organization_id, code)
);

create table fertilizer_packaging_boms (
    id                uuid primary key default gen_random_uuid(),
    sku_id            uuid not null references fertilizer_skus(id),
    organization_id   uuid not null references organizations(id),
    kind              text not null check (kind in ('packaging_material', 'labor')),
    label             text not null,
    quantity_per_pack numeric(14,4) not null check (quantity_per_pack > 0),
    unit_cost         numeric(14,4) not null check (unit_cost >= 0)
);
create index ix_fert_pack_bom_sku on fertilizer_packaging_boms (sku_id);

create table fertilizer_packing_runs (
    id                 uuid primary key default gen_random_uuid(),
    batch_id           uuid not null references fertilizer_batches(id),
    farm_id            uuid not null references farms(id),
    sku_id             uuid not null references fertilizer_skus(id),
    packs              int not null check (packs > 0),
    bulk_consumed      numeric(14,4) not null check (bulk_consumed > 0),
    loss_quantity      numeric(14,4) not null check (loss_quantity >= 0),
    unit_cost_per_pack numeric(14,4) not null check (unit_cost_per_pack >= 0),
    packed_by          uuid not null,
    packed_at          timestamptz not null default now()
);
create index ix_fert_packing_batch on fertilizer_packing_runs (batch_id, sku_id);

create table fertilizer_reservations (
    id                 uuid primary key default gen_random_uuid(),
    organization_id    uuid not null references organizations(id),
    farm_id            uuid not null references farms(id),
    batch_id           uuid not null references fertilizer_batches(id),
    type               text not null check (type in ('internal_block', 'b2b', 'retail')),
    block_id           uuid references blocks(id),
    customer_ref       text,
    sku_id             uuid references fertilizer_skus(id),
    packs              int check (packs > 0),
    quantity           numeric(14,4) check (quantity > 0),
    fulfilled_quantity numeric(14,4) not null default 0 check (fulfilled_quantity >= 0),
    freight_cost       numeric(16,4) not null default 0 check (freight_cost >= 0),
    needed_by          date,
    status             text not null default 'active' check (status in ('active', 'fulfilled', 'released')),
    created_by         uuid not null,
    created_at         timestamptz not null default now(),
    updated_at         timestamptz not null default now(),
    -- either bulk (quantity) or packed (sku + packs)
    constraint ck_fert_res_unit check ((sku_id is null) = (packs is null) and (sku_id is null) = (quantity is not null)),
    constraint ck_fert_res_owner check (
        (type = 'internal_block' and block_id is not null and sku_id is null)
        or (type <> 'internal_block' and block_id is null and customer_ref is not null))
);
create index ix_fert_res_batch on fertilizer_reservations (batch_id, status);

create table fertilizer_stock_movements (
    id             uuid primary key default gen_random_uuid(),
    batch_id       uuid not null references fertilizer_batches(id),
    farm_id        uuid not null references farms(id),
    sku_id         uuid references fertilizer_skus(id),
    movement_type  text not null check (movement_type in (
        'produced', 'curing_loss', 'packed_out', 'packed_in', 'internal_transfer')),
    quantity       numeric(14,4) not null default 0,   -- bulk, signed, batch uom
    packs          int not null default 0,             -- signed, only with sku_id
    reference_id   uuid,
    recorded_by    uuid not null,
    created_at     timestamptz not null default now(),
    constraint ck_fert_move check ((sku_id is null and packs = 0) or (sku_id is not null and quantity = 0))
);
create index ix_fert_moves_batch on fertilizer_stock_movements (batch_id, sku_id);

-- Estimated nutrient credit to a block, read by soil NPK balance. Never lab values.
create table fertilizer_nutrient_credits (
    id                   uuid primary key default gen_random_uuid(),
    farm_id              uuid not null references farms(id),
    block_id             uuid not null references blocks(id),
    batch_id             uuid not null references fertilizer_batches(id),
    internal_transfer_id uuid not null unique references internal_transfers(id),
    credit_date          date not null,
    n_kg                 numeric(14,4) not null check (n_kg >= 0),
    p_kg                 numeric(14,4) not null check (p_kg >= 0),
    k_kg                 numeric(14,4) not null check (k_kg >= 0),
    basis                text not null default 'ESTIMATED' check (basis = 'ESTIMATED'),
    created_at           timestamptz not null default now()
);
create index ix_fert_credits_block on fertilizer_nutrient_credits (farm_id, block_id, credit_date);

do $$
declare t text;
begin
    foreach t in array array['fertilizer_bom_lines', 'fertilizer_qa_logs', 'fertilizer_lot_transitions',
                             'fertilizer_skus', 'fertilizer_packaging_boms', 'fertilizer_packing_runs',
                             'fertilizer_stock_movements', 'fertilizer_nutrient_credits']
    loop
        execute format('create trigger trg_%s_append_only before update or delete on %I'
                       || ' for each row execute function forbid_mutation()', t, t);
    end loop;

    foreach t in array array['fertilizer_batches', 'fertilizer_bom_lines', 'fertilizer_qa_logs',
                             'fertilizer_lot_transitions', 'fertilizer_nutrient_credits']
    loop
        execute format('alter table %I enable row level security', t);
        execute format('create policy %I on %I for select using (auth_has_farm_role(farm_id, ''field_operator''))',
                       t || '_sel', t);
        execute format('grant select on %I to authenticated', t);
    end loop;
end $$;

alter table fertilizer_skus            enable row level security;
alter table fertilizer_packaging_boms  enable row level security;
alter table fertilizer_packing_runs    enable row level security;
alter table fertilizer_reservations    enable row level security;
alter table fertilizer_stock_movements enable row level security;

create policy fertilizer_skus_sel on fertilizer_skus for select
    using (auth_has_org_role(organization_id, 'field_operator'));
create policy fertilizer_pack_bom_sel on fertilizer_packaging_boms for select
    using (auth_has_org_role(organization_id, 'field_operator'));
create policy fertilizer_packing_sel on fertilizer_packing_runs for select
    using (auth_has_farm_role(farm_id, 'field_operator'));
create policy fertilizer_moves_sel on fertilizer_stock_movements for select
    using (auth_has_farm_role(farm_id, 'field_operator'));
-- customer holds need the commerce domain scope
create policy fertilizer_res_sel on fertilizer_reservations for select
    using (auth_has_farm_role(farm_id, 'field_operator')
           and (type = 'internal_block' or auth_has_farm_scope(farm_id, 'commerce')));

grant select on fertilizer_skus, fertilizer_packaging_boms, fertilizer_packing_runs,
    fertilizer_reservations, fertilizer_stock_movements to authenticated;
