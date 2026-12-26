-- =====================================================================
-- 052_harvest_reconciliation.sql
-- Harvest reconciliation: field bunch counts against truck loads and mill weighbridge tickets.
-- Records are append-only: a correction is a new row that names the one it replaces (corrects_id).
-- Harvest gaps are for supervisors only, in the database too. All writes go through the Java API.
-- ALL thresholds below are PLACEHOLDERS. A reviewed value is a NEW version row with a later effective_from.
-- =====================================================================

-- =====================================================================
-- 1. record tables
-- =====================================================================
create table mills (
    id           uuid primary key,
    farm_id      uuid not null references farms(id),
    name         text not null,
    recorded_by  uuid not null,
    created_at   timestamptz not null default now(),
    unique (id, farm_id)
);
create unique index ux_mills_name on mills (farm_id, lower(name));

-- root_id is the first record of a correction chain (its own id for an original)
create table truck_loads (
    id           uuid primary key,
    farm_id      uuid not null references farms(id),
    root_id      uuid not null,
    plate        text not null,
    driver_name  text not null,
    loaded_at    timestamptz not null,
    corrects_id  uuid unique,
    voided       boolean not null default false,
    recorded_by  uuid not null,
    created_at   timestamptz not null default now(),
    unique (id, farm_id),
    foreign key (root_id, farm_id) references truck_loads(id, farm_id),
    foreign key (corrects_id, farm_id) references truck_loads(id, farm_id)
);
create index ix_truck_loads_farm on truck_loads (farm_id, loaded_at desc);
create index ix_truck_loads_root on truck_loads (root_id);

create table truck_load_lines (
    load_id      uuid not null,
    farm_id      uuid not null references farms(id),
    zone_id      uuid not null,
    bunches      int not null check (bunches > 0),
    recorded_by  uuid not null,
    created_at   timestamptz not null default now(),
    primary key (load_id, zone_id),
    foreign key (load_id, farm_id) references truck_loads(id, farm_id),
    foreign key (zone_id, farm_id) references zones(id, farm_id)
);
create index ix_truck_load_lines_zone on truck_load_lines (zone_id);

-- load_root_id is the load's root_id, so a ticket stays with its trip when the load is corrected
create table mill_tickets (
    id            uuid primary key,
    farm_id       uuid not null references farms(id),
    root_id       uuid not null,
    load_root_id  uuid not null,
    mill_id       uuid not null,
    ticket_no     text not null,
    gross_kg      numeric(14,3) not null,
    tare_kg       numeric(14,3) not null check (tare_kg >= 0),
    net_kg        numeric(14,3) generated always as (gross_kg - tare_kg) stored check (net_kg > 0),
    deduction_kg  numeric(14,3) check (deduction_kg >= 0 and deduction_kg <= gross_kg - tare_kg),
    weighed_at    timestamptz not null,
    corrects_id   uuid unique,
    voided        boolean not null default false,
    recorded_by   uuid not null,
    created_at    timestamptz not null default now(),
    unique (id, farm_id),
    foreign key (root_id, farm_id) references mill_tickets(id, farm_id),
    foreign key (corrects_id, farm_id) references mill_tickets(id, farm_id),
    foreign key (load_root_id, farm_id) references truck_loads(id, farm_id),
    foreign key (mill_id, farm_id) references mills(id, farm_id)
);
create index ix_mill_tickets_load on mill_tickets (load_root_id);

create table bunch_weights (
    id              uuid primary key,
    farm_id         uuid not null references farms(id),
    zone_id         uuid not null,
    avg_kg          numeric(8,3) not null check (avg_kg > 0),
    sample_bunches  int not null check (sample_bunches > 0),
    effective_from  date not null,
    recorded_by     uuid not null,
    created_at      timestamptz not null default now(),
    unique (zone_id, effective_from, created_at),
    foreign key (zone_id, farm_id) references zones(id, farm_id)
);

-- bunches that will never be loaded
create table harvest_write_offs (
    id           uuid primary key,
    farm_id      uuid not null references farms(id),
    zone_id      uuid not null,
    bunches      numeric(14,3) not null check (bunches > 0),
    reason       text not null,
    note         text,
    alert_id     uuid unique references anomaly_alerts(id),
    recorded_by  uuid not null,
    created_at   timestamptz not null default now(),
    foreign key (zone_id, farm_id) references zones(id, farm_id)
);
create index ix_harvest_write_offs_zone on harvest_write_offs (zone_id);

