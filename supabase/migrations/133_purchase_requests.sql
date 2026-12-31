-- =====================================================================
-- 133_purchase_requests.sql
-- Procurement slice B: purchase requests and their approval. Suggestions
-- are computed on read and never stored.
-- =====================================================================

create table prc_purchase_requests (
    id              uuid primary key default gen_random_uuid(),
    organization_id uuid not null references organizations(id),
    farm_id         uuid not null references farms(id),
    status          text not null default 'draft'
                    check (status in ('draft', 'submitted', 'approved', 'rejected', 'cancelled')),
    note            text check (note is null or length(note) <= 1000),
    created_by      uuid not null,
    created_at      timestamptz not null default now(),
    decided_by      uuid,
    decided_at      timestamptz,
    decision_note   text check (decision_note is null or length(decision_note) <= 500),
    unique (id, farm_id)
);
create index ix_prc_purchase_requests_status on prc_purchase_requests (farm_id, status, created_at desc);

create table prc_purchase_request_lines (
    id              uuid primary key default gen_random_uuid(),
    organization_id uuid not null references organizations(id),
    farm_id         uuid not null references farms(id),
    request_id      uuid not null,
    inv_item_id     uuid not null references inv_items(id),
    quantity        numeric(14,4) not null check (quantity > 0),
    needed_by       date,
    source          text not null default 'manual' check (source in ('manual', 'low_stock', 'forecast')),
    unique (request_id, inv_item_id),
    unique (id, farm_id),
    foreign key (request_id, farm_id) references prc_purchase_requests(id, farm_id)
);
create index ix_prc_purchase_request_lines_request on prc_purchase_request_lines (farm_id, request_id);

alter table com_order_lines add column if not exists purchase_request_line_id uuid;
alter table com_order_lines add constraint fk_com_order_lines_request_line
    foreign key (purchase_request_line_id, farm_id) references prc_purchase_request_lines(id, farm_id);
create index if not exists ix_com_order_lines_request_line
    on com_order_lines (farm_id, purchase_request_line_id) where purchase_request_line_id is not null;

create function guard_prc_purchase_request() returns trigger language plpgsql as $$
begin
    if tg_op = 'DELETE' then
        raise exception 'purchase requests cannot be deleted' using errcode = '55000';
    end if;
    if old.status in ('rejected', 'cancelled') then
        raise exception 'a % purchase request cannot change', old.status using errcode = '55000';
    end if;
    return new;
end $$;
create trigger trg_prc_purchase_requests_guard before update or delete on prc_purchase_requests
    for each row execute function guard_prc_purchase_request();

create function guard_prc_purchase_request_line() returns trigger language plpgsql as $$
declare
    v_status text;
begin
    select status into v_status from prc_purchase_requests
     where id = case when tg_op = 'DELETE' then old.request_id else new.request_id end;
    if v_status <> 'draft' then
        raise exception 'lines of a % purchase request cannot change', v_status using errcode = '55000';
    end if;
    return case when tg_op = 'DELETE' then old else new end;
end $$;
create trigger trg_prc_purchase_request_lines_guard before insert or update or delete on prc_purchase_request_lines
    for each row execute function guard_prc_purchase_request_line();

alter table prc_purchase_requests enable row level security;
alter table prc_purchase_request_lines enable row level security;
create policy prc_purchase_requests_sel on prc_purchase_requests for select
    using (auth_has_farm_role(farm_id, 'supervisor'));
create policy prc_purchase_request_lines_sel on prc_purchase_request_lines for select
    using (auth_has_farm_role(farm_id, 'supervisor'));

call public.apply_api_policies();
