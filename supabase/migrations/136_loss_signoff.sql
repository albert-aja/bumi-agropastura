-- Photo and sign-off for costly losses: per-organization rules, the "not final" marks and the decisions on them.

-- =====================================================================
-- 1. rules: off until an owner or manager sets a limit and switches one on
-- =====================================================================
create table loss_rules (
    organization_id uuid not null references organizations(id),
    loss_type       text not null check (loss_type in (
        'cattle_death', 'pond_mortality', 'harvest_writeoff', 'cold_spoilage')),
    enabled         boolean not null default false,
    -- head (cattle, pond) or bunches (harvest)
    min_quantity    numeric(14,0) check (min_quantity > 0),
    -- kilograms (pond, cold room)
    min_kg          numeric(14,3) check (min_kg > 0),
    updated_at      timestamptz not null default now(),
    updated_by      uuid not null,
    primary key (organization_id, loss_type),
    constraint ck_loss_rules_units check (
        (min_quantity is null or loss_type <> 'cold_spoilage')
        and (min_kg is null or loss_type in ('pond_mortality', 'cold_spoilage'))),
    constraint ck_loss_rules_limit check (not enabled or num_nonnulls(min_quantity, min_kg) > 0)
);

-- =====================================================================
-- 2. reviews and decisions (append-only)
-- =====================================================================
create table loss_reviews (
    id          uuid primary key default gen_random_uuid(),
    farm_id     uuid not null references farms(id),
    loss_type   text not null check (loss_type in (
        'cattle_death', 'pond_mortality', 'harvest_writeoff', 'cold_spoilage')),
    -- the flagged entry, and the herd, cohort, zone or cold lot its day total is counted for
    record_id   uuid not null,
    subject_id  uuid not null,
    loss_day    date not null,
    quantity    numeric(14,3) check (quantity >= 0),
    kg          numeric(14,3) check (kg >= 0),
    recorded_by uuid not null,
    created_at  timestamptz not null default now(),
    unique (loss_type, record_id),
    unique (id, farm_id),
    constraint ck_loss_reviews_amount check (num_nonnulls(quantity, kg) > 0)
);
create index ix_loss_reviews_day on loss_reviews (farm_id, loss_type, subject_id, loss_day);
create trigger trg_loss_reviews_append_only
    before update or delete on loss_reviews
    for each row execute function forbid_mutation();

create table loss_decisions (
    id              uuid primary key default gen_random_uuid(),
    review_id       uuid not null unique,
    farm_id         uuid not null references farms(id),
    decision        text not null check (decision in ('approved', 'rejected')),
    note            text check (length(note) <= 2000),
    no_photo_reason text check (length(no_photo_reason) <= 2000),
    self_signed     boolean not null,
    -- the entry a rejection appended; null when nothing had to be appended
    reversal_id     uuid,
    decided_by      uuid not null,
    decided_at      timestamptz not null default now(),
    foreign key (review_id, farm_id) references loss_reviews(id, farm_id),
    constraint ck_loss_decisions_note check (decision <> 'rejected' or btrim(coalesce(note, '')) <> ''),
    constraint ck_loss_decisions_reversal check (reversal_id is null or decision = 'rejected')
);
create trigger trg_loss_decisions_append_only
    before update or delete on loss_decisions
    for each row execute function forbid_mutation();

-- =====================================================================
-- 3. entries a rejection needs
-- =====================================================================
-- A voided correction row cancels the death it corrects.
alter table aqua_cohort_events add column voided boolean not null default false;
alter table aqua_cohort_events add constraint ck_ace_voided
    check (not voided or (event_type = 'mortality' and corrects_event_id is not null));

