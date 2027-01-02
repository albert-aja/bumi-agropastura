-- 164_specialist_farm_reads.sql
-- Vets and agronomists have no ladder role, so row security hid from
-- them rows that the API serves them, and refused what it lets them record.
--
-- Every policy here is for the API's database role only. Direct Supabase
-- access as a signed-in user is unchanged. Which route each role may call,
-- and what money it may see, stays the API's decision.

create policy farms_spec_sel on farms
    for select to bumi_api
    using (auth_is_farm_specialist(id, 'vet') or auth_is_farm_specialist(id, 'agronomist'));

-- Reads. An agronomist's routes are open to crop, water or sensor scope.
do $$
declare
    t text;
    vet constant text := 'auth_is_farm_specialist(farm_id, ''vet'', ''livestock'')';
    agro constant text := '(auth_is_farm_specialist(farm_id, ''agronomist'', ''crop'')'
        || ' or auth_is_farm_specialist(farm_id, ''agronomist'', ''water'')'
        || ' or auth_is_farm_specialist(farm_id, ''agronomist'', ''sensors''))';
begin
    foreach t in array array['blocks', 'zones', 'batches', 'water_balance_snapshots', 'crop_treatments',
                             'inv_ledger', 'inv_lots', 'lvs_qurban_plans', 'lvs_qurban_reservations',
                             'lvs_ration_plans', 'trace_lots', 'work_orders', 'farm_memberships'] loop
        execute format('create policy %I on public.%I for select to bumi_api using (%s)', t || '_vet_sel', t, vet);
    end loop;

    foreach t in array array['blocks', 'zones', 'batches', 'water_balance_snapshots', 'compliance_conflicts',
                             'cold_rooms', 'crop_treatments', 'devices', 'device_attachments', 'telemetry_readings', 'harvest_reports',
                             'palm_harvest_entries', 'hort_nutrient_readings', 'inv_ledger', 'inv_lots',
                             'inv_warehouses', 'inv_lot_trace_links', 'inv_lot_hold_events', 'irrigation_lines',
                             'irrigation_plans', 'pumps', 'tanks', 'trace_lots', 'weather_forecasts',
                             'weather_sync_status', 'calculation_results', 'calc_jobs', 'farm_memberships'] loop
        execute format('create policy %I on public.%I for select to bumi_api using (%s)', t || '_agro_sel', t, agro);
    end loop;

    -- sensors can sit on animals and pens, so a sensor list needs their names
    foreach t in array array['animal_groups', 'lvs_animals', 'livestock_pens'] loop
        execute format('create policy %I on public.%I for select to bumi_api'
            || ' using (auth_is_farm_specialist(farm_id, ''agronomist'', ''sensors''))', t || '_agro_sel', t);
    end loop;

    -- Writes behind the routes that admit a vet
    foreach t in array array['livestock_events', 'inv_ledger', 'lvs_vaccination_stock_entries',
                             'lvs_vaccination_ledger_links'] loop
        execute format('create policy %I on public.%I for insert to bumi_api with check (%s)',
            t || '_vet_ins', t, vet);
    end loop;

    -- Writes behind the routes that admit an agronomist
    foreach t in array array['crop_treatments', 'compliance_conflicts', 'hort_cycles', 'hort_nutrient_readings',
                             'inv_ledger', 'calculation_runs', 'calculation_results', 'calc_jobs'] loop
        execute format('create policy %I on public.%I for insert to bumi_api with check (%s)',
            t || '_agro_ins', t, agro);
    end loop;
    execute format('create policy hort_cycles_agro_upd on public.hort_cycles for update to bumi_api'
        || ' using (%s) with check (%s)', agro, agro);
    execute format('create policy run_input_refs_agro_ins on public.run_input_refs for insert to bumi_api'
        || ' with check (exists (select 1 from calculation_runs r where r.id = run_id and %s))',
        replace(agro, '(farm_id,', '(r.farm_id,'));
end $$;

-- Saving anything with an Idempotency-Key, and publishing the event that follows
create policy api_idempotency_keys_spec_all on api_idempotency_keys
    for all to bumi_api
    using (user_id = auth.uid()
        and (auth_is_farm_specialist(farm_id, 'vet') or auth_is_farm_specialist(farm_id, 'agronomist')))
    with check (user_id = auth.uid()
        and (auth_is_farm_specialist(farm_id, 'vet') or auth_is_farm_specialist(farm_id, 'agronomist')));

create policy domain_events_outbox_spec_ins on domain_events_outbox
    for insert to bumi_api
    with check (auth_is_farm_specialist(farm_id, 'vet') or auth_is_farm_specialist(farm_id, 'agronomist'));

create policy domain_events_outbox_spec_sel on domain_events_outbox
    for select to bumi_api
    using (auth_is_farm_specialist(farm_id, 'vet') or auth_is_farm_specialist(farm_id, 'agronomist'));

-- select ... for update only returns rows an update policy lets through.
-- "with check (false)" lets a specialist lock the row and never change it.
create policy farms_spec_lock on farms
    for update to bumi_api
    using (auth_is_farm_specialist(id, 'vet') or auth_is_farm_specialist(id, 'agronomist'))
    with check (false);

create policy animal_groups_vet_lock on animal_groups
    for update to bumi_api
    using (auth_is_farm_specialist(farm_id, 'vet', 'livestock'))
    with check (false);

create policy inv_lots_spec_lock on inv_lots
    for update to bumi_api
    using (auth_is_farm_specialist(farm_id, 'vet', 'livestock') or auth_is_farm_specialist(farm_id, 'agronomist', 'crop'))
    with check (false);

-- Harvest alerts stay with supervisors, as for field workers
create policy anomaly_alerts_spec_sel on anomaly_alerts
    for select to bumi_api
    using (code not like 'HARVEST\_%'
        and (auth_is_farm_specialist(farm_id, 'vet', 'livestock')
             or auth_is_farm_specialist(farm_id, 'agronomist', 'crop')
             or auth_is_farm_specialist(farm_id, 'agronomist', 'water')));

create policy loss_reviews_vet_sel on loss_reviews
    for select to bumi_api
    using (loss_type <> 'harvest_writeoff'
        and (loss_type <> 'pond_mortality' or auth_has_farm_scope(farm_id, 'aquaculture'))
        and auth_is_farm_specialist(farm_id, 'vet', 'livestock'));

-- the care case view was never granted, so care cases and animal passports failed for every role
grant select on current_lvs_care_cases to authenticated, bumi_api;

call public.apply_api_policies();