-- the row with the latest created_at applies
create table harvest_settings (
    id           uuid primary key,
    farm_id      uuid not null references farms(id),
    start_date   date not null,
    recorded_by  uuid not null,
    created_at   timestamptz not null default now()
);
create index ix_harvest_settings_farm on harvest_settings (farm_id, created_at desc);

alter table harvest_reports
    add column corrects_id uuid unique references harvest_reports(id),
    add column voided      boolean not null default false;

alter table palm_harvest_entries
    add constraint uq_palm_harvest_id_farm unique (id, farm_id),
    add column corrects_id uuid unique,
    add column voided      boolean not null default false,
    add constraint fk_palm_harvest_corrects foreign key (corrects_id, farm_id) references palm_harvest_entries(id, farm_id);

do $$
declare
    t text;
begin
    foreach t in array array['truck_loads', 'truck_load_lines', 'mill_tickets', 'bunch_weights',
                             'harvest_write_offs', 'harvest_settings'] loop
        execute format('create trigger trg_%s_append_only before update or delete on %I'
                       ' for each row execute function forbid_mutation()', t, t);
    end loop;
end $$;

-- =====================================================================
-- 2. current records: not voided, and nothing corrects them
-- =====================================================================
create view current_truck_loads with (security_invoker = true) as
    select * from truck_loads r
     where not r.voided and not exists (select 1 from truck_loads c where c.corrects_id = r.id);
create view current_mill_tickets with (security_invoker = true) as
    select * from mill_tickets r
     where not r.voided and not exists (select 1 from mill_tickets c where c.corrects_id = r.id);
create view current_harvest_reports with (security_invoker = true) as
    select * from harvest_reports r
     where not r.voided and not exists (select 1 from harvest_reports c where c.corrects_id = r.id);
create view current_palm_harvest_entries with (security_invoker = true) as
    select * from palm_harvest_entries r
     where not r.voided and not exists (select 1 from palm_harvest_entries c where c.corrects_id = r.id);

create view placed_palm_harvests with (security_invoker = true) as
    select e.*,
           coalesce(e.zone_id, (select min(z.id::text)::uuid from zones z
                                 where z.block_id = e.block_id having count(*) = 1)) as placed_zone_id
      from current_palm_harvest_entries e;

-- Oil palm entries and harvest reports combined. When both exist for the same zone and day, palm wins.
create view current_harvest_counts with (security_invoker = true) as
    select p.farm_id, p.placed_zone_id as zone_id, p.harvest_date,
           p.bunch_count::numeric as bunches, 'palm'::text as source,
           p.id as record_id, p.recorded_by
      from placed_palm_harvests p
     where p.placed_zone_id is not null
    union all
    select r.farm_id, r.zone_id, (r.observed_at at time zone f.timezone)::date as harvest_date,
           r.quantity as bunches, 'report'::text as source,
           r.id as record_id, r.recorded_by
      from current_harvest_reports r
      join farms f on f.id = r.farm_id
     where r.uom = 'bunch'
       and not exists (select 1 from placed_palm_harvests p
                        where p.farm_id = r.farm_id
                          and p.placed_zone_id = r.zone_id
                          and p.harvest_date = (r.observed_at at time zone f.timezone)::date);

create view unplaced_palm_harvests with (security_invoker = true) as
    select p.farm_id, p.block_id, p.harvest_date, p.id as record_id
      from placed_palm_harvests p
     where p.placed_zone_id is null;

-- =====================================================================
-- 3. wider subject and lineage lists, calc config
-- =====================================================================
alter table calculation_runs drop constraint calculation_runs_subject_type_check;
alter table calculation_runs add constraint calculation_runs_subject_type_check check (subject_type in (
    'zone','batch','herd','lot','cold_room','device','irrigation_line','pump','farm','herd_pen','truck_load'));
alter table calculation_results drop constraint ck_results_subject_type;
alter table calculation_results add constraint ck_results_subject_type check (subject_type in (
    'zone','batch','herd','lot','cold_room','device','irrigation_line','pump','farm','herd_pen','truck_load'));
alter table calc_jobs drop constraint ck_calc_jobs_subject_type;
alter table calc_jobs add constraint ck_calc_jobs_subject_type check (subject_type in (
    'zone','batch','herd','lot','cold_room','device','irrigation_line','pump','farm','herd_pen','truck_load'));

