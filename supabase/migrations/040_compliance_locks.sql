-- Phase 4A: pre-harvest interval and retroactive withdrawal. Advisory and record gates only.

-- Spray and crop treatments. Dates are farm calendar days, computed by the backend.
create table crop_treatments (
    id                 uuid primary key default gen_random_uuid(),
    farm_id            uuid not null references farms(id),
    zone_id            uuid not null,
    applied_at         timestamptz not null,
    applied_date       date not null,
    product_name       text not null check (length(btrim(product_name)) between 1 and 200),
    inventory_item_id  uuid references inv_items(id),
    phi_days           int not null check (phi_days >= 0),
    phi_until_date     date not null check (phi_until_date >= applied_date),
    operator_id        uuid,
    notes              text,
    idempotency_key    text,
    created_at         timestamptz not null default now(),
    unique (id, farm_id),
    foreign key (zone_id, farm_id) references zones(id, farm_id)
);
create unique index ux_crop_treatments_idem on crop_treatments (farm_id, idempotency_key)
    where idempotency_key is not null;
create index ix_crop_treatments_zone on crop_treatments (zone_id, phi_until_date desc);

-- harvest_reports stays immutable: a harvest inside a PHI is marked by a row here.
create table compliance_conflicts (
    id                 uuid primary key default gen_random_uuid(),
    farm_id            uuid not null references farms(id),
    zone_id            uuid not null,
    harvest_report_id  uuid not null references harvest_reports(id),
    treatment_id       uuid not null,
    detected_on        text not null check (detected_on in ('harvest', 'treatment')),
    created_at         timestamptz not null default now(),
    unique (harvest_report_id, treatment_id),
    foreign key (treatment_id, farm_id) references crop_treatments(id, farm_id),
    foreign key (zone_id, farm_id) references zones(id, farm_id)
);
create index ix_compliance_conflicts_treatment on compliance_conflicts (treatment_id);

do $$
declare
    t text;
begin
    foreach t in array array['crop_treatments', 'compliance_conflicts'] loop
        execute format('create trigger trg_%s_append_only before update or delete on %I'
                       ' for each row execute function forbid_mutation()', t, t);
        execute format('alter table %I enable row level security', t);
        execute format('create policy %s_sel on %I for select'
                       ' using (auth_has_farm_role(farm_id, ''field_operator''))', t, t);
        execute format('grant select on %I to authenticated', t);
    end loop;
end $$;

-- A compliance alert is closed by a person who says why, never by a calculation.
create function guard_compliance_alert_close() returns trigger language plpgsql security definer
    set search_path = public as $$
begin
    if new.to_status = 'RESOLVED'
       and (new.actor_type <> 'user' or new.reason is null or btrim(new.reason) = '')
       and exists (select 1 from anomaly_alerts a where a.id = new.alert_id and a.code in
                   ('PHI_CONFLICT_ON_HARVEST', 'RETROACTIVE_PHI_CONFLICT', 'RETROACTIVE_WITHDRAWAL_CONFLICT')) then
        raise exception 'compliance alerts are closed by a person with a reason' using errcode = '23514';
    end if;
    return new;
end $$;
-- runs before trg_alert_transition (triggers fire in name order)
create trigger trg_alert_compliance_close before insert on alert_transitions
    for each row execute function guard_compliance_alert_close();
