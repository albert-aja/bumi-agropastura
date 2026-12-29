-- =====================================================================
-- 111_livestock_feeding_phase2.sql
-- Domain Follow-Up #3: feed ingredient nutrient specs (append-only, effective dated),
-- the fauna.ration@2 dry-matter placeholder config, and feed-mill mixing runs.
-- Automatic QA holds on home-grown feed reuse inv_lot_hold_events (073), so they need no schema.
-- =====================================================================

-- 1. Feed ingredient nutrient specs. NULL means "not measured" and is never read as zero.
--    crude_protein_pct, metabolizable_energy_mj_kg and tdn_pct are on a dry-matter basis.
create table feed_nutrient_specs (
    id                         uuid primary key default gen_random_uuid(),
    farm_id                    uuid not null references farms(id),
    inv_item_id                uuid not null references inv_items(id),
    effective_from             date not null,
    dry_matter_pct             numeric(5,2) check (dry_matter_pct is null or dry_matter_pct between 0.1 and 100),
    moisture_pct               numeric(5,2) check (moisture_pct is null or moisture_pct between 0 and 99.9),
    crude_protein_pct          numeric(5,2) check (crude_protein_pct is null or crude_protein_pct between 0 and 100),
    metabolizable_energy_mj_kg numeric(6,2) check (metabolizable_energy_mj_kg is null or metabolizable_energy_mj_kg >= 0),
    tdn_pct                    numeric(5,2) check (tdn_pct is null or tdn_pct between 0 and 100),
    source                     text not null default 'manual'
                               check (source in ('manual', 'lab_assay', 'supplier_coa', 'reference')),
    notes                      text check (notes is null or length(notes) <= 1000),
    created_by                 uuid not null,
    created_at                 timestamptz not null default now(),
    unique (farm_id, inv_item_id, effective_from)
);

create function guard_feed_nutrient_spec() returns trigger language plpgsql as $$
begin
    if not exists (
        select 1 from inv_items i join farms f on f.organization_id = i.organization_id
         where i.id = new.inv_item_id and f.id = new.farm_id and i.category = 'feed'
    ) then
        raise exception 'nutrient specs belong to a feed item of the farm''s organization' using errcode = '23514';
    end if;
    return new;
end $$;

create trigger trg_feed_nutrient_specs_validate
    before insert on feed_nutrient_specs
    for each row execute function guard_feed_nutrient_spec();

create trigger trg_feed_nutrient_specs_append_only
    before update or delete on feed_nutrient_specs
    for each row execute function forbid_mutation();

-- 2. Feed-mill mixing runs: a post-production processing run that draws D6 lots and mints one D6 feed lot.
create table feed_mill_mix_runs (
    id                         uuid primary key default gen_random_uuid(),
    farm_id                    uuid not null references farms(id),
    processing_run_id          uuid not null unique,
    output_item_id             uuid not null references inv_items(id),
    output_lot_id              uuid not null references inv_lots(id),
    output_trace_lot_id        uuid not null references trace_lots(id),
    mixed_on                   date not null,
    total_kg                   numeric(14,4) not null check (total_kg > 0),
    dry_matter_pct             numeric(5,2),
    crude_protein_pct          numeric(5,2),
    metabolizable_energy_mj_kg numeric(6,2),
    unit_cost_idr_per_kg       numeric(18,2) check (unit_cost_idr_per_kg is null or unit_cost_idr_per_kg >= 0),
    expires_on                 date not null,
    nutrient_spec_id           uuid references feed_nutrient_specs(id),
    created_by                 uuid not null,
    created_at                 timestamptz not null default clock_timestamp(),
    unique (id, farm_id),
    foreign key (processing_run_id, farm_id) references pp_processing_runs(id, farm_id)
);

create index ix_feed_mill_mix_runs_farm on feed_mill_mix_runs (farm_id, mixed_on desc, created_at desc);

create table feed_mill_mix_inputs (
    id            uuid primary key default gen_random_uuid(),
    farm_id       uuid not null references farms(id),
    mix_run_id    uuid not null,
    item_id       uuid not null references inv_items(id),
    lot_id        uuid not null references inv_lots(id),
    quantity_kg   numeric(14,4) not null check (quantity_kg > 0),
    spec_id       uuid references feed_nutrient_specs(id),
    created_at    timestamptz not null default clock_timestamp(),
    foreign key (mix_run_id, farm_id) references feed_mill_mix_runs(id, farm_id)
);

create index ix_feed_mill_mix_inputs_run on feed_mill_mix_inputs (farm_id, mix_run_id);

create trigger trg_feed_mill_mix_runs_append_only
    before update or delete on feed_mill_mix_runs
    for each row execute function forbid_mutation();
create trigger trg_feed_mill_mix_inputs_append_only
    before update or delete on feed_mill_mix_inputs
    for each row execute function forbid_mutation();

alter table feed_nutrient_specs  enable row level security;
alter table feed_mill_mix_runs   enable row level security;
alter table feed_mill_mix_inputs enable row level security;

create policy feed_nutrient_specs_sel on feed_nutrient_specs
    for select using (auth_has_farm_role(farm_id, 'field_operator'));
create policy feed_mill_mix_runs_sel on feed_mill_mix_runs
    for select using (auth_has_farm_role(farm_id, 'field_operator'));
create policy feed_mill_mix_inputs_sel on feed_mill_mix_inputs
    for select using (auth_has_farm_role(farm_id, 'field_operator'));

revoke insert, update, delete on feed_nutrient_specs, feed_mill_mix_runs, feed_mill_mix_inputs from authenticated;
grant select on feed_nutrient_specs, feed_mill_mix_runs, feed_mill_mix_inputs to authenticated;

-- 3. fauna.ration@2 tolerances. Every other ration parameter is still read from the module-version-1 config.
--    PLACEHOLDER values pending veterinary / nutritionist review.
insert into calc_config_versions (module, version, module_version, effective_from, organization_id, config, notes)
values
('fauna.ration', 2, 2, '1970-01-02', null, '{
  "dmi_deficit_warn_pct": 10,
  "cp_deficit_warn_pct": 10,
  "energy_deficit_warn_pct": 10
}'::jsonb, 'PLACEHOLDER pending veterinary/nutritionist review');

-- A @2 run cites the nutrient specs it used. Appended to whatever the constraint allows today.
do $$
declare def text;
begin
    select pg_get_constraintdef(oid) into strict def from pg_constraint
     where conrelid = 'run_input_refs'::regclass and conname = 'run_input_refs_ref_type_check';
    if def not like '%''feed_nutrient_spec''%' then
        alter table run_input_refs drop constraint run_input_refs_ref_type_check;
        execute 'alter table run_input_refs add constraint run_input_refs_ref_type_check '
            || replace(def, 'ARRAY[', 'ARRAY[''feed_nutrient_spec''::text, ');
    end if;
end $$;

call public.apply_api_policies();
