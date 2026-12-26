-- =====================================================================
-- 040_manure_and_biogas.sql
-- Manure per pen as traceable stock, biogas digesters and their gas / electricity log.
-- On-hand is never stored: it is sum(manure_movements.quantity). Writes go through the Java API.
-- =====================================================================

create table biogas_digesters (
    id uuid primary key default gen_random_uuid(),
    farm_id uuid not null references farms(id),
    code text not null check (length(btrim(code)) between 1 and 40),
    name text not null check (length(btrim(name)) between 1 and 120),
    volume_m3 numeric(10,2) check (volume_m3 > 0),
    retention_days int not null check (retention_days between 1 and 365),
    retired_on date,
    created_by uuid not null,
    created_at timestamptz not null default now(),
    unique (farm_id, code), unique (id, farm_id)
);

create table manure_lots (
    id uuid primary key,                                  -- client id
    farm_id uuid not null references farms(id),
    kind text not null check (kind in ('manure', 'digestate')),
    pen_id uuid, digester_id uuid,
    collected_on date not null,
    form text not null check (form in ('solid', 'liquid')),
    uom_code text not null references uom_definitions(code),
    quantity numeric(14,4) not null check (quantity > 0),
    basis text not null check (basis in ('measured', 'estimated')),
    n_pct numeric(7,4) check (n_pct between 0 and 100),
    p_pct numeric(7,4) check (p_pct between 0 and 100),
    k_pct numeric(7,4) check (k_pct between 0 and 100),
    held_at_collection boolean not null default false,
    released_at timestamptz, released_by uuid, release_reason text,
    voided_at timestamptz, voided_by uuid, void_reason text,
    trace_lot_id uuid not null unique references trace_lots(id),
    note text,
    recorded_by uuid not null,
    created_at timestamptz not null default now(),
    foreign key (pen_id, farm_id) references livestock_pens(id, farm_id),
    foreign key (digester_id, farm_id) references biogas_digesters(id, farm_id),
    unique (id, farm_id),
    constraint manure_lots_release_complete check (num_nonnulls(released_at, released_by, release_reason) in (0, 3)),
    constraint manure_lots_void_complete check (num_nonnulls(voided_at, voided_by, void_reason) in (0, 3)),
    check ((kind = 'manure' and pen_id is not null and digester_id is null)
        or (kind = 'digestate' and digester_id is not null and pen_id is null)),
    check ((form = 'solid' and uom_code = 'kg') or (form = 'liquid' and uom_code = 'L'))
);
create index ix_manure_lots_farm on manure_lots (farm_id, collected_on desc);

create table manure_movements (                           -- append-only; on hand = sum(quantity)
    id uuid primary key,
    farm_id uuid not null,
    lot_id uuid not null,
    kind text not null check (kind in ('collected', 'to_fertilizer', 'to_digester', 'discarded', 'voided')),
    quantity numeric(14,4) not null,
    moved_on date not null,
    reference_id uuid,                                    -- batch or digester
    reason text,
    recorded_by uuid not null,
    created_at timestamptz not null default clock_timestamp(),
    foreign key (lot_id, farm_id) references manure_lots(id, farm_id),
    check ((kind = 'collected' and quantity > 0) or (kind <> 'collected' and quantity < 0)),
    check (kind not in ('to_fertilizer', 'to_digester') or reference_id is not null),
    constraint manure_movements_reason_required
        check (kind not in ('discarded', 'voided') or (reason is not null and length(btrim(reason)) > 0))
);
create index ix_manure_movements_lot on manure_movements (lot_id);
create index ix_manure_movements_reference on manure_movements (reference_id, moved_on);

create table biogas_logs (
    id uuid primary key,                                  -- client id
    farm_id uuid not null,
    digester_id uuid not null,
    logged_on date not null,
    gas_m3 numeric(12,3) check (gas_m3 >= 0),
    electricity_kwh numeric(12,3) check (electricity_kwh >= 0),
    gas_use text check (gas_use in ('cooking', 'generator', 'heating', 'flared', 'other')),
    note text,
    voided_at timestamptz, voided_by uuid, void_reason text,
    recorded_by uuid not null,
    created_at timestamptz not null default now(),
    foreign key (digester_id, farm_id) references biogas_digesters(id, farm_id),
    check (num_nonnulls(gas_m3, electricity_kwh) > 0),
    constraint biogas_logs_void_complete check (num_nonnulls(voided_at, voided_by, void_reason) in (0, 3))
);
create index ix_biogas_logs_digester on biogas_logs (digester_id, logged_on);

create trigger trg_manure_movements_append_only before update or delete on manure_movements
    for each row execute function forbid_mutation();

-- A lot may be released once and voided once; nothing else changes.
create function guard_manure_lot() returns trigger language plpgsql as $$
begin
    if tg_op = 'DELETE' then
        raise exception '% rows cannot be deleted', tg_table_name using errcode = '55000';
    end if;
    if to_jsonb(new) - '{released_at,released_by,release_reason,voided_at,voided_by,void_reason}'::text[]
           is distinct from
       to_jsonb(old) - '{released_at,released_by,release_reason,voided_at,voided_by,void_reason}'::text[]
       or (old.released_at is not null and (new.released_at, new.released_by, new.release_reason)
           is distinct from (old.released_at, old.released_by, old.release_reason))
       or (old.voided_at is not null and (new.voided_at, new.voided_by, new.void_reason)
           is distinct from (old.voided_at, old.voided_by, old.void_reason)) then
        raise exception '% facts are immutable', tg_table_name using errcode = '55000';
    end if;
    return new;
end $$;
create trigger trg_manure_lots_guard before update or delete on manure_lots
    for each row execute function guard_manure_lot();

-- A gas entry may be voided once.
create function guard_biogas_log() returns trigger language plpgsql as $$
begin
    if tg_op = 'DELETE' then
        raise exception '% rows cannot be deleted', tg_table_name using errcode = '55000';
    end if;
    if old.voided_at is not null
       or to_jsonb(new) - '{voided_at,voided_by,void_reason}'::text[]
           is distinct from to_jsonb(old) - '{voided_at,voided_by,void_reason}'::text[] then
        raise exception '% facts are immutable', tg_table_name using errcode = '55000';
    end if;
    return new;
end $$;
create trigger trg_biogas_logs_guard before update or delete on biogas_logs
    for each row execute function guard_biogas_log();

-- A digester may be retired once.
create function guard_biogas_digester() returns trigger language plpgsql as $$
begin
    if tg_op = 'DELETE' then
        raise exception '% rows cannot be deleted', tg_table_name using errcode = '55000';
    end if;
    if old.retired_on is not null or to_jsonb(new) - 'retired_on' is distinct from to_jsonb(old) - 'retired_on' then
        raise exception '% facts are immutable', tg_table_name using errcode = '55000';
    end if;
    return new;
end $$;
create trigger trg_biogas_digesters_guard before update or delete on biogas_digesters
    for each row execute function guard_biogas_digester();

do $$
declare t text;
begin
    foreach t in array array['biogas_digesters', 'manure_lots', 'manure_movements', 'biogas_logs'] loop
        execute format('alter table %I enable row level security', t);
        execute format('create policy %I on %I for select using (auth_has_farm_role(farm_id, ''field_operator''))',
                       t || '_sel', t);
        execute format('grant select on %I to authenticated', t);
    end loop;
end $$;