-- 017 keeps a removed animal removed. The one way back: the death that removed it was rejected, and no other death of
-- this animal still stands.
create or replace function guard_lvs_animal() returns trigger language plpgsql as $$
begin
    if tg_op = 'DELETE' then
        raise exception 'animals cannot be deleted' using errcode = '55000';
    end if;
    if to_jsonb(new) - 'group_id' - 'status' is distinct from to_jsonb(old) - 'group_id' - 'status' then
        raise exception 'animal facts are immutable' using errcode = '55000';
    end if;
    if old.status = 'dead' and new.status = 'active' and new.group_id = old.group_id
       and (select bool_and(exists (select 1 from loss_reviews r join loss_decisions d on d.review_id = r.id
                                     where r.loss_type = 'cattle_death' and r.record_id = e.id
                                       and d.decision = 'rejected'))
              from livestock_events e where e.animal_id = old.id and e.event_type = 'mortality') then
        return new;
    end if;
    if old.status <> 'active' then
        raise exception 'animal is % and cannot change', old.status using errcode = '23514';
    end if;
    return new;
end $$;

alter table cold_lot_movements drop constraint cold_lot_movements_movement_type_check;
alter table cold_lot_movements add constraint cold_lot_movements_movement_type_check check (movement_type in (
    'PROCESS_OUT', 'CHILL_IN', 'SHRINK_ADJ', 'DISPATCH_OUT', 'RETURN_IN', 'REVERSAL', 'SPOILAGE_OUT'));

-- =====================================================================
-- 4. photos on loss records
-- =====================================================================
-- 'goods_receipt' belongs to procurement (132); it is listed here so that this later migration keeps it allowed.
alter table attachments drop constraint attachments_subject_type_check;
alter table attachments add constraint attachments_subject_type_check check (subject_type in (
    'work_order', 'field_report', 'fire_stop', 'mill_ticket', 'trip_paper', 'goods_receipt',
    'livestock_event', 'aqua_event', 'harvest_write_off', 'cold_movement'));

drop policy attachments_sel on attachments;
create policy attachments_sel on attachments for select
    using (auth_has_farm_role(farm_id,
               case when subject_type in ('mill_ticket', 'harvest_write_off') then 'supervisor' else 'field_operator' end)
           and (subject_type <> 'aqua_event' or auth_has_farm_scope(farm_id, 'aquaculture')));

-- =====================================================================
-- 5. read-only access; the backend writes
-- =====================================================================
alter table loss_rules enable row level security;
create policy loss_rules_sel on loss_rules for select
    using (auth_has_org_role(organization_id, 'field_operator'));
create policy loss_rules_api_ins on loss_rules for insert to bumi_api
    with check (auth_has_org_role(organization_id, 'manager'));
create policy loss_rules_api_upd on loss_rules for update to bumi_api
    using (auth_has_org_role(organization_id, 'manager'))
    with check (auth_has_org_role(organization_id, 'manager'));
create policy loss_rules_api_del on loss_rules for delete to bumi_api
    using (false);

-- Each loss type is read by the same people as the record it marks.
alter table loss_reviews enable row level security;
create policy loss_reviews_sel on loss_reviews for select
    using (auth_has_farm_role(farm_id,
               case when loss_type = 'harvest_writeoff' then 'supervisor' else 'field_operator' end)
           and (loss_type <> 'pond_mortality' or auth_has_farm_scope(farm_id, 'aquaculture')));

-- The API hides reviews by itself; the server must always see a rejection, or a rejected loss would count again.
create policy loss_reviews_api_sel on loss_reviews for select to bumi_api
    using (auth_has_farm_role(farm_id, 'field_operator'));

alter table loss_decisions enable row level security;
-- The subquery runs under the reviews policy, so a decision is seen exactly when its review is.
create policy loss_decisions_sel on loss_decisions for select
    using (exists (select 1 from loss_reviews r where r.id = review_id));
create policy loss_decisions_api_ins on loss_decisions for insert to bumi_api
    with check (auth_has_farm_role(farm_id, 'supervisor'));

grant select on loss_rules, loss_reviews, loss_decisions to authenticated;
revoke insert, update, delete on loss_rules, loss_reviews, loss_decisions from authenticated;

call public.apply_api_policies();
