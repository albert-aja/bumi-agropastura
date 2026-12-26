-- 050_vaccination.sql
-- PMK and LSD shots: schedules, one detail per vaccination ledger event, named animals, postponements.

-- A saved schedule version never changes; the newest one started applies.
create table lvs_vaccine_schedules (
    id                 uuid primary key default gen_random_uuid(),
    farm_id            uuid not null references farms(id),
    disease            text not null check (disease in ('PMK', 'LSD')),
    active             boolean not null,
    species            text[] not null,
    first_age_days     int not null check (first_age_days >= 0),
    first_age_dam_days int not null check (first_age_dam_days >= 0),
    dose2_gap_days     int check (dose2_gap_days > 0),
    repeat_days        int not null check (repeat_days > 0),
    withdrawal_days    int check (withdrawal_days >= 0),
    vet_name           text not null check (length(btrim(vet_name)) > 0),
    confirmed_on       date not null,
    valid_from         date not null,
    created_by         uuid not null,
    created_at         timestamptz not null default clock_timestamp()
);
create index ix_lvs_vaccine_schedules_farm on lvs_vaccine_schedules (farm_id, disease, valid_from desc);

create table lvs_vaccinations (
    id                 uuid primary key default gen_random_uuid(),
    event_id           uuid not null references livestock_events(id),
    farm_id            uuid not null references farms(id),
    group_id           uuid not null,
    disease            text not null check (disease in ('PMK', 'LSD')),
    dose               text not null check (dose in ('first', 'second', 'repeat')),
    vaccine            text not null check (length(btrim(vaccine)) > 0),
    batch_no           text,
    vaccine_expires_on date,
    given_on           date not null,
    given_by           text,
    elsewhere          boolean not null,
    untagged_heads     int not null check (untagged_heads >= 0),
    untagged_total     int not null,
    created_by         uuid not null,
    created_at         timestamptz not null default clock_timestamp(),
    voided_at          timestamptz,
    voided_by          uuid,
    void_reason        text check (length(btrim(void_reason)) > 0),
    check (untagged_total >= untagged_heads),
    check (num_nulls(voided_at, voided_by, void_reason) in (0, 3)),
    foreign key (group_id, farm_id) references animal_groups(id, farm_id)
);
create unique index ux_lvs_vaccinations_event on lvs_vaccinations (event_id) where voided_at is null;
create index ix_lvs_vaccinations_group on lvs_vaccinations (farm_id, group_id, disease, given_on);

create table lvs_vaccination_animals (
    vaccination_id uuid not null references lvs_vaccinations(id),
    animal_id      uuid not null references lvs_animals(id),
    from_untagged  boolean not null,
    primary key (vaccination_id, animal_id)
);
create index ix_lvs_vaccination_animals_animal on lvs_vaccination_animals (animal_id);

create table lvs_vaccine_postponements (
    id         uuid primary key default gen_random_uuid(),
    farm_id    uuid not null references farms(id),
    disease    text not null check (disease in ('PMK', 'LSD')),
    group_id   uuid,
    animal_id  uuid,
    until_on   date not null,
    reason     text not null check (length(btrim(reason)) > 0),
    created_by uuid not null,
    created_at timestamptz not null default clock_timestamp(),
    check (num_nonnulls(group_id, animal_id) = 1),
    foreign key (group_id, farm_id) references animal_groups(id, farm_id),
    foreign key (animal_id, farm_id) references lvs_animals(id, farm_id)
);
create index ix_lvs_vaccine_postponements_farm on lvs_vaccine_postponements (farm_id, disease, until_on);

-- A shot detail is voided once; nothing else changes.
create function guard_lvs_vaccination() returns trigger language plpgsql as $$
begin
    if tg_op = 'DELETE' then
        raise exception 'vaccination records cannot be deleted' using errcode = '55000';
    end if;
    if old.voided_at is not null
       or to_jsonb(new) - 'voided_at' - 'voided_by' - 'void_reason'
          is distinct from to_jsonb(old) - 'voided_at' - 'voided_by' - 'void_reason' then
        raise exception 'vaccination facts are immutable' using errcode = '55000';
    end if;
    return new;
end $$;
create trigger trg_lvs_vaccinations_guard before update or delete on lvs_vaccinations
    for each row execute function guard_lvs_vaccination();

do $$
declare t text;
begin
    foreach t in array array['lvs_vaccine_schedules', 'lvs_vaccination_animals', 'lvs_vaccine_postponements'] loop
        execute format('create trigger trg_%s_append_only before update or delete on %I'
                       || ' for each row execute function forbid_mutation()', t, t);
    end loop;
    foreach t in array array['lvs_vaccine_schedules', 'lvs_vaccinations', 'lvs_vaccine_postponements'] loop
        execute format('alter table %I enable row level security', t);
        execute format('create policy %I on %I for select using (auth_has_farm_role(farm_id, ''field_operator''))',
                       t || '_sel', t);
        execute format('grant select on %I to authenticated', t);
    end loop;
end $$;

-- Named animals have no farm of their own; they follow their shot.
alter table lvs_vaccination_animals enable row level security;
create policy lvs_vaccination_animals_sel on lvs_vaccination_animals for select
    using (exists (select 1 from lvs_vaccinations v
                    where v.id = vaccination_id and auth_has_farm_role(v.farm_id, 'field_operator')));
grant select on lvs_vaccination_animals to authenticated;