alter table attachments drop constraint attachments_subject_type_check;
alter table attachments add constraint attachments_subject_type_check check (subject_type in (
    'work_order', 'field_report', 'fire_stop', 'mill_ticket'));

alter table run_input_refs drop constraint run_input_refs_ref_type_check;
alter table run_input_refs add constraint run_input_refs_ref_type_check check (ref_type in (
    'field_reading', 'irrigation_plan', 'irrigation_event', 'batch', 'storage_baseline',
    'prior_snapshot', 'soil_profile_version', 'crop_profile_version', 'calc_config_version',
    'spatial_feature_version',
    'zone_attribute_version', 'irrigation_line_attribute_version', 'crop_water_param_version',
    'soil_water_param_version', 'soil_test', 'power_supply_version', 'pump_power_version',
    'truck_load', 'mill_ticket', 'bunch_weight'));

insert into calc_config_versions (module, version, module_version, effective_from, organization_id, config, notes)
values ('harvest.trip', 1, 1, '1970-01-01', null,
        '{"gap_pct_limit":3,"critical_pct":10,"ticket_hours":24,"independence_days":2}'::jsonb,
        'PLACEHOLDER: weight gap, ticket delay and independence limits, pending review'),
       ('harvest.block', 1, 1, '1970-01-01', null, '{"uncollected_days":2}'::jsonb,
        'PLACEHOLDER: days a harvested bunch may wait for a truck, pending review');

-- =====================================================================
-- 4. access: harvest results and ticket data need supervisor; other rows keep today's access
-- =====================================================================
drop policy runs_sel on calculation_runs;
create policy runs_sel on calculation_runs for select
    using (auth_has_farm_role(farm_id, case when module like 'harvest.%' then 'supervisor' else 'field_operator' end));

drop policy results_sel on calculation_results;
create policy results_sel on calculation_results for select
    using (auth_has_farm_role(farm_id, case when module_key like 'harvest.%' then 'supervisor' else 'field_operator' end));

drop policy calc_jobs_sel on calc_jobs;
create policy calc_jobs_sel on calc_jobs for select
    using (auth_has_farm_role(farm_id, case when module_key like 'harvest.%' then 'supervisor' else 'field_operator' end));

drop policy alerts_sel on anomaly_alerts;
create policy alerts_sel on anomaly_alerts for select
    using (auth_has_farm_role(farm_id, case when code like 'HARVEST\_%' then 'supervisor' else 'field_operator' end));

drop policy refs_sel on run_input_refs;
create policy refs_sel on run_input_refs for select
    using (exists (select 1 from calculation_runs r where r.id = run_id and auth_has_farm_role(
        r.farm_id, case when r.module like 'harvest.%' then 'supervisor' else 'field_operator' end)));

drop policy transitions_sel on alert_transitions;
create policy transitions_sel on alert_transitions for select
    using (exists (select 1 from anomaly_alerts a where a.id = alert_id and auth_has_farm_role(
        a.farm_id, case when a.code like 'HARVEST\_%' then 'supervisor' else 'field_operator' end)));

drop policy attachments_sel on attachments;
create policy attachments_sel on attachments for select
    using (auth_has_farm_role(farm_id, case when subject_type = 'mill_ticket' then 'supervisor' else 'field_operator' end));

do $$
declare
    t record;
begin
    for t in select * from (values
        ('mills',              'field_operator'),
        ('truck_loads',        'field_operator'),
        ('truck_load_lines',   'field_operator'),
        ('mill_tickets',       'supervisor'),
        ('bunch_weights',      'supervisor'),
        ('harvest_write_offs', 'supervisor'),
        ('harvest_settings',   'supervisor')
    ) as v(tbl, sel_role)
    loop
        execute format('alter table %I enable row level security', t.tbl);
        execute format('create policy %I on %I for select using (auth_has_farm_role(farm_id, %L))',
                       t.tbl || '_sel', t.tbl, t.sel_role);
        execute format('grant select on %I to authenticated', t.tbl);
    end loop;
end $$;
grant select on current_truck_loads, current_mill_tickets, current_harvest_reports,
    current_palm_harvest_entries, placed_palm_harvests, current_harvest_counts,
    unplaced_palm_harvests to authenticated;
