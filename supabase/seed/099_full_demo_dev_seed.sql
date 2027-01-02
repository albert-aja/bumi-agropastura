do $$ begin
    if coalesce(current_setting('bumi.allow_demo_seed', true), '') <> 'on' then
        raise exception 'demo data refused: set bumi.allow_demo_seed = on, only on a development database';
    end if;
end $$;

-- =====================================================================
-- 099_full_demo_dev_seed.sql
-- Non-production catch-all LOCAL DEV seed (idempotent: fixed UUIDs +
-- ON CONFLICT DO NOTHING). Supplements 001..015 without modifying any
-- migrations or already-seeded rows.
--
-- NEVER run against production.
-- Requires: set bumi.allow_demo_seed = on;
-- =====================================================================

-- ---------------------------------------------------------------------
-- 1. Crews, workers, piece rates & attendance (H2 Slice 2)
-- ---------------------------------------------------------------------
insert into crews (id, farm_id, code, name, foreman_name, active, created_by) values
    ('99000000-0000-0000-0000-000000000101', 'c0000000-0000-0000-0000-000000000001', 'CREW-A', 'Field Team Alpha', 'Budi Santoso', true, 'b0000000-0000-0000-0000-000000000003'),
    ('99000000-0000-0000-0000-000000000102', 'c0000000-0000-0000-0000-000000000001', 'CREW-B', 'Forage & Livestock Crew', 'Siti Aminah', true, 'b0000000-0000-0000-0000-000000000003')
on conflict (id) do nothing;

insert into crew_workers (id, farm_id, crew_id, code, name, worker_kind, contractor_company, pay_basis, daily_rate_idr, currency, active, created_by) values
    ('99000000-0000-0000-0000-000000000111', 'c0000000-0000-0000-0000-000000000001', '99000000-0000-0000-0000-000000000101', 'W-001', 'Agus Salim', 'employee', null, 'daily', 150000, 'IDR', true, 'b0000000-0000-0000-0000-000000000003'),
    ('99000000-0000-0000-0000-000000000112', 'c0000000-0000-0000-0000-000000000001', '99000000-0000-0000-0000-000000000101', 'W-002', 'Dedi Kurniawan', 'contractor', 'CV Tani Mandiri', 'piece', null, 'IDR', true, 'b0000000-0000-0000-0000-000000000003'),
    ('99000000-0000-0000-0000-000000000113', 'c0000000-0000-0000-0000-000000000001', '99000000-0000-0000-0000-000000000102', 'W-003', 'Rina Wijaya', 'employee', null, 'mixed', 140000, 'IDR', true, 'b0000000-0000-0000-0000-000000000003')
on conflict (id) do nothing;

insert into crew_piece_rates (id, farm_id, crew_id, task_code, uom_code, rate_per_unit, currency, effective_from, note, created_by) values
    ('99000000-0000-0000-0000-000000000121', 'c0000000-0000-0000-0000-000000000001', '99000000-0000-0000-0000-000000000101', 'HARVEST_FFB', 'bunch', 2500, 'IDR', date '2026-01-01', 'DEV PLACEHOLDER piece rate', 'b0000000-0000-0000-0000-000000000002')
on conflict do nothing;

insert into crew_attendance (id, farm_id, worker_id, crew_id, work_date, status, hours_worked, block_id, zone_id, note, recorded_by) values
    ('99000000-0000-0000-0000-000000000131', 'c0000000-0000-0000-0000-000000000001', '99000000-0000-0000-0000-000000000111', '99000000-0000-0000-0000-000000000101', date '2026-03-04', 'present', 8.0, 'd0000000-0000-0000-0000-000000000001', 'e0000000-0000-0000-0000-000000000001', 'Irrigation inspection and weeding', 'b0000000-0000-0000-0000-000000000003'),
    ('99000000-0000-0000-0000-000000000132', 'c0000000-0000-0000-0000-000000000001', '99000000-0000-0000-0000-000000000112', '99000000-0000-0000-0000-000000000101', date '2026-03-04', 'absent', null, null, null, 'Unrecorded absence — hours left NULL', 'b0000000-0000-0000-0000-000000000003'),
    ('99000000-0000-0000-0000-000000000133', 'c0000000-0000-0000-0000-000000000001', '99000000-0000-0000-0000-000000000113', '99000000-0000-0000-0000-000000000102', date '2026-03-04', 'half_day', 4.0, 'd0000000-0000-0000-0000-000000000002', 'e0000000-0000-0000-0000-000000000002', 'Morning forage cutting', 'b0000000-0000-0000-0000-000000000003')
on conflict (id) do nothing;

-- ---------------------------------------------------------------------
-- 2. Finance: allocation policy, budgets, expenses & income (H2 Slice 8)
-- ---------------------------------------------------------------------
insert into finance_allocation_policies (organization_id, crop_basis, livestock_basis, overhead_split, currency, updated_by) values
    ('a0000000-0000-0000-0000-000000000001', 'area_ha', 'head_days', 'direct_cost', 'IDR', 'b0000000-0000-0000-0000-000000000001')
on conflict (organization_id) do nothing;

insert into farm_budgets (id, farm_id, budget_code, name, period_start, period_end, category, target_type, block_id, zone_id, batch_id, group_id, planned_amount_idr, currency, status, notes, created_by) values
    ('99000000-0000-0000-0000-000000000201', 'c0000000-0000-0000-0000-000000000001', 'BUD-2026-Q1', 'Alpha Q1 2026 Operating Budget', date '2026-01-01', date '2026-03-31', 'all', 'farm', null, null, null, null, 75000000, 'IDR', 'active', 'DEV DEMO budget', 'b0000000-0000-0000-0000-000000000002'),
    ('99000000-0000-0000-0000-000000000202', 'c0000000-0000-0000-0000-000000000001', 'BUD-FERT-Q1', 'Alpha Q1 Fertilizer', date '2026-01-01', date '2026-03-31', 'fertilizer', 'block', 'd0000000-0000-0000-0000-000000000001', null, null, null, 18000000, 'IDR', 'active', 'North block fertilizer plan', 'b0000000-0000-0000-0000-000000000002')
on conflict (id) do nothing;

insert into farm_expenses (id, farm_id, expense_date, category, target_type, block_id, zone_id, batch_id, group_id, description, vendor_name, amount_idr, currency, receipt_ref, note, recorded_by) values
    ('99000000-0000-0000-0000-000000000211', 'c0000000-0000-0000-0000-000000000001', date '2026-03-02', 'fertilizer', 'block', 'd0000000-0000-0000-0000-000000000001', null, null, null, 'NPK compound sacks for North Block', 'Toko Tani Jaya', 6400000, 'IDR', 'INV-DEV-001', 'DEV DEMO expense', 'b0000000-0000-0000-0000-000000000002'),
    ('99000000-0000-0000-0000-000000000212', 'c0000000-0000-0000-0000-000000000001', date '2026-03-03', 'fuel_energy', 'farm', null, null, null, null, 'Pump diesel and generator fuel', 'SPBU Demo', 1850000, 'IDR', 'INV-DEV-002', 'DEV DEMO expense', 'b0000000-0000-0000-0000-000000000002'),
    ('99000000-0000-0000-0000-000000000213', 'c0000000-0000-0000-0000-000000000001', date '2026-03-04', 'labour', 'farm', null, null, null, null, 'Weekly field crew payroll record', null, 4200000, 'IDR', 'PR-DEV-2026-W10', 'Record only — no bank transfer', 'b0000000-0000-0000-0000-000000000002')
on conflict (id) do nothing;

insert into farm_income (id, farm_id, income_date, source_type, target_type, block_id, zone_id, batch_id, group_id, trace_lot_id, buyer_name, product_label, quantity, uom_code, unit_price_idr, amount_idr, currency, note, recorded_by) values
    ('99000000-0000-0000-0000-000000000221', 'c0000000-0000-0000-0000-000000000001', date '2026-03-05', 'crop_sale', 'zone', null, 'e0000000-0000-0000-0000-000000000003', null, null, null, 'UD Pangan Nusantara', 'Fresh corn harvest batch', 1200, 'kg', 4800, 5760000, 'IDR', 'DEV DEMO income', 'b0000000-0000-0000-0000-000000000002')
on conflict (id) do nothing;

-- ---------------------------------------------------------------------
-- 3. Shift Handover Logbook (append-only)
-- ---------------------------------------------------------------------
insert into shift_handovers (id, farm_id, shift_label, domain, note, snapshot_json, recorded_by) values
    ('99000000-0000-0000-0000-000000000301', 'c0000000-0000-0000-0000-000000000001', 'morning', 'water', 'Pump P-1 ran smoothly; check Z-CORN-01 rainfall gauge before afternoon round.', '{"demo":true}'::jsonb, 'b0000000-0000-0000-0000-000000000003'),
    ('99000000-0000-0000-0000-000000000302', 'c0000000-0000-0000-0000-000000000001', 'afternoon', 'all', 'Forage cut completed on Z-NAPIER-01. Confirm tank water level at night check.', '{"demo":true}'::jsonb, 'b0000000-0000-0000-0000-000000000004')
on conflict (id) do nothing;

-- ---------------------------------------------------------------------
-- 4. Aquaculture (water units, cohort, water quality reading)
-- ---------------------------------------------------------------------
insert into water_units (id, farm_id, code, name, unit_type, water_type, volume_m3, area_m2, depth_m, line_length_m, is_active) values
    ('99000000-0000-0000-0000-000000000401', 'c0000000-0000-0000-0000-000000000001', 'POND-01', 'Biofloc Tank 1', 'biofloc_tank', 'freshwater', 45.0, 30.0, 1.5, null, true),
    ('99000000-0000-0000-0000-000000000402', 'c0000000-0000-0000-0000-000000000001', 'POND-02', 'Earthen Pond East', 'earthen_pond', 'freshwater', 320.0, 200.0, 1.6, null, true)
on conflict (id) do nothing;

do $$
declare
    v_prof uuid;
begin
    select id into v_prof from aqua_profile_versions order by created_at asc limit 1;
    if v_prof is not null then
        insert into aqua_cohorts (id, farm_id, water_unit_id, aqua_profile_version_id, code, status, culture_mode, sub_slot_key, start_date, initial_count, initial_biomass_kg, created_by)
        values ('99000000-0000-0000-0000-000000000411', 'c0000000-0000-0000-0000-000000000001', '99000000-0000-0000-0000-000000000401', v_prof, 'AQ-DEMO-01', 'active', 'monoculture', 'default', date '2026-02-15', 2500, 38.5, 'b0000000-0000-0000-0000-000000000003')
        on conflict do nothing;
    end if;
end $$;

-- placement of the demo layer flock, for the flock age reminders
update animal_groups set placed_on = current_date - 10
where id = '00000000-0000-0000-0012-000000000102' and placed_on is null;

-- planned harvest of the demo cohort, for the fasting reminder
update aqua_cohorts set planned_harvest_on = current_date + 1
where id = '99000000-0000-0000-0000-000000000411' and planned_harvest_on is null;

insert into water_quality_readings (id, farm_id, water_unit_id, reading_at, temp_c, do_mg_l, ph, salinity_psu, nh3_mg_l, source, quality, revision, is_current, recorded_by) values
    ('99000000-0000-0000-0000-000000000421', 'c0000000-0000-0000-0000-000000000001', '99000000-0000-0000-0000-000000000401', timestamptz '2026-03-04T07:00:00Z', 27.8, 5.4, 7.2, null, null, 'manual', 'measured', 1, true, 'b0000000-0000-0000-0000-000000000004')
on conflict do nothing;

insert into aqua_pond_prep_logs (id, farm_id, water_unit_id, previous_cohort_id, next_cohort_id, activity_type, performed_at, quantity, uom, water_exchange_pct, notes, recorded_by) values
    ('99000000-0000-0000-0000-000000000431', 'c0000000-0000-0000-0000-000000000001', '99000000-0000-0000-0000-000000000402', null, null, 'drying', timestamptz '2026-02-01T08:00:00Z', null, null, null, 'DEV DEMO sun drying pond bottom between cycles', 'b0000000-0000-0000-0000-000000000004'),
    ('99000000-0000-0000-0000-000000000432', 'c0000000-0000-0000-0000-000000000001', '99000000-0000-0000-0000-000000000402', null, null, 'liming', timestamptz '2026-02-04T09:30:00Z', 50.0, 'kg', null, 'DEV DEMO agricultural lime broadcast', 'b0000000-0000-0000-0000-000000000004'),
    ('99000000-0000-0000-0000-000000000433', 'c0000000-0000-0000-0000-000000000001', '99000000-0000-0000-0000-000000000401', null, '99000000-0000-0000-0000-000000000411', 'water_exchange', timestamptz '2026-02-13T07:00:00Z', null, null, 40.0, 'DEV DEMO pre-stocking flush', 'b0000000-0000-0000-0000-000000000004')
on conflict (id) do nothing;

-- ---------------------------------------------------------------------
-- 5. Commerce B2B (counterparties, contract, quote)
-- ---------------------------------------------------------------------
insert into com_counterparties (id, organization_id, farm_id, code, name, party_kind, contact_name, phone, payment_terms_days, active, notes, created_by) values
    ('99000000-0000-0000-0000-000000000501', 'a0000000-0000-0000-0000-000000000001', 'c0000000-0000-0000-0000-000000000001', 'CUST-01', 'UD Pangan Nusantara', 'customer', 'Hendra Gunawan', '+62-812-0000-0001', 14, true, 'DEV DEMO buyer', 'b0000000-0000-0000-0000-000000000002'),
    ('99000000-0000-0000-0000-000000000502', 'a0000000-0000-0000-0000-000000000001', 'c0000000-0000-0000-0000-000000000001', 'SUPP-01', 'Toko Tani Jaya', 'supplier', 'Dewi Lestari', '+62-812-0000-0002', 30, true, 'DEV DEMO supplier', 'b0000000-0000-0000-0000-000000000002')
on conflict (id) do nothing;

insert into com_contracts (id, organization_id, farm_id, contract_code, direction, counterparty_id, product_code, uom_code, unit_price_idr, min_qty, max_qty, valid_from, valid_to, status, notes, created_by) values
    ('99000000-0000-0000-0000-000000000511', 'a0000000-0000-0000-0000-000000000001', 'c0000000-0000-0000-0000-000000000001', 'CTR-2026-01', 'sale', '99000000-0000-0000-0000-000000000501', 'CORN_DRY', 'kg', 5000, 500, 5000, date '2026-01-01', date '2026-06-30', 'active', 'DEV DEMO sale contract', 'b0000000-0000-0000-0000-000000000002')
on conflict (id) do nothing;

insert into com_quotes (id, organization_id, farm_id, quote_code, direction, counterparty_id, contract_id, product_code, quantity, uom_code, unit_price_idr, total_amount_idr, valid_until, status, notes, created_by) values
    ('99000000-0000-0000-0000-000000000521', 'a0000000-0000-0000-0000-000000000001', 'c0000000-0000-0000-0000-000000000001', 'QT-2026-01', 'sale', '99000000-0000-0000-0000-000000000501', '99000000-0000-0000-0000-000000000511', 'CORN_DRY', 1000, 'kg', 5000, 5000000, date '2026-03-31', 'sent', 'DEV DEMO quote', 'b0000000-0000-0000-0000-000000000002')
on conflict (id) do nothing;

-- ---------------------------------------------------------------------
-- 6. Equipment logs, field reports & quarantine holds (FK-guarded)
-- ---------------------------------------------------------------------
do $$
declare
    v_eq uuid;
    v_tpl uuid;
    v_grp uuid;
begin
    select id into v_eq from equipment where farm_id = 'c0000000-0000-0000-0000-000000000001' order by created_at asc limit 1;
    if v_eq is not null then
        insert into equipment_logs (id, farm_id, equipment_id, log_type, engine_hours, fuel_litres, description, back_in_service, observed_at, recorded_by)
        values
            ('99000000-0000-0000-0000-000000000601', 'c0000000-0000-0000-0000-000000000001', v_eq, 'hours', 124.5, null, 'Routine morning operation check', false, timestamptz '2026-03-04T06:30:00Z', 'b0000000-0000-0000-0000-000000000004'),
            ('99000000-0000-0000-0000-000000000602', 'c0000000-0000-0000-0000-000000000001', v_eq, 'fuel', null, 18.5, 'Refuel after North Block run', false, timestamptz '2026-03-04T12:00:00Z', 'b0000000-0000-0000-0000-000000000004')
        on conflict (id) do nothing;
    end if;

    select id into v_tpl from field_report_templates where organization_id is null or organization_id = (select organization_id from farms where id = 'c0000000-0000-0000-0000-000000000001') order by created_at asc limit 1;
    if v_tpl is not null then
        insert into field_reports (id, farm_id, zone_id, work_order_id, template_id, answers, latitude, longitude, accuracy_m, observed_at, reported_by)
        values ('99000000-0000-0000-0000-000000000611', 'c0000000-0000-0000-0000-000000000001', 'e0000000-0000-0000-0000-000000000001', null, v_tpl, '{"note":"DEV DEMO visual inspection complete"}'::jsonb, -6.9147, 107.6098, 5.0, timestamptz '2026-03-04T08:15:00Z', 'b0000000-0000-0000-0000-000000000004')
        on conflict (id) do nothing;
    end if;

    select id into v_grp from animal_groups where farm_id = 'c0000000-0000-0000-0000-000000000001' order by created_at asc limit 1;
    if v_grp is not null and not exists (select 1 from quarantine_holds where group_id = v_grp and released_at is null) then
        insert into quarantine_holds (id, farm_id, group_id, reason, starts_at, released_at, created_by, released_by)
        values ('99000000-0000-0000-0000-000000000621', 'c0000000-0000-0000-0000-000000000001', v_grp, 'DEV DEMO routine arrival isolation', timestamptz '2025-12-01T08:00:00Z', timestamptz '2025-12-03T08:00:00Z', 'b0000000-0000-0000-0000-000000000003', 'b0000000-0000-0000-0000-000000000003')
        on conflict (id) do nothing;
    end if;
end $$;

-- ---------------------------------------------------------------------
-- Biogas: one digester, two weeks of gas readings ending in a drop, and a placeholder energy rate
-- ---------------------------------------------------------------------
do $$
declare
    v_farm uuid := 'c0000000-0000-0000-0000-000000000001';
    v_user uuid := 'b0000000-0000-0000-0000-000000000003';
    v_digester uuid := '99000000-0000-0000-0000-000000000701';
begin
    insert into biogas_energy_rates (id, organization_id, farm_id, effective_from, idr_per_m3, kwh_per_m3, idr_per_kwh, notes, created_by)
    select '99000000-0000-0000-0000-000000000702', organization_id, null, date '2026-01-01', 6000, 2.0, 1450,
           'PLACEHOLDER dev demo rate, not a tariff', v_user
      from farms where id = v_farm
    on conflict (id) do nothing;

    insert into biogas_digesters (id, farm_id, code, name, volume_m3, retention_days, created_by)
    values (v_digester, v_farm, 'DEMO-BG1', 'DEV DEMO digester', 12, 30, v_user)
    on conflict do nothing;

    insert into biogas_logs (id, farm_id, digester_id, logged_on, gas_m3, gas_use, note, recorded_by)
    select ('99000000-0000-0000-0001-' || lpad(n::text, 12, '0'))::uuid, v_farm, v_digester, current_date - n,
           case when n <= 3 then 2.5 else 6.0 end, 'cooking', 'DEV DEMO', v_user
      from generate_series(1, 17) n
     where n <> 9                                             -- one day left unlogged on purpose
       and exists (select 1 from biogas_digesters where id = v_digester)
    on conflict (id) do nothing;
end $$;

-- ---------------------------------------------------------------------
-- Feed nutrient specs and one feed-mill mixing run (111)
-- ---------------------------------------------------------------------
insert into inv_items (id, organization_id, code, name, category, uom_code, created_by) values
    ('99000000-0000-0000-0000-000000009a01', 'a0000000-0000-0000-0000-000000000001', 'FEED-NAPIER', 'Chopped Napier (DEV)', 'feed', 'kg', 'b0000000-0000-0000-0000-000000000003'),
    ('99000000-0000-0000-0000-000000009a02', 'a0000000-0000-0000-0000-000000000001', 'FEED-BRAN', 'Rice Bran (DEV)', 'feed', 'kg', 'b0000000-0000-0000-0000-000000000003'),
    ('99000000-0000-0000-0000-000000009a03', 'a0000000-0000-0000-0000-000000000001', 'FEED-TMR', 'Mixed Ration (DEV)', 'feed', 'kg', 'b0000000-0000-0000-0000-000000000003')
on conflict do nothing;
insert into inv_warehouses (id, organization_id, farm_id, code, name, created_by) values
    ('99000000-0000-0000-0000-000000009a11', 'a0000000-0000-0000-0000-000000000001', 'c0000000-0000-0000-0000-000000000001', 'FEED-DEMO', 'Demo Feed Store', 'b0000000-0000-0000-0000-000000000003')
on conflict do nothing;
insert into inv_bins (id, warehouse_id, farm_id, code, created_by) values
    ('99000000-0000-0000-0000-000000009a12', '99000000-0000-0000-0000-000000009a11', 'c0000000-0000-0000-0000-000000000001', 'F1', 'b0000000-0000-0000-0000-000000000003')
on conflict do nothing;
insert into inv_lots (id, organization_id, farm_id, item_id, lot_code, expires_on, created_by) values
    ('99000000-0000-0000-0000-000000009a21', 'a0000000-0000-0000-0000-000000000001', 'c0000000-0000-0000-0000-000000000001', '99000000-0000-0000-0000-000000009a01', 'NAP-DEMO-1', date '2027-12-31', 'b0000000-0000-0000-0000-000000000003'),
    ('99000000-0000-0000-0000-000000009a22', 'a0000000-0000-0000-0000-000000000001', 'c0000000-0000-0000-0000-000000000001', '99000000-0000-0000-0000-000000009a02', 'BRAN-DEMO-1', date '2027-12-31', 'b0000000-0000-0000-0000-000000000003'),
    ('99000000-0000-0000-0000-000000009a23', 'a0000000-0000-0000-0000-000000000001', 'c0000000-0000-0000-0000-000000000001', '99000000-0000-0000-0000-000000009a03', 'MIX-20260304-DEMO', date '2027-12-31', 'b0000000-0000-0000-0000-000000000003')
on conflict do nothing;
insert into inv_ledger (id, farm_id, item_id, lot_id, bin_id, movement_type, quantity, reference_type, reference_id, unit_cost_idr, total_cost_idr, recorded_by) values
    ('99000000-0000-0000-0000-000000009a31', 'c0000000-0000-0000-0000-000000000001', '99000000-0000-0000-0000-000000009a01', '99000000-0000-0000-0000-000000009a21', '99000000-0000-0000-0000-000000009a12', 'receipt', 400, null, null, 900, 360000, 'b0000000-0000-0000-0000-000000000003'),
    ('99000000-0000-0000-0000-000000009a32', 'c0000000-0000-0000-0000-000000000001', '99000000-0000-0000-0000-000000009a02', '99000000-0000-0000-0000-000000009a22', '99000000-0000-0000-0000-000000009a12', 'receipt', 200, null, null, 4200, 840000, 'b0000000-0000-0000-0000-000000000003'),
    ('99000000-0000-0000-0000-000000009a33', 'c0000000-0000-0000-0000-000000000001', '99000000-0000-0000-0000-000000009a01', '99000000-0000-0000-0000-000000009a21', '99000000-0000-0000-0000-000000009a12', 'issue', -60, 'manual', '99000000-0000-0000-0000-000000009a51', 900, 54000, 'b0000000-0000-0000-0000-000000000003'),
    ('99000000-0000-0000-0000-000000009a34', 'c0000000-0000-0000-0000-000000000001', '99000000-0000-0000-0000-000000009a02', '99000000-0000-0000-0000-000000009a22', '99000000-0000-0000-0000-000000009a12', 'issue', -40, 'manual', '99000000-0000-0000-0000-000000009a51', 4200, 168000, 'b0000000-0000-0000-0000-000000000003'),
    ('99000000-0000-0000-0000-000000009a35', 'c0000000-0000-0000-0000-000000000001', '99000000-0000-0000-0000-000000009a03', '99000000-0000-0000-0000-000000009a23', '99000000-0000-0000-0000-000000009a12', 'receipt', 100, null, null, 2220, 222000, 'b0000000-0000-0000-0000-000000000003')
on conflict do nothing;
insert into feed_nutrient_specs (id, farm_id, inv_item_id, effective_from, dry_matter_pct, moisture_pct, crude_protein_pct, metabolizable_energy_mj_kg, tdn_pct, source, notes, created_by) values
    ('99000000-0000-0000-0000-000000009a41', 'c0000000-0000-0000-0000-000000000001', '99000000-0000-0000-0000-000000009a01', date '2026-01-01', 22, 78, 10, 8.2, 55, 'reference', 'DEV PLACEHOLDER figures', 'b0000000-0000-0000-0000-000000000003'),
    ('99000000-0000-0000-0000-000000009a42', 'c0000000-0000-0000-0000-000000000001', '99000000-0000-0000-0000-000000009a02', date '2026-01-01', 90, 10, 12.5, 11, 70, 'reference', 'DEV PLACEHOLDER figures', 'b0000000-0000-0000-0000-000000000003'),
    ('99000000-0000-0000-0000-000000009a43', 'c0000000-0000-0000-0000-000000000001', '99000000-0000-0000-0000-000000009a03', date '2026-03-04', 49.2, null, 11.83, 10.25, null, 'manual', 'DEV DEMO blend', 'b0000000-0000-0000-0000-000000000003')
on conflict do nothing;
insert into trace_lots (id, organization_id, farm_id, lot_code, lot_kind, origin_domain, origin_entity_id, product_code, quantity, uom_code, weight_kg, container_type, harvested_on, status, created_by) values
    ('99000000-0000-0000-0000-000000009a52', 'a0000000-0000-0000-0000-000000000001', 'c0000000-0000-0000-0000-000000000001', 'MIX-20260304-DEMO', 'bulk_processed', 'post_production', '99000000-0000-0000-0000-000000009a51', 'FEED-TMR', 100, 'kg', 100, 'loose', date '2026-03-04', 'active', 'b0000000-0000-0000-0000-000000000003')
on conflict do nothing;
insert into pp_processing_runs (id, farm_id, run_code, process_type, processed_on, total_input_kg, total_output_kg, loss_kg, notes, recorded_by) values
    ('99000000-0000-0000-0000-000000009a51', 'c0000000-0000-0000-0000-000000000001', 'MIX-20260304-DEMO', 'other', date '2026-03-04', 100, 100, 0, 'DEV DEMO feed-mill mix', 'b0000000-0000-0000-0000-000000000003')
on conflict do nothing;
insert into pp_processing_outputs (id, farm_id, processing_run_id, output_lot_id, product_code, container_type, quantity_kg) values
    ('99000000-0000-0000-0000-000000009a53', 'c0000000-0000-0000-0000-000000000001', '99000000-0000-0000-0000-000000009a51', '99000000-0000-0000-0000-000000009a52', 'FEED-TMR', 'loose', 100)
on conflict do nothing;
insert into inv_lot_trace_links (inv_lot_id, trace_lot_id, farm_id) values
    ('99000000-0000-0000-0000-000000009a23', '99000000-0000-0000-0000-000000009a52', 'c0000000-0000-0000-0000-000000000001')
on conflict do nothing;
insert into feed_mill_mix_runs (id, farm_id, processing_run_id, output_item_id, output_lot_id, output_trace_lot_id, mixed_on, total_kg, dry_matter_pct, crude_protein_pct, metabolizable_energy_mj_kg, unit_cost_idr_per_kg, expires_on, nutrient_spec_id, created_by) values
    ('99000000-0000-0000-0000-000000009a54', 'c0000000-0000-0000-0000-000000000001', '99000000-0000-0000-0000-000000009a51', '99000000-0000-0000-0000-000000009a03', '99000000-0000-0000-0000-000000009a23', '99000000-0000-0000-0000-000000009a52', date '2026-03-04', 100, 49.2, 11.83, 10.25, 2220, date '2027-12-31', '99000000-0000-0000-0000-000000009a43', 'b0000000-0000-0000-0000-000000000003')
on conflict do nothing;
insert into feed_mill_mix_inputs (id, farm_id, mix_run_id, item_id, lot_id, quantity_kg, spec_id) values
    ('99000000-0000-0000-0000-000000009a55', 'c0000000-0000-0000-0000-000000000001', '99000000-0000-0000-0000-000000009a54', '99000000-0000-0000-0000-000000009a01', '99000000-0000-0000-0000-000000009a21', 60, '99000000-0000-0000-0000-000000009a41'),
    ('99000000-0000-0000-0000-000000009a56', 'c0000000-0000-0000-0000-000000000001', '99000000-0000-0000-0000-000000009a54', '99000000-0000-0000-0000-000000009a02', '99000000-0000-0000-0000-000000009a22', 40, '99000000-0000-0000-0000-000000009a42')
on conflict do nothing;

-- ---------------------------------------------------------------------
-- DEV DEMO seed: bioconversion_substrate module tables (migration 114)
-- ---------------------------------------------------------------------
do $$
declare
    v_farm       uuid := 'c0000000-0000-0000-0000-000000000001';
    v_user       uuid := 'd0000000-0000-0000-0000-000000000001';
    v_unit_bsf   uuid := '99000000-0000-0000-0000-000000000821';
    v_unit_mush  uuid := '99000000-0000-0000-0000-000000000822';
    v_batch_bsf  uuid := '99000000-0000-0000-0000-000000000831';
    v_batch_mush uuid := '99000000-0000-0000-0000-000000000832';
    v_ver_bsf    uuid;
    v_ver_tiram  uuid;
begin
    select v.id into v_ver_bsf
      from bioconversion_profile_versions v
      join bioconversion_profiles p on p.id = v.profile_id
     where p.organization_id is null and p.code = 'BSF_MAGGOT' and v.version_no = 1;

    select v.id into v_ver_tiram
      from bioconversion_profile_versions v
      join bioconversion_profiles p on p.id = v.profile_id
     where p.organization_id is null and p.code = 'JAMUR_TIRAM' and v.version_no = 1;

    insert into substrate_units (id, farm_id, code, name, unit_type, capacity_units, active)
    values
        (v_unit_bsf,  v_farm, 'BSF-RACK-01',  'BSF Biopod Rack 1',        'tray_rack',      40,  true),
        (v_unit_mush, v_farm, 'KUMBUNG-01',   'Kumbung Jamur Tiram 1',    'mushroom_house', 500, true)
    on conflict do nothing;

    if v_ver_bsf is not null then
        insert into bioconversion_batches (
            id, farm_id, substrate_unit_id, profile_version_id, batch_code,
            started_on, status, substrate_input_kg, substrate_source_notes, unit_count, notes, created_by
        ) values (
            v_batch_bsf, v_farm, v_unit_bsf, v_ver_bsf, 'BC-BSF-01',
            current_date - 10, 'active', 80.000, 'Market produce waste & palm kernel meal', 12,
            'DEV DEMO BSF protein batch', v_user
        ) on conflict do nothing;

        insert into bioconversion_events (
            id, farm_id, batch_id, event_type, occurred_on, quantity_kg, output_type, notes, recorded_by
        ) values
            ('99000000-0000-0000-0000-000000000841', v_farm, v_batch_bsf, 'substrate_feed', current_date - 5, 40.000, null, 'DEV DEMO supplemental feed', v_user)
        on conflict (id) do nothing;

        -- the demo feeding names no stock item, so nothing was drawn
        insert into bioconversion_feed_stock_entries (farm_id, event_id, status, requested_kg, recorded_by) values
            (v_farm, '99000000-0000-0000-0000-000000000841', 'unlinked', 40.000, v_user)
        on conflict (event_id) do nothing;

        insert into substrate_climate_readings (
            id, farm_id, substrate_unit_id, measured_at, temp_c, rh_pct, co2_ppm, substrate_moisture_pct, recorded_by
        ) values (
            '99000000-0000-0000-0000-000000000851', v_farm, v_unit_bsf, now() - interval '2 hours', 29.50, 72.00, null, 68.00, v_user
        ) on conflict (id) do nothing;
    end if;

    if v_ver_tiram is not null then
        insert into bioconversion_batches (
            id, farm_id, substrate_unit_id, profile_version_id, batch_code,
            started_on, status, substrate_input_kg, substrate_source_notes, unit_count, notes, created_by
        ) values (
            v_batch_mush, v_farm, v_unit_mush, v_ver_tiram, 'BC-TIRAM-01',
            current_date - 18, 'active', null, 'Hardwood sawdust & rice bran baglogs', 250,
            'DEV DEMO Jamur Tiram recurring flush batch', v_user
        ) on conflict do nothing;

        insert into bioconversion_events (
            id, farm_id, batch_id, event_type, occurred_on, quantity_kg, output_type, notes, recorded_by
        ) values
            ('99000000-0000-0000-0000-000000000842', v_farm, v_batch_mush, 'harvest_primary', current_date - 3, 11.200, 'fresh_mushroom', 'DEV DEMO flush 1', v_user)
        on conflict (id) do nothing;

        insert into substrate_climate_readings (
            id, farm_id, substrate_unit_id, measured_at, temp_c, rh_pct, co2_ppm, substrate_moisture_pct, recorded_by
        ) values (
            '99000000-0000-0000-0000-000000000852', v_farm, v_unit_mush, now() - interval '1 hour', 24.80, 86.50, 780.0, null, v_user
        ) on conflict (id) do nothing;
    end if;
end $$;

-- ---------------------------------------------------------------------
-- Checklist hints (115): one work order with two hinted items
-- ---------------------------------------------------------------------
insert into work_orders (id, farm_id, title, created_by) values
    ('99000000-0000-0000-0000-000000000901', 'c0000000-0000-0000-0000-000000000001',
     'DEV DEMO Feed stock count', 'b0000000-0000-0000-0000-000000000003')
on conflict (id) do nothing;

insert into work_order_checklist_items (id, work_order_id, farm_id, position, label, required, watch_out) values
    ('99000000-0000-0000-0000-000000000911', '99000000-0000-0000-0000-000000000901',
     'c0000000-0000-0000-0000-000000000001', 1, 'Count feed stock in the store', true,
     'Count opened sacks by weight, not as full sacks.'),
    ('99000000-0000-0000-0000-000000000912', '99000000-0000-0000-0000-000000000901',
     'c0000000-0000-0000-0000-000000000001', 2, 'Check the storage for damp', true,
     'Look under the bottom sacks too.'),
    ('99000000-0000-0000-0000-000000000913', '99000000-0000-0000-0000-000000000901',
     'c0000000-0000-0000-0000-000000000001', 3, 'Report the totals', false, null)
on conflict (id) do nothing;

-- ---------------------------------------------------------------------
-- Field Drill badge sharing (116): one sharing operator with 3 badges,
-- one sharing supervisor with none.
-- ---------------------------------------------------------------------
insert into field_drill_shares (farm_id, user_id, shared_at) values
    ('c0000000-0000-0000-0000-000000000001', 'b0000000-0000-0000-0000-000000000004', now() - interval '3 days'),
    ('c0000000-0000-0000-0000-000000000001', 'b0000000-0000-0000-0000-000000000003', now() - interval '2 days')
on conflict (farm_id, user_id) do nothing;

insert into field_drill_badges (farm_id, user_id, drill_id, last_practised_at) values
    ('c0000000-0000-0000-0000-000000000001', 'b0000000-0000-0000-0000-000000000004',
     'safe_spraying', now() - interval '3 days'),
    ('c0000000-0000-0000-0000-000000000001', 'b0000000-0000-0000-0000-000000000004',
     'smart_feeding', now() - interval '2 days'),
    ('c0000000-0000-0000-0000-000000000001', 'b0000000-0000-0000-0000-000000000004',
     'paddy_drying', now() - interval '1 day')
on conflict (farm_id, user_id, drill_id) do nothing;

-- ---------------------------------------------------------------------
-- Kemitraan (125): Inti-Plasma & Titip Ternak / Gaduhan
-- Management settlement records only — zero payment execution.
-- ---------------------------------------------------------------------
insert into com_counterparties (id, organization_id, farm_id, code, name, party_kind, contact_name, phone, payment_terms_days, active, notes, created_by) values
    ('99000000-0000-0000-0000-000000000551', 'a0000000-0000-0000-0000-000000000001', 'c0000000-0000-0000-0000-000000000001', 'PARTNER-PLASMA-01', 'Kelompok Tani Harapan Plasma', 'partner', 'Budi Santoso', '+62-812-0000-0101', 14, true, 'DEV DEMO inti-plasma partner', 'b0000000-0000-0000-0000-000000000002'),
    ('99000000-0000-0000-0000-000000000552', 'a0000000-0000-0000-0000-000000000001', 'c0000000-0000-0000-0000-000000000001', 'PARTNER-GADUH-01',  'Peternak Mitra Pak Slamet',    'partner', 'Slamet Riyadi', '+62-812-0000-0102', 30, true, 'DEV DEMO titip ternak / gaduhan partner', 'b0000000-0000-0000-0000-000000000002')
on conflict (id) do nothing;

do $$
declare
    v_org    uuid := 'a0000000-0000-0000-0000-000000000001';
    v_farm   uuid := 'c0000000-0000-0000-0000-000000000001';
    v_mgr    uuid := 'b0000000-0000-0000-0000-000000000002';
    v_block  uuid;
    v_grp    uuid;
    v_p1     uuid := '99000000-0000-0000-0000-000000000561';
    v_p2     uuid := '99000000-0000-0000-0000-000000000562';
begin
    select id into v_block from blocks where farm_id = v_farm order by created_at asc limit 1;
    if v_block is not null then
        insert into com_partnerships (
            id, organization_id, farm_id, agreement_code, scheme, partner_id,
            asset_type, asset_id, commodity_code, start_date, end_date,
            buyback_unit_price_idr, buyback_uom_code, status, notes, created_by
        ) values (
            v_p1, v_org, v_farm, 'KMT-PLASMA-01', 'inti_plasma',
            '99000000-0000-0000-0000-000000000551', 'block', v_block,
            'CORN_DRY', date '2026-01-01', date '2026-06-30',
            5200.00, 'kg', 'active', 'DEV DEMO inti-plasma corn block partnership', v_mgr
        ) on conflict (id) do nothing;

        update blocks
           set ownership_mode = 'inti_plasma',
               partner_id = '99000000-0000-0000-0000-000000000551'
         where id = v_block and farm_id = v_farm and ownership_mode = 'own';

        insert into com_partnership_advances (
            id, organization_id, farm_id, partnership_id, advance_code, category,
            item_name, quantity, uom_code, unit_value_idr, total_value_idr,
            issued_on, notes, recorded_by
        ) values
            ('99000000-0000-0000-0000-000000000571', v_org, v_farm, v_p1, 'ADV-P1-01', 'saprodi',      'NPK Phonska Fertilizer', 100.0000, 'kg', 3500.00,  350000.00, date '2026-01-10', 'DEV DEMO fertilizer advance', v_mgr),
            ('99000000-0000-0000-0000-000000000572', v_org, v_farm, v_p1, 'ADV-P1-02', 'doc_seedling', 'Hybrid Corn Seed Pack',   10.0000, 'kg', 85000.00, 850000.00, date '2026-01-12', 'DEV DEMO seedling advance',   v_mgr)
        on conflict (id) do nothing;

        insert into com_partnership_returns (
            id, organization_id, farm_id, partnership_id, return_code, return_kind,
            recorded_on, product_code, quantity, uom_code, unit_price_idr, gross_value_idr,
            notes, recorded_by
        ) values (
            '99000000-0000-0000-0000-000000000581', v_org, v_farm, v_p1, 'RET-P1-01', 'harvest_buyback',
            date '2026-04-20', 'CORN_DRY', 1000.0000, 'kg', 5200.00, 5200000.00,
            'DEV DEMO harvest buyback delivery', v_mgr
        ) on conflict (id) do nothing;

        insert into com_partnership_settlements (
            id, organization_id, farm_id, partnership_id, settlement_code,
            period_start, period_end, scheme, advance_count, return_count, unpriced_item_count,
            total_advances_idr, total_gross_returns_idr, net_profit_idr,
            partner_profit_share_pct, partner_share_idr, owner_share_idr, net_partner_entitlement_idr,
            offspring_total_head, offspring_partner_head, offspring_owner_head,
            notes, recorded_by
        ) values (
            '99000000-0000-0000-0000-000000000591', v_org, v_farm, v_p1, 'STL-P1-01',
            date '2026-01-01', date '2026-04-30', 'inti_plasma', 2, 1, 0,
            1200000.00, 5200000.00, null,
            null, null, null, 4000000.00,
            0, 0, 0,
            'DEV DEMO management settlement (no payment executed)', v_mgr
        ) on conflict (id) do nothing;
    end if;

    select id into v_grp from animal_groups where farm_id = v_farm order by created_at asc limit 1;
    if v_grp is not null then
        insert into com_partnerships (
            id, organization_id, farm_id, agreement_code, scheme, partner_id,
            asset_type, asset_id, commodity_code, start_date, end_date,
            partner_profit_share_pct, partner_offspring_share_pct, offspring_split_rule,
            status, notes, created_by
        ) values (
            v_p2, v_org, v_farm, 'KMT-GADUH-01', 'gaduhan',
            '99000000-0000-0000-0000-000000000552', 'herd', v_grp,
            'GOAT_MEAT', date '2026-01-01', date '2026-12-31',
            50.00, 50.00, 'maro_50_50',
            'active', 'DEV DEMO titip ternak / gaduhan maro 50:50', v_mgr
        ) on conflict (id) do nothing;

        update animal_groups
           set ownership_mode = 'gaduhan',
               partner_id = '99000000-0000-0000-0000-000000000552'
         where id = v_grp and farm_id = v_farm and ownership_mode = 'own';

        insert into com_partnership_advances (
            id, organization_id, farm_id, partnership_id, advance_code, category,
            item_name, quantity, uom_code, unit_value_idr, total_value_idr,
            issued_on, notes, recorded_by
        ) values
            ('99000000-0000-0000-0000-000000000573', v_org, v_farm, v_p2, 'ADV-P2-01', 'feed',       'Concentrate Feed Pellets', 200.0000, 'kg', 4500.00, 900000.00, date '2026-02-01', 'DEV DEMO feed advance', v_mgr),
            ('99000000-0000-0000-0000-000000000574', v_org, v_farm, v_p2, 'ADV-P2-02', 'vet_supply', 'Deworming & Vitamin Kit',    2.0000, 'unit', 150000.00, 300000.00, date '2026-02-05', 'DEV DEMO vet supply advance', v_mgr)
        on conflict (id) do nothing;

        insert into com_partnership_returns (
            id, organization_id, farm_id, partnership_id, return_code, return_kind,
            recorded_on, product_code, quantity, uom_code, unit_price_idr, gross_value_idr,
            offspring_total_head, offspring_partner_head, offspring_owner_head,
            notes, recorded_by
        ) values
            ('99000000-0000-0000-0000-000000000582', v_org, v_farm, v_p2, 'RET-P2-01', 'offspring_split',
             date '2026-05-10', 'GOAT_KID', null, null, null, null,
             2, 1, 1, 'DEV DEMO maro 50:50 offspring split', v_mgr),
            ('99000000-0000-0000-0000-000000000583', v_org, v_farm, v_p2, 'RET-P2-02', 'profit_split',
             date '2026-05-15', 'GOAT_SALE', 2.0000, 'head', 2600000.00, 5200000.00,
             null, null, null, 'DEV DEMO livestock sale for profit split', v_mgr)
        on conflict (id) do nothing;

        insert into com_partnership_settlements (
            id, organization_id, farm_id, partnership_id, settlement_code,
            period_start, period_end, scheme, advance_count, return_count, unpriced_item_count,
            total_advances_idr, total_gross_returns_idr, net_profit_idr,
            partner_profit_share_pct, partner_share_idr, owner_share_idr, net_partner_entitlement_idr,
            offspring_total_head, offspring_partner_head, offspring_owner_head,
            notes, recorded_by
        ) values (
            '99000000-0000-0000-0000-000000000592', v_org, v_farm, v_p2, 'STL-P2-01',
            date '2026-01-01', date '2026-05-31', 'gaduhan', 2, 2, 0,
            1200000.00, 5200000.00, 4000000.00,
            50.00, 2000000.00, 2000000.00, 2000000.00,
            2, 1, 1,
            'DEV DEMO gaduhan management settlement (no payment executed)', v_mgr
        ) on conflict (id) do nothing;
    end if;
end $$;

-- worker_runs (migration 126) needs no demo rows: running background workers fill it.

-- ---------------------------------------------------------------------
-- Vet follow-ups: one overdue by 2 days, one due in 5, one closed with a note
-- ---------------------------------------------------------------------
do $$
declare
    v_farm uuid := 'c0000000-0000-0000-0000-000000000001';
    v_user uuid := 'b0000000-0000-0000-0000-000000000003';
    v_dairy uuid := '00000000-0000-0000-0012-000000000101';
    v_layers uuid := '00000000-0000-0000-0012-000000000102';
begin
    insert into vet_visits (id, farm_id, group_id, visit_date, observed_at, vet_name, reason, advisory_note,
                            follow_up_date, recorded_by)
    select v.id, v_farm, v.group_id, current_date - v.ago, now() - make_interval(days => v.ago),
           'drh. Demo', v.reason, v.note, current_date + v.due, v_user
      from (values
            ('99000000-0000-0000-0000-000000000901'::uuid, v_dairy, 16, -2, 'DEV DEMO lameness check',
             'DEV DEMO keep the floor dry and look again'),
            ('99000000-0000-0000-0000-000000000902'::uuid, v_layers, 9, 5, 'DEV DEMO laying drop check', null),
            ('99000000-0000-0000-0000-000000000903'::uuid, null::uuid, 30, -7, 'DEV DEMO farm biosecurity visit', null)
           ) as v(id, group_id, ago, due, reason, note)
     where exists (select 1 from farms where id = v_farm)
       and (v.group_id is null or exists (select 1 from animal_groups g where g.id = v.group_id))
    on conflict (id) do nothing;

    insert into vet_follow_up_closures (id, farm_id, visit_id, note, closed_by)
    select '99000000-0000-0000-0000-000000000904', v_farm, id, 'DEV DEMO checked by phone', v_user
      from vet_visits where id = '99000000-0000-0000-0000-000000000903'
    on conflict do nothing;
end $$;

-- ---------------------------------------------------------------------
-- Hourly weather forecasts (migration 128): 12 upcoming hours for Farm ALPHA
-- ---------------------------------------------------------------------
do $$
declare
    v_farm uuid := 'c0000000-0000-0000-0000-000000000001';
begin
    insert into weather_hourly_forecasts (
        farm_id, provider, forecast_hour, fetched_at, rain_mm, rain_prob_pct, wind_kmh
    )
    select v_farm, 'open_meteo',
           date_trunc('hour', now()) + make_interval(hours => h.offset_h),
           now(),
           h.rain_mm, h.rain_prob_pct, h.wind_kmh
      from (values
            (0,  0.00, 10,  7.50),
            (1,  0.00, 10,  8.20),
            (2,  0.00, 15,  9.00),
            (3,  0.00, 20,  9.80),
            (4,  0.00, 25, 10.40),
            (5,  0.00, 25,  9.60),
            (6,  0.20, 35, 11.00),
            (7,  0.80, 50, 12.50),
            (8,  1.60, 65, 14.00),
            (9,  2.10, 75, 15.80),
            (10, 0.50, 45, 11.20),
            (11, 0.00, 20,  8.40)
           ) as h(offset_h, rain_mm, rain_prob_pct, wind_kmh)
     where exists (select 1 from farms where id = v_farm)
    on conflict (farm_id, forecast_hour) do nothing;
end $$;

-- ---------------------------------------------------------------------
-- Backup-power readiness demo data (migration 134): 2 generators, diesel
-- fuel stock, specs, critical-asset links (leaving CR-2 & P-2 unlinked),
-- and 2 load-transfer drills on Farm ALPHA.
-- ---------------------------------------------------------------------
do $$
declare
    v_org    uuid := 'a0000000-0000-0000-0000-000000000001';
    v_farm   uuid := 'c0000000-0000-0000-0000-000000000001';
    v_user   uuid := 'b0000000-0000-0000-0000-000000000003';
    v_gen1   uuid := '99000000-0000-0000-0000-00000000b101';
    v_gen2   uuid := '99000000-0000-0000-0000-00000000b102';
    v_item   uuid := '99000000-0000-0000-0000-00000000b111';
    v_wh     uuid := '99000000-0000-0000-0000-00000000b112';
    v_bin    uuid := '99000000-0000-0000-0000-00000000b113';
    v_lot    uuid := '99000000-0000-0000-0000-00000000b114';
    v_ledger uuid := '99000000-0000-0000-0000-00000000b115';
    v_tank   uuid;
    v_cr1    uuid;
    v_p1     uuid;
    v_wu1    uuid;
    v_cr1_c  text;
    v_cr1_n  text;
    v_p1_c   text;
    v_p1_n   text;
    v_wu1_c  text;
    v_wu1_n  text;
    v_assets jsonb := '[]'::jsonb;
begin
    if not exists (select 1 from farms where id = v_farm) then
        return;
    end if;

    insert into equipment (id, farm_id, code, name, category, location, initial_hours) values
        (v_gen1, v_farm, 'GEN-01', 'Main Standby Genset 60 kVA', 'generator', 'Power house', 410),
        (v_gen2, v_farm, 'GEN-02', 'Pond Aeration Genset 25 kVA', 'generator', 'Aquaculture block', 185)
    on conflict (id) do nothing;

    insert into inv_items (id, organization_id, code, name, category, uom_code, created_by)
    values (v_item, v_org, 'FUEL-SOLAR', 'Diesel Fuel (Solar) (DEV)', 'fuel', 'L', v_user)
    on conflict do nothing;

    -- Fall back to existing FUEL-SOLAR id if code already existed
    select id into v_item from inv_items where organization_id = v_org and code = 'FUEL-SOLAR' limit 1;

    insert into inv_warehouses (id, organization_id, farm_id, code, name, created_by)
    values (v_wh, v_org, v_farm, 'FUEL-DEMO', 'Demo Fuel Store', v_user)
    on conflict do nothing;

    select id into v_wh from inv_warehouses where farm_id = v_farm and code = 'FUEL-DEMO' limit 1;

    insert into inv_bins (id, warehouse_id, farm_id, code, created_by)
    values (v_bin, v_wh, v_farm, 'DRUM-1', v_user)
    on conflict do nothing;

    select id into v_bin from inv_bins where warehouse_id = v_wh and code = 'DRUM-1' limit 1;

    insert into inv_lots (id, organization_id, farm_id, item_id, lot_code, expires_on, created_by)
    values (v_lot, v_org, v_farm, v_item, 'SOLAR-DEMO-1', date '2028-12-31', v_user)
    on conflict do nothing;

    select id into v_lot from inv_lots where farm_id = v_farm and item_id = v_item and lot_code = 'SOLAR-DEMO-1' limit 1;

    insert into inv_ledger (id, farm_id, item_id, lot_id, bin_id, movement_type, quantity, reference_type, unit_cost_idr, total_cost_idr, recorded_by)
    values (v_ledger, v_farm, v_item, v_lot, v_bin, 'receipt', 480, 'manual', 13500, 6480000, v_user)
    on conflict (id) do nothing;

    select id into v_tank from tanks where farm_id = v_farm and code = 'FT-1' and contents = 'fuel' limit 1;

    if not exists (select 1 from generator_spec_versions where id = '99000000-0000-0000-0000-00000000b121') then
        insert into generator_spec_versions (
            id, farm_id, generator_equipment_id, effective_from, rated_kva, rated_kw,
            fuel_consumption_l_per_hr, day_tank_capacity_l, fuel_item_id, fuel_tank_id,
            target_runtime_hours, drill_interval_days, notes, created_by
        ) values (
            '99000000-0000-0000-0000-00000000b121', v_farm, v_gen1, date '2026-01-01', 60, 48,
            12.5, 120, v_item, v_tank,
            24, 30, 'DEV DEMO main standby genset spec', v_user
        );
    end if;

    if not exists (select 1 from generator_spec_versions where id = '99000000-0000-0000-0000-00000000b122') then
        insert into generator_spec_versions (
            id, farm_id, generator_equipment_id, effective_from, rated_kva, rated_kw,
            fuel_consumption_l_per_hr, day_tank_capacity_l, fuel_item_id, fuel_tank_id,
            target_runtime_hours, drill_interval_days, notes, created_by
        ) values (
            '99000000-0000-0000-0000-00000000b122', v_farm, v_gen2, date '2026-01-01', 25, 20,
            5.5, 60, v_item, null,
            24, 30, 'DEV DEMO pond aeration genset spec', v_user
        );
    end if;

    -- Link CR-1 and P-1 to GEN-01; leave CR-2 and P-2 unlinked on purpose
    select id, code, name into v_cr1, v_cr1_c, v_cr1_n from cold_rooms where farm_id = v_farm and code = 'CR-1' limit 1;
    if v_cr1 is not null then
        insert into generator_asset_links (
            id, farm_id, generator_equipment_id, asset_type, asset_id, backup_role,
            estimated_load_kw, transfer_priority, notes, linked_by
        ) values (
            '99000000-0000-0000-0000-00000000b131', v_farm, v_gen1, 'cold_room', v_cr1, 'primary',
            14.5, 1, 'DEV DEMO primary cold room backup', v_user
        ) on conflict do nothing;
        v_assets := v_assets || jsonb_build_array(jsonb_build_object(
            'assetType', 'cold_room', 'assetId', v_cr1, 'code', v_cr1_c, 'name', v_cr1_n
        ));
    end if;

    select id, code, name into v_p1, v_p1_c, v_p1_n from pumps where farm_id = v_farm and code = 'P-1' limit 1;
    if v_p1 is not null then
        insert into generator_asset_links (
            id, farm_id, generator_equipment_id, asset_type, asset_id, backup_role,
            estimated_load_kw, transfer_priority, notes, linked_by
        ) values (
            '99000000-0000-0000-0000-00000000b132', v_farm, v_gen1, 'pump', v_p1, 'primary',
            11.0, 2, 'DEV DEMO primary irrigation pump backup', v_user
        ) on conflict do nothing;
        v_assets := v_assets || jsonb_build_array(jsonb_build_object(
            'assetType', 'pump', 'assetId', v_p1, 'code', v_p1_c, 'name', v_p1_n
        ));
    end if;

    select id, code, name into v_wu1, v_wu1_c, v_wu1_n from water_units where farm_id = v_farm and is_active = true order by code limit 1;
    if v_wu1 is not null then
        insert into generator_asset_links (
            id, farm_id, generator_equipment_id, asset_type, asset_id, backup_role,
            estimated_load_kw, transfer_priority, notes, linked_by
        ) values (
            '99000000-0000-0000-0000-00000000b133', v_farm, v_gen2, 'water_unit', v_wu1, 'primary',
            8.0, 1, 'DEV DEMO pond aeration backup', v_user
        ) on conflict do nothing;
    end if;

    insert into generator_transfer_drills (
        id, farm_id, generator_equipment_id, drill_at, outcome, transfer_time_sec,
        duration_min, load_tested_kw, fuel_level_before_l, fuel_level_after_l,
        tested_assets, issues_found, notes, recorded_by
    ) values
        (
            '99000000-0000-0000-0000-00000000b141', v_farm, v_gen1, now() - interval '10 days', 'pass', 42,
            30, 25.5, 110, 103.5,
            v_assets, null, 'DEV DEMO clean monthly load-transfer test', v_user
        ),
        (
            '99000000-0000-0000-0000-00000000b142', v_farm, v_gen2, now() - interval '35 days', 'pass_with_issues', 95,
            20, null, null, null,
            '[]'::jsonb, 'DEV DEMO starter battery voltage dip on cold crank', 'DEV DEMO schedule battery check', v_user
        )
    on conflict (id) do nothing;
end $$;

-- ---------------------------------------------------------------------
-- Milestone date estimates (migration 132): demo poultry layer flock
-- and recent aquaculture sampling event
-- ---------------------------------------------------------------------
do $$
declare
    v_farm uuid := 'c0000000-0000-0000-0000-000000000001';
    v_user uuid := 'b0000000-0000-0000-0000-000000000003';
    v_pen  uuid;
    v_flock uuid := '99000000-0000-0000-0000-000000000911';
    v_layer_ver uuid;
    v_cohort uuid := '99000000-0000-0000-0000-000000000411';
begin
    select id into v_pen from livestock_pens where farm_id = v_farm order by code asc limit 1;
    select v.id into v_layer_ver
      from species_profiles p
      join species_profile_versions v on v.species_profile_id = p.id
     where p.organization_id is null and p.code = 'POULTRY_LAYER'
     order by v.version desc limit 1;

    if v_pen is not null and v_layer_ver is not null then
        insert into animal_groups (id, farm_id, code, name, species, pen_id, initial_head, placed_on, hatch_set_on)
        values (v_flock, v_farm, 'LYR-MS-01', 'DEV DEMO Layer Flock (Milestones)', 'poultry', v_pen, 500,
                current_date - 100, current_date - 7)
        on conflict (id) do nothing;

        insert into herd_profile_assignments (id, farm_id, group_id, species_profile_version_id, effective_from, created_by)
        select '99000000-0000-0000-0000-000000000912', v_farm, v_flock, v_layer_ver, current_date - 100, v_user
         where not exists (
             select 1 from herd_profile_assignments where farm_id = v_farm and group_id = v_flock
         );
    end if;

    if exists (
        select 1 from aqua_cohorts c
        join aqua_profile_versions v on v.id = c.aqua_profile_version_id
        join aqua_profiles p on p.id = v.aqua_profile_id
        where c.id = v_cohort and p.code in ('CATFISH', 'BANDENG', 'VANNAMEI')
    ) and not exists (
        select 1 from aqua_cohort_events where cohort_id = v_cohort and event_type = 'sampling'
    ) then
        insert into aqua_cohort_events (id, farm_id, cohort_id, event_at, event_type, count_qty, avg_weight_g, notes, recorded_by)
        values ('99000000-0000-0000-0000-000000000913', v_farm, v_cohort, now() - interval '3 days',
                'sampling', 50, 45.0, 'DEV DEMO recent sampling for target-size estimate', v_user)
        on conflict (id) do nothing;
    end if;
end $$;

-- ---------------------------------------------------------------------
-- Loss sign-off (migration 146): cattle rule on, one death waiting and
-- one approved. A herd of its own keeps the other demo head counts.
-- ---------------------------------------------------------------------
do $$
declare
    v_org      uuid := 'a0000000-0000-0000-0000-000000000001';
    v_farm     uuid := 'c0000000-0000-0000-0000-000000000001';
    v_manager  uuid := 'b0000000-0000-0000-0000-000000000002';
    v_super    uuid := 'b0000000-0000-0000-0000-000000000003';
    v_operator uuid := 'b0000000-0000-0000-0000-000000000004';
    v_herd     uuid := '99000000-0000-0000-0000-000000000921';
    v_waiting  uuid := '99000000-0000-0000-0000-000000000922';
    v_signed   uuid := '99000000-0000-0000-0000-000000000923';
    v_review   uuid := '99000000-0000-0000-0000-000000000925';
    v_pen      uuid;
    v_tz       text;
begin
    select id into v_pen from livestock_pens where farm_id = v_farm order by code asc limit 1;
    select timezone into v_tz from farms where id = v_farm;
    if v_pen is null then
        return;
    end if;

    insert into loss_rules (organization_id, loss_type, enabled, min_quantity, updated_by)
    values (v_org, 'cattle_death', true, 1, v_manager)
    on conflict (organization_id, loss_type) do nothing;

    insert into animal_groups (id, farm_id, code, name, species, pen_id, initial_head)
    values (v_herd, v_farm, 'DMY-LOSS', 'DEV DEMO Cattle (Loss Sign-Off)', 'cattle', v_pen, 6)
    on conflict (id) do nothing;

    insert into livestock_events (id, farm_id, group_id, event_type, head, note, observed_at, recorded_by) values
        (v_waiting, v_farm, v_herd, 'mortality', 1, 'DEV DEMO death waiting for sign-off',
         now() - interval '1 day', v_operator),
        (v_signed, v_farm, v_herd, 'mortality', 1, 'DEV DEMO approved death',
         now() - interval '8 days', v_operator)
    on conflict (id) do nothing;

    insert into loss_reviews (id, farm_id, loss_type, record_id, subject_id, loss_day, quantity, recorded_by)
    select case e.id when v_signed then v_review else '99000000-0000-0000-0000-000000000924'::uuid end,
           v_farm, 'cattle_death', e.id, v_herd, (e.observed_at at time zone v_tz)::date, e.head, e.recorded_by
      from livestock_events e
     where e.id in (v_waiting, v_signed)
    on conflict (loss_type, record_id) do nothing;

    insert into loss_decisions (review_id, farm_id, decision, no_photo_reason, self_signed, decided_by)
    select v_review, v_farm, 'approved', 'DEV DEMO: no camera at the pen', false, v_super
     where exists (select 1 from loss_reviews where id = v_review)
    on conflict (review_id) do nothing;
end $$;

-- ---------------------------------------------------------------------
-- Resistance rotation warning (migration 133): demo veterinary item with MoA group
-- ---------------------------------------------------------------------
do $$
declare
    v_org uuid := 'a0000000-0000-0000-0000-000000000001';
    v_user uuid := 'b0000000-0000-0000-0000-000000000003';
begin
    if exists (select 1 from organizations where id = v_org) then
        insert into inv_items (organization_id, code, name, category, uom_code, mode_of_action_group, created_by)
        values (v_org, 'VET-IVM-DEMO', 'Ivermectin 1%', 'veterinary', 'mL', 'Macrocyclic Lactone (ML)', v_user)
        on conflict do nothing;
    end if;
end $$;

-- Contractor (borongan) jobs, progress logs, sign-off & linked expense
-- (migration 135; record-only, no payments or banking transactions)
-- ---------------------------------------------------------------------
-- The canal job below is measured in metres, a unit the migrations do not define.
insert into uom_definitions (code, name, dimension, base_uom_code, to_base_factor) values
    ('m', 'Metre', 'length', 'mm', 1000)
on conflict do nothing;

insert into contractor_jobs (
    id, farm_id, job_code, contractor_worker_id,
    contractor_code, contractor_name, contractor_company,
    work_type, title, description, target_type,
    planned_quantity, uom_code, agreed_amount_idr, currency,
    start_date, due_date, status, created_by
) values (
    '99000000-0000-0000-0000-000000000951',
    'c0000000-0000-0000-0000-000000000001',
    'BOR-2026-001',
    '99000000-0000-0000-0000-000000000112',
    'W-002', 'Dedi Kurniawan', 'CV Tani Mandiri',
    'clearing',
    'Clearing perimeter firebreak',
    'DEV SEED: outsourced brush clearing along the estate perimeter before dry season.',
    'farm',
    2.500, 'ha', 3500000.00, 'IDR',
    date '2026-03-01', date '2026-03-10', 'open',
    'b0000000-0000-0000-0000-000000000002'
), (
    '99000000-0000-0000-0000-000000000952',
    'c0000000-0000-0000-0000-000000000001',
    'BOR-2026-002',
    '99000000-0000-0000-0000-000000000112',
    'W-002', 'Dedi Kurniawan', 'CV Tani Mandiri',
    'dredging',
    'Drainage canal dredging',
    'DEV SEED: awaiting field photos and supervisor sign-off; agreed amount intentionally NULL.',
    'farm',
    null, null, null, 'IDR',
    date '2026-03-08', date '2026-03-20', 'in_progress',
    'b0000000-0000-0000-0000-000000000003'
) on conflict (id) do nothing;

insert into contractor_job_progress (
    id, farm_id, job_id, progress_date, progress_pct, completed_quantity, note, recorded_by
) values (
    '99000000-0000-0000-0000-000000000961',
    'c0000000-0000-0000-0000-000000000001',
    '99000000-0000-0000-0000-000000000951',
    date '2026-03-04', 50.00, 1.250,
    'DEV SEED: east half cleared and stacked.',
    'b0000000-0000-0000-0000-000000000003'
), (
    '99000000-0000-0000-0000-000000000962',
    'c0000000-0000-0000-0000-000000000001',
    '99000000-0000-0000-0000-000000000951',
    date '2026-03-07', 100.00, 2.500,
    'DEV SEED: full perimeter firebreak cleared.',
    'b0000000-0000-0000-0000-000000000003'
), (
    '99000000-0000-0000-0000-000000000963',
    'c0000000-0000-0000-0000-000000000001',
    '99000000-0000-0000-0000-000000000952',
    date '2026-03-11', 60.00, 72.000,
    'DEV SEED: silt cleared from main outlet; awaiting photos.',
    'b0000000-0000-0000-0000-000000000003'
) on conflict (id) do nothing;

insert into contractor_job_signoffs (
    id, farm_id, job_id, decision, note, no_photo_reason, photo_count, self_signed, decided_by
) values (
    '99000000-0000-0000-0000-000000000971',
    'c0000000-0000-0000-0000-000000000001',
    '99000000-0000-0000-0000-000000000951',
    'approved',
    'DEV SEED: perimeter clearing checked on site and accepted.',
    'DEV SEED: verified on site before photo upload',
    0, false,
    'b0000000-0000-0000-0000-000000000002'
) on conflict (id) do nothing;

update contractor_jobs
   set status = 'signed_off'
 where id = '99000000-0000-0000-0000-000000000951'
   and status = 'open';

insert into farm_expenses (
    id, farm_id, expense_date, category, target_type,
    description, vendor_name, amount_idr, currency,
    receipt_ref, note, recorded_by, contractor_job_id
) values (
    '99000000-0000-0000-0000-000000000981',
    'c0000000-0000-0000-0000-000000000001',
    date '2026-03-08', 'labour', 'farm',
    'BOR-2026-001: Clearing perimeter firebreak', 'CV Tani Mandiri', 3500000.00, 'IDR',
    'KW-BOR-001', 'DEV SEED: linked expense recorded after supervisor sign-off.',
    'b0000000-0000-0000-0000-000000000002',
    '99000000-0000-0000-0000-000000000951'
) on conflict (id) do nothing;

-- Procurement (136-138): one supplier, a part-delivered order, two purchase requests and two stock counts.
do $$
declare
    v_org  uuid := 'a0000000-0000-0000-0000-000000000001';
    v_farm uuid := 'c0000000-0000-0000-0000-000000000001';
    v_user uuid := 'b0000000-0000-0000-0000-000000000003';
    v_item uuid := '99000000-0000-0000-0000-000000009a01';
    v_lot  uuid := '99000000-0000-0000-0000-000000009a21';
    v_bin  uuid := '99000000-0000-0000-0000-000000009a12';
    v_supplier uuid := '99000000-0000-0000-0000-00000000b001';
    v_order    uuid := '99000000-0000-0000-0000-00000000b011';
    v_line     uuid := '99000000-0000-0000-0000-00000000b012';
    v_receipt  uuid := '99000000-0000-0000-0000-00000000b021';
    v_waiting  uuid := '99000000-0000-0000-0000-00000000b022';
    v_request  uuid := '99000000-0000-0000-0000-00000000b031';
    v_approved uuid := '99000000-0000-0000-0000-00000000b032';
    v_posted   uuid := '99000000-0000-0000-0000-00000000b041';
    v_open     uuid := '99000000-0000-0000-0000-00000000b042';
    v_count_line uuid := '99000000-0000-0000-0000-00000000b051';
    v_code text;
    v_uom  text;
    v_lot_code text;
    v_book numeric;
    v_ledger uuid := '99000000-0000-0000-0000-00000000b061';
begin
    if not exists (select 1 from inv_lots where id = v_lot)
       or exists (select 1 from com_counterparties where id = v_supplier) then
        return;
    end if;
    select code, uom_code into v_code, v_uom from inv_items where id = v_item;
    select lot_code into v_lot_code from inv_lots where id = v_lot;

    insert into com_counterparties (id, organization_id, farm_id, code, name, party_kind, notes, created_by)
    values (v_supplier, v_org, v_farm, 'SUP-DEMO', 'DEV DEMO Feed Supplier', 'supplier', 'DEV DEMO', v_user);
    insert into com_orders (id, organization_id, farm_id, order_code, direction, counterparty_id, order_date,
                            expected_date, status, created_by)
    values (v_order, v_org, v_farm, 'PO-DEMO-1', 'purchase', v_supplier, current_date - 7, current_date + 3,
            'partial', v_user);
    insert into com_order_lines (id, organization_id, farm_id, order_id, line_no, product_code, quantity, uom_code,
                                 unit_price_idr, line_total_idr, inv_item_id)
    values (v_line, v_org, v_farm, v_order, 1, v_code, 500, v_uom, 900, 450000, v_item);

    insert into prc_goods_receipts (id, organization_id, farm_id, order_id, delivered_on, delivery_note_no, status,
                                    recorded_by, decided_by, decided_at, no_photo_reason)
    values (v_receipt, v_org, v_farm, v_order, current_date - 4, 'SJ-DEMO-1', 'confirmed', v_user, v_user, now(),
            'DEV DEMO');
    insert into prc_goods_receipt_lines (organization_id, farm_id, receipt_id, order_line_id, accepted_qty,
                                         lot_code, bin_id)
    values (v_org, v_farm, v_receipt, v_line, 200, v_lot_code, v_bin);
    insert into inv_ledger (farm_id, item_id, lot_id, bin_id, movement_type, quantity, reference_type, reference_id,
                            unit_cost_idr, total_cost_idr, recorded_by)
    values (v_farm, v_item, v_lot, v_bin, 'receipt', 200, 'goods_receipt', v_receipt, 900, 180000, v_user);
    insert into prc_goods_receipts (id, organization_id, farm_id, order_id, delivered_on, delivery_note_no,
                                    recorded_by)
    values (v_waiting, v_org, v_farm, v_order, current_date - 1, 'SJ-DEMO-2', v_user);
    insert into prc_goods_receipt_lines (organization_id, farm_id, receipt_id, order_line_id, accepted_qty,
                                         rejected_qty, reject_reason, lot_code, bin_id)
    values (v_org, v_farm, v_waiting, v_line, 100, 10, 'damaged', v_lot_code, v_bin);

    insert into prc_purchase_requests (id, organization_id, farm_id, note, created_by)
    values (v_request, v_org, v_farm, 'DEV DEMO waiting for approval', v_user),
           (v_approved, v_org, v_farm, 'DEV DEMO ready to order', v_user);
    insert into prc_purchase_request_lines (organization_id, farm_id, request_id, inv_item_id, quantity, needed_by)
    values (v_org, v_farm, v_request, v_item, 100, current_date + 14),
           (v_org, v_farm, v_approved, v_item, 250, current_date + 21);
    update prc_purchase_requests set status = 'submitted' where id = v_request;
    update prc_purchase_requests set status = 'approved', decided_by = v_user, decided_at = now()
     where id = v_approved;

    select coalesce(sum(quantity), 0) into v_book from inv_ledger
     where farm_id = v_farm and bin_id = v_bin and lot_id = v_lot;
    insert into inv_stock_counts (id, organization_id, farm_id, bin_id, counted_at, notes, recorded_by)
    values (v_posted, v_org, v_farm, v_bin, now(), 'DEV DEMO posted count', v_user);
    insert into inv_stock_count_lines (id, organization_id, farm_id, count_id, item_id, lot_id, counted_qty)
    values (v_count_line, v_org, v_farm, v_posted, v_item, v_lot, greatest(v_book - 5, 0));
    insert into inv_ledger (id, farm_id, item_id, lot_id, bin_id, movement_type, quantity, reference_type,
                            reference_id, reason, recorded_by)
    values (v_ledger, v_farm, v_item, v_lot, v_bin, 'adjustment', greatest(v_book - 5, 0) - v_book, 'stock_count',
            v_posted, 'DEV DEMO count', v_user);
    insert into inv_stock_count_postings (organization_id, farm_id, line_id, applied, book_qty, correction_qty,
                                          reason, ledger_id)
    values (v_org, v_farm, v_count_line, true, v_book, greatest(v_book - 5, 0) - v_book, 'DEV DEMO count', v_ledger);
    update inv_stock_counts set status = 'posted', decided_by = v_user, decided_at = now() where id = v_posted;

    insert into inv_stock_counts (id, organization_id, farm_id, bin_id, counted_at, notes, recorded_by)
    values (v_open, v_org, v_farm, v_bin, now(), 'DEV DEMO waiting count', v_user);
    insert into inv_stock_count_lines (organization_id, farm_id, count_id, item_id, lot_id, counted_qty)
    values (v_org, v_farm, v_open, v_item, v_lot, greatest(v_book - 12, 0));
end $$;

-- ---------------------------------------------------------------------
-- Sick animal care plans (119): one active case on an animal, one
-- recovering case on a flock. Instructions are demo text, not advice.
-- ---------------------------------------------------------------------
insert into lvs_animals (id, organization_id, farm_id, group_id, tag, sex, created_by) values
    ('99000000-0000-0000-0000-000000000a01', 'a0000000-0000-0000-0000-000000000001',
     'c0000000-0000-0000-0000-000000000001', '00000000-0000-0000-0012-000000000101', 'COW-CARE-01', 'female',
     'b0000000-0000-0000-0000-000000000003')
on conflict do nothing;

insert into lvs_care_cases (id, organization_id, farm_id, animal_id, group_id, condition_name, severity,
                            care_instructions, isolation_required, opened_on, opened_by) values
    ('99000000-0000-0000-0000-000000000a11', 'a0000000-0000-0000-0000-000000000001',
     'c0000000-0000-0000-0000-000000000001', '99000000-0000-0000-0000-000000000a01', null,
     'Sore hind leg (demo)', 'moderate',
     'Keep on dry bedding. Offer water and feed within reach. Tell the supervisor if the cow stops eating.',
     true, current_date - 2, 'b0000000-0000-0000-0000-000000000003'),
    ('99000000-0000-0000-0000-000000000a12', 'a0000000-0000-0000-0000-000000000001',
     'c0000000-0000-0000-0000-000000000001', null, '00000000-0000-0000-0012-000000000102',
     'Low appetite in the flock (demo)', 'mild',
     'Check drinkers twice a day and count birds that do not come to feed.',
     false, current_date - 6, 'b0000000-0000-0000-0000-000000000003')
on conflict do nothing;

insert into lvs_care_case_events (id, care_case_id, farm_id, status, note, recorded_by, recorded_at) values
    ('99000000-0000-0000-0000-000000000a21', '99000000-0000-0000-0000-000000000a11',
     'c0000000-0000-0000-0000-000000000001', 'active', 'Case opened.',
     'b0000000-0000-0000-0000-000000000003', now() - interval '2 days'),
    ('99000000-0000-0000-0000-000000000a22', '99000000-0000-0000-0000-000000000a12',
     'c0000000-0000-0000-0000-000000000001', 'active', 'Case opened.',
     'b0000000-0000-0000-0000-000000000003', now() - interval '6 days'),
    ('99000000-0000-0000-0000-000000000a23', '99000000-0000-0000-0000-000000000a12',
     'c0000000-0000-0000-0000-000000000001', 'recovering', 'Eating again.',
     'b0000000-0000-0000-0000-000000000003', now() - interval '1 day')
on conflict do nothing;

-- Care cues: a demo organization corn profile with a critical stage (not assigned to a batch) and a demo goat
-- profile with a weaning age (not assigned to a herd). PLACEHOLDER values for dev only; no expert has confirmed them.
insert into crop_profiles (id, code, name, category, organization_id) values
    ('99000000-0000-0000-0000-000000000b01', 'CORN_DEMO_STAGES', 'Demo corn', 'annual_row',
     'a0000000-0000-0000-0000-000000000001')
on conflict do nothing;

insert into crop_profile_versions (id, crop_profile_id, version, params, notes) values
    ('99000000-0000-0000-0000-000000000b02', '99000000-0000-0000-0000-000000000b01', 1,
     '{"stages":{"seedling":{"kc":0.40,"irrigation_cutoff":false},"growing":{"kc":1.15,"irrigation_cutoff":false},"silking":{"kc":1.20,"irrigation_cutoff":false},"harvest_ready":{"kc":0.60,"irrigation_cutoff":true}},"lifecycle":["seedling","growing","silking","harvest_ready"],"critical_stages":{"silking":"silking"}}',
     'PLACEHOLDER pending agronomist review')
on conflict do nothing;

insert into species_profiles (id, organization_id, code, name, category, species_key, purpose)
select '99000000-0000-0000-0000-000000000b03', 'a0000000-0000-0000-0000-000000000001', 'GOAT_DEMO_WEANING',
       'Demo goat', category, species_key, purpose
  from species_profiles where organization_id is null and code = 'GOAT'
on conflict do nothing;

insert into species_profile_versions (id, species_profile_id, version, params, notes, tracking_mode, tracking_unit,
                                      uses_feed, feed_mode, harvest_mode, output_types, allowed_event_types,
                                      enabled_calc_modules, gestation_days, oestrous_cycle_days, weaning_age_days)
select '99000000-0000-0000-0000-000000000b04', '99000000-0000-0000-0000-000000000b03', 1, v.params,
       'PLACEHOLDER pending veterinary/husbandry review', v.tracking_mode, v.tracking_unit, v.uses_feed, v.feed_mode,
       v.harvest_mode, v.output_types, v.allowed_event_types, v.enabled_calc_modules, v.gestation_days,
       v.oestrous_cycle_days, 90
  from species_profile_versions v join species_profiles p on p.id = v.species_profile_id
 where p.organization_id is null and p.code = 'GOAT'
 order by v.version desc limit 1
on conflict do nothing;

-- Mother care (143): one dam checked pregnant, one mated and not yet checked, and demo trait values on the demo
-- goat profile. PLACEHOLDER values for dev only; no expert has confirmed them.
insert into lvs_animals (id, organization_id, farm_id, group_id, tag, sex, created_by) values
    ('99000000-0000-0000-0000-000000000c01', 'a0000000-0000-0000-0000-000000000001',
     'c0000000-0000-0000-0000-000000000001', '00000000-0000-0000-0012-000000000101', 'COW-MOTHER-01', 'female',
     'b0000000-0000-0000-0000-000000000003'),
    ('99000000-0000-0000-0000-000000000c02', 'a0000000-0000-0000-0000-000000000001',
     'c0000000-0000-0000-0000-000000000001', '00000000-0000-0000-0012-000000000101', 'COW-MOTHER-02', 'female',
     'b0000000-0000-0000-0000-000000000003')
on conflict do nothing;

insert into lvs_matings (id, farm_id, dam_id, bred_on, method, expected_due_on, recorded_by) values
    ('99000000-0000-0000-0000-000000000c11', 'c0000000-0000-0000-0000-000000000001',
     '99000000-0000-0000-0000-000000000c01', current_date - 270, 'ai', current_date + 13,
     'b0000000-0000-0000-0000-000000000003'),
    ('99000000-0000-0000-0000-000000000c12', 'c0000000-0000-0000-0000-000000000001',
     '99000000-0000-0000-0000-000000000c02', current_date - 19, 'natural', current_date + 264,
     'b0000000-0000-0000-0000-000000000003')
on conflict do nothing;

insert into lvs_pregnancy_checks (id, farm_id, mating_id, checked_on, result, method, note, recorded_by) values
    ('99000000-0000-0000-0000-000000000c21', 'c0000000-0000-0000-0000-000000000001',
     '99000000-0000-0000-0000-000000000c11', current_date - 200, 'pregnant', 'palpation', 'Demo check',
     'b0000000-0000-0000-0000-000000000003')
on conflict do nothing;

insert into species_profile_versions (id, species_profile_id, version, params, notes, tracking_mode, tracking_unit,
                                      uses_feed, feed_mode, harvest_mode, output_types, allowed_event_types,
                                      enabled_calc_modules, gestation_days, oestrous_cycle_days, weaning_age_days,
                                      dry_off_days_before_due, lactation_days, rebreed_after_days)
select '99000000-0000-0000-0000-000000000c31', v.species_profile_id, 2, v.params, v.notes, v.tracking_mode,
       v.tracking_unit, v.uses_feed, v.feed_mode, v.harvest_mode, v.output_types, v.allowed_event_types,
       v.enabled_calc_modules, v.gestation_days, v.oestrous_cycle_days, v.weaning_age_days, 60, 240, 60
  from species_profile_versions v
 where v.id = '99000000-0000-0000-0000-000000000b04'
on conflict do nothing;

-- ---------------------------------------------------------------------
-- Cycle scorecards: targets for the running demo pond, and one harvested pond with its saved card
-- ---------------------------------------------------------------------
do $$
declare
    v_farm   uuid := 'c0000000-0000-0000-0000-000000000001';
    v_user   uuid := 'b0000000-0000-0000-0000-000000000001';
    v_done   uuid := '99000000-0000-0000-0000-000000000412';
    v_prof   uuid;
    v_profile uuid;
begin
    select id, aqua_profile_id into v_prof, v_profile from aqua_profile_versions order by created_at asc limit 1;
    if v_prof is null then
        return;
    end if;

    insert into aqua_cohorts (id, farm_id, water_unit_id, aqua_profile_version_id, code, status, culture_mode,
                              sub_slot_key, start_date, end_date, initial_count, initial_biomass_kg, created_by)
    values (v_done, v_farm, '99000000-0000-0000-0000-000000000402', v_prof, 'AQ-DEMO-00', 'harvested',
            'monoculture', 'default', date '2025-10-01', date '2025-12-30', 5000, 50, v_user)
    on conflict do nothing;

    insert into cycle_targets (id, farm_id, subject_type, subject_id, target_end_on, target_yield_kg,
                               target_survival_pct, target_fcr, target_unit_cost_idr, set_by)
    values ('99000000-0000-0000-0000-000000000901', v_farm, 'aqua_cohort', v_done, date '2025-12-25', 600,
            85, 1.2, 18000, v_user),
           ('99000000-0000-0000-0000-000000000902', v_farm, 'aqua_cohort',
            '99000000-0000-0000-0000-000000000411', date '2026-04-30', 900, 88, 1.15, null, v_user)
    on conflict (id) do nothing;

    insert into cycle_scorecards (id, farm_id, subject_type, subject_id, subject_label, profile_kind, profile_id,
                                  profile_version_id, revision, started_on, ended_on, metrics)
    values ('99000000-0000-0000-0000-000000000911', v_farm, 'aqua_cohort', v_done, 'AQ-DEMO-00', 'aqua',
            v_profile, v_prof, 1, date '2025-10-01', date '2025-12-30',
            '[{"key":"duration_days","planned":86,"actual":91,"diff":5,"verdict":null,"missing":[]},
              {"key":"yield_kg","planned":600,"actual":640,"diff":40,"verdict":"better","missing":[]},
              {"key":"survival_pct","planned":85,"actual":82,"diff":-3,"verdict":"worse","missing":[]},
              {"key":"fcr","planned":1.2,"actual":1.31,"diff":0.11,"verdict":"worse","missing":[]}]'::jsonb)
    on conflict do nothing;
end $$;

-- A closed crop (with a corrected second card) and a closed flock, each with targets
do $$
declare
    v_farm    uuid := 'c0000000-0000-0000-0000-000000000001';
    v_user    uuid := 'b0000000-0000-0000-0000-000000000001';
    v_batch   uuid := '99000000-0000-0000-0000-000000000921';
    v_flock   uuid := '99000000-0000-0000-0000-000000000922';
    v_zone    uuid := 'e0000000-0000-0000-0000-000000000001';
    v_crop_v  uuid;
    v_crop    uuid;
    v_spec_v  uuid := '99000000-0000-0000-0000-000000000b04';
    v_spec    uuid;
    v_pen     uuid := '00000000-0000-0000-0012-000000000001';
begin
    select v.id, v.crop_profile_id into v_crop_v, v_crop
      from crop_profile_versions v join crop_profiles p on p.id = v.crop_profile_id
     where p.organization_id is null and p.code = 'CORN' order by v.version desc limit 1;
    select species_profile_id into v_spec from species_profile_versions where id = v_spec_v;
    if v_crop_v is null or v_spec is null or not exists (select 1 from zones where id = v_zone) then
        return;
    end if;

    insert into batches (id, farm_id, zone_id, subarea_key, crop_profile_version_id, status, start_date, end_date,
                         stage, stage_updated_on)
    values (v_batch, v_farm, v_zone, '', v_crop_v, 'closed', date '2025-05-01', date '2025-08-16',
            (select jsonb_object_keys(params -> 'stages') from crop_profile_versions where id = v_crop_v limit 1),
            date '2025-05-01')
    on conflict do nothing;

    insert into animal_groups (id, farm_id, code, name, species, pen_id, initial_head, placed_on, closed_on,
                               sold_weight_kg)
    values (v_flock, v_farm, 'GT-DONE', 'DEV DEMO Goats (closed)', 'goat', v_pen, 20, date '2025-06-01',
            date '2025-09-30', 640)
    on conflict (id) do nothing;

    insert into livestock_events (id, farm_id, group_id, event_type, head, note, observed_at, recorded_by)
    values ('99000000-0000-0000-0000-000000000923', v_farm, v_flock, 'sale', 20, 'DEV DEMO sale at cycle end',
            timestamptz '2025-09-29 09:00+07', v_user)
    on conflict (id) do nothing;

    insert into cycle_targets (id, farm_id, subject_type, subject_id, target_end_on, target_yield_kg,
                               target_survival_pct, target_fcr, set_by)
    values ('99000000-0000-0000-0000-000000000924', v_farm, 'batch', v_batch, date '2025-08-10', 900,
            null, null, v_user),
           ('99000000-0000-0000-0000-000000000925', v_farm, 'herd', v_flock, date '2025-09-30', 600,
            95, null, v_user)
    on conflict (id) do nothing;

    insert into cycle_scorecards (id, farm_id, subject_type, subject_id, subject_label, profile_kind, profile_id,
                                  profile_version_id, revision, reason, started_on, ended_on, metrics)
    values ('99000000-0000-0000-0000-000000000926', v_farm, 'batch', v_batch, 'CORN', 'crop', v_crop, v_crop_v,
            1, null, date '2025-05-01', date '2025-08-15',
            '[{"key":"duration_days","planned":101,"actual":106,"diff":5,"verdict":null,"missing":[]},
              {"key":"yield_kg","planned":900,"actual":820,"diff":-80,"verdict":"worse","missing":[]}]'::jsonb),
           ('99000000-0000-0000-0000-000000000927', v_farm, 'batch', v_batch, 'CORN', 'crop', v_crop, v_crop_v,
            2, 'A late harvest lot was added', date '2025-05-01', date '2025-08-15',
            '[{"key":"duration_days","planned":101,"actual":106,"diff":5,"verdict":null,"missing":[]},
              {"key":"yield_kg","planned":900,"actual":915,"diff":15,"verdict":"better","missing":[]}]'::jsonb),
           ('99000000-0000-0000-0000-000000000928', v_farm, 'herd', v_flock, 'GT-DONE', 'species', v_spec,
            v_spec_v, 1, null, date '2025-06-01', date '2025-09-30',
            '[{"key":"duration_days","planned":121,"actual":121,"diff":0,"verdict":null,"missing":[]},
              {"key":"yield_kg","planned":600,"actual":640,"diff":40,"verdict":"better","missing":[]},
              {"key":"survival_pct","planned":95,"actual":100,"diff":5,"verdict":"better","missing":[]}]'::jsonb)
    on conflict do nothing;
end $$;

-- Government reference prices (147). Made-up dev figures, not real PIHPS or SP2KP data.
update farms set province_code = '12'
 where id = 'c0000000-0000-0000-0000-000000000001' and province_code is null;

insert into commodity_reference_prices (commodity_code, price_tier, province_code, region_label, price_idr, unit,
                                        effective_date, source_agency, source_variant_id, source_ref)
select code, tier, province, label, price, unit, current_date - age, agency, variant, 'dev seed'
  from (values
        ('RICE', 'retail_traditional', 'NATIONAL', 'Nasional', 15400, 'kg', 1, 'pihps_bi', 'cat_1'),
        ('RICE', 'producer', '12', 'Sumatera Utara', 13100, 'kg', 1, 'pihps_bi', 'cat_1'),
        ('EGG', 'retail_hnt', '12', 'Sumatera Utara', 29500, 'kg', 1, 'kemendag_sp2kp', '25'),
        ('POULTRY_BROILER', 'retail_hnt', '12', 'Sumatera Utara', 38000, 'kg', 1, 'kemendag_sp2kp', '27'),
        ('BEEF_CARCASS', 'retail_hnt', '12', 'Sumatera Utara', 135000, 'kg', 12, 'kemendag_sp2kp', '19'),
        ('CHILI_RED_LARGE', 'wholesale', '12', 'Sumatera Utara', 41000, 'kg', 1, 'pihps_bi', 'com_13'),
        ('CORN', 'retail_hnt', '12', 'Sumatera Utara', 6800, 'kg', 1, 'kemendag_sp2kp', '34'),
        ('BANDENG', 'retail_hnt', '12', 'Sumatera Utara', 34000, 'kg', 1, 'kemendag_sp2kp', '24')
       ) as p(code, tier, province, label, price, unit, age, agency, variant)
on conflict do nothing;

-- ---------------------------------------------------------------------
-- Livestock Parasite Control V1 (148). Dev demo schedule and audit event.
-- ---------------------------------------------------------------------
do $$
declare
    v_farm  uuid := 'c0000000-0000-0000-0000-000000000001';
    v_user  uuid := 'b0000000-0000-0000-0000-000000000001';
    v_group uuid;
begin
    select id into v_group from animal_groups where farm_id = v_farm order by created_at asc limit 1;
    if v_group is null then
        return;
    end if;

    insert into lvs_parasite_schedules (id, farm_id, group_id, enabled, interval_days, due_soon_days, target_note, created_by)
    values ('99000000-0000-0000-0000-000000000951', v_farm, v_group, true, 60, 7,
            'Routine advisory antiparasitic review interval (dev seed)', v_user)
    on conflict (id) do nothing;

    insert into lvs_parasite_cue_events (id, farm_id, group_id, cue_key, action, defer_until, reason, acted_by)
    values ('99000000-0000-0000-0000-000000000952', v_farm, v_group,
            v_farm::text || ':PARASITE_CONTROL_DUE:' || v_group::text,
            'acknowledge', null, 'Reviewed during morning herd walk (dev seed)', v_user)
    on conflict (id) do nothing;
end $$;

-- ---------------------------------------------------------------------
-- Livestock Parasite Control V2 (149). Dev demo seasonal + paddock-move rule version.
-- ---------------------------------------------------------------------
do $$
declare
    v_farm  uuid := 'c0000000-0000-0000-0000-000000000001';
    v_user  uuid := 'b0000000-0000-0000-0000-000000000001';
    v_group uuid;
begin
    select id into v_group from animal_groups where farm_id = v_farm order by created_at asc limit 1;
    if v_group is null then
        return;
    end if;

    insert into lvs_parasite_schedules (
        id, farm_id, group_id, enabled, interval_days, due_soon_days, target_note,
        paddock_move_enabled, paddock_move_offset_days,
        season_enabled, season_start_month, season_start_day, season_end_month, season_end_day, season_label,
        created_by
    )
    values (
        '99000000-0000-0000-0000-000000000953', v_farm, v_group, true, 60, 7,
        'Routine interval + post-move + wet-season review (dev seed)',
        true, 7,
        true, 11, 1, 3, 31, 'Wet season',
        v_user
    )
    on conflict (id) do nothing;
end $$;

-- ---------------------------------------------------------------------
-- Biosecurity gate log (migration 154): three visitors on Farm ALPHA, one still on site
-- ---------------------------------------------------------------------
insert into biosecurity_gate_logs (id, organization_id, farm_id, gate_code, gate_name, visitor_category,
                                   visitor_name, organization_name, vehicle_plate, wheel_dip_verified,
                                   disinfection_method, prior_farm_visited, risk_focus, checked_in_at,
                                   recorded_by, source_client)
select v.id::uuid, f.organization_id, f.id, 'GATE-N', 'North gate', v.category, v.visitor, v.company, v.plate,
       v.dipped, v.method, v.prior_farm, v.risks, now() - v.age, m.user_id, 'web'
  from farms f
  join lateral (select user_id from farm_memberships where farm_id = f.id order by user_id limit 1) m on true
 cross join (values
        ('99000000-0000-0000-0000-000000001540', 'feed_truck', 'DEV DEMO driver', 'DEV DEMO Feed Co',
         'BK 1234 XY', true, 'wheel dip', 'DEV DEMO pig farm', array['ASF'], interval '26 hours'),
        ('99000000-0000-0000-0000-000000001541', 'vet', 'DEV DEMO vet', null::text, null::text, false,
         'footbath', null::text, array['PMK'], interval '3 hours'),
        ('99000000-0000-0000-0000-000000001542', 'buyer', 'DEV DEMO buyer', 'DEV DEMO traders', 'BK 8821 AB',
         false, null::text, null::text, null::text[], interval '1 hour')
       ) as v(id, category, visitor, company, plate, dipped, method, prior_farm, risks, age)
 where f.id = 'c0000000-0000-0000-0000-000000000001'
on conflict (id) do nothing;

insert into biosecurity_gate_checkouts (farm_id, gate_log_id, checked_out_at, recorded_by, source_client)
select farm_id, id, checked_in_at + interval '45 minutes', recorded_by, 'web'
  from biosecurity_gate_logs
 where id in ('99000000-0000-0000-0000-000000001540', '99000000-0000-0000-0000-000000001541')
on conflict (gate_log_id) do nothing;

-- ---------------------------------------------------------------------
-- Access change log (migration 159): memberships above log themselves; these two add a module switch
-- and a farm access change so the audit log shows both kinds
-- ---------------------------------------------------------------------
insert into access_change_logs (id, organization_id, farm_id, entry_type, subject_id, subject, action,
                                old_value, new_value, actor_user_id, created_at)
select v.id::uuid, f.organization_id, case when v.on_farm then f.id end, v.entry_type, f.organization_id,
       v.subject, v.action, v.old_value, v.new_value, m.user_id, now() - v.age
  from farms f
  join lateral (select user_id from farm_memberships where farm_id = f.id order by user_id limit 1) m on true
 cross join (values
        ('99000000-0000-0000-0000-000000001590', false, 'module_change', 'aquaculture', 'enabled',
         'disabled', 'enabled', interval '5 days'),
        ('99000000-0000-0000-0000-000000001591', true, 'team_change', 'DEV DEMO worker', 'access_changed',
         'field_operator (all)', 'field_operator (crop, water)', interval '2 days')
       ) as v(id, on_farm, entry_type, subject, action, old_value, new_value, age)
 where f.id = 'c0000000-0000-0000-0000-000000000001'
on conflict (id) do nothing;

-- ---------------------------------------------------------------------
-- Cohort lineage (160): the demo nursery batch supplied a demo field batch
-- ---------------------------------------------------------------------
insert into cohort_lineage_links (farm_id, child_type, child_id, parent_type, parent_id, note, recorded_by)
select n.farm_id, 'crop_batch', b.id, 'nursery_batch', n.id, 'DEV DEMO transplant',
       'b0000000-0000-0000-0000-000000000003'
  from (select id, farm_id from nursery_batches
         where farm_id = 'c0000000-0000-0000-0000-000000000001' order by sown_on, id limit 1) n
  join lateral (select id from batches where farm_id = n.farm_id order by start_date, id limit 1) b on true
 where not exists (select 1 from cohort_lineage_links where note = 'DEV DEMO transplant');

-- ---------------------------------------------------------------------
-- Bee colonies (161): a stingless bee herd with two first hives, a third
-- one split from the first, honey of one hive and two inspections
-- ---------------------------------------------------------------------
insert into animal_groups (id, farm_id, code, name, species, pen_id, initial_head)
select '99000000-0000-0000-0000-000000001610', p.farm_id, 'BEE-DEMO', 'DEV DEMO stingless bee yard', 'bee', p.id, 2
  from livestock_pens p
 where p.farm_id = 'c0000000-0000-0000-0000-000000000001' and not p.is_quarantine
 order by p.code limit 1
on conflict do nothing;

insert into herd_profile_assignments (farm_id, group_id, species_profile_version_id, effective_from, created_by)
select g.farm_id, g.id, v.id, current_date - 200, 'b0000000-0000-0000-0000-000000000003'
  from animal_groups g
  join species_profiles p on p.code = 'BEE_TRIGONA'
  join species_profile_versions v on v.species_profile_id = p.id and v.version = 1
 where g.id = '99000000-0000-0000-0000-000000001610'
   and not exists (select 1 from herd_profile_assignments a where a.group_id = g.id);

insert into lvs_animals (id, organization_id, farm_id, group_id, tag, sex, birth_date, parent_colony_id, created_by)
select v.id::uuid, 'a0000000-0000-0000-0000-000000000001', 'c0000000-0000-0000-0000-000000000001',
       '99000000-0000-0000-0000-000000001610', v.tag, 'unknown', current_date - v.age, v.parent::uuid,
       'b0000000-0000-0000-0000-000000000003'
  from (values ('99000000-0000-0000-0000-000000001611', 'HIVE-01', 180, null),
               ('99000000-0000-0000-0000-000000001612', 'HIVE-02', 180, null),
               ('99000000-0000-0000-0000-000000001613', 'HIVE-03', 30, '99000000-0000-0000-0000-000000001611')
       ) as v(id, tag, age, parent)
on conflict do nothing;

insert into livestock_events (id, farm_id, group_id, event_type, head, quantity, uom, product, animal_id, note,
                              observed_at, recorded_by) values
    ('99000000-0000-0000-0000-000000001614', 'c0000000-0000-0000-0000-000000000001',
     '99000000-0000-0000-0000-000000001610', 'birth', 1, null, null, null, '99000000-0000-0000-0000-000000001613',
     'DEV DEMO split from HIVE-01', now() - interval '30 days', 'b0000000-0000-0000-0000-000000000003'),
    ('99000000-0000-0000-0000-000000001615', 'c0000000-0000-0000-0000-000000000001',
     '99000000-0000-0000-0000-000000001610', 'output', null, 0.4, 'kg', 'honey',
     '99000000-0000-0000-0000-000000001611', 'DEV DEMO honey', now() - interval '12 days',
     'b0000000-0000-0000-0000-000000000003')
on conflict (id) do nothing;

insert into colony_inspections (id, farm_id, colony_id, inspected_on, queen_seen, brood, stores, temperament,
                                pest_note, recorded_by) values
    ('99000000-0000-0000-0000-000000001616', 'c0000000-0000-0000-0000-000000000001',
     '99000000-0000-0000-0000-000000001611', current_date - 10, true, 'high', 'normal', 'calm', null,
     'b0000000-0000-0000-0000-000000000003'),
    ('99000000-0000-0000-0000-000000001617', 'c0000000-0000-0000-0000-000000000001',
     '99000000-0000-0000-0000-000000001613', current_date - 5, null, 'low', 'low', 'nervous', 'DEV DEMO phorid flies',
     'b0000000-0000-0000-0000-000000000003')
on conflict do nothing;

-- ---------------------------------------------------------------------
-- 13. Crop strata (middle cocoa layer) and polyculture pond water layers
-- ---------------------------------------------------------------------
do $$
declare
    v_farm     uuid := 'c0000000-0000-0000-0000-000000000001';
    v_zone     uuid;
    v_cocoa_v  uuid;
    v_stage    text;
    v_prof_a   uuid;
    v_prof_b   uuid;
begin
    select b.zone_id into v_zone
      from batches b
     where b.farm_id = v_farm and b.subarea_key = '' and b.status = 'active'
     order by b.start_date desc limit 1;

    select v.id into v_cocoa_v
      from crop_profile_versions v
      join crop_profiles p on p.id = v.crop_profile_id
     where p.organization_id is null and p.code = 'COCOA'
     order by v.version desc limit 1;

    if v_zone is not null and v_cocoa_v is not null
       and not exists (select 1 from batches where zone_id = v_zone and subarea_key = 'layer:middle' and status in ('planned', 'active')) then
        select coalesce(
            (select jsonb_array_elements_text(params -> 'lifecycle') from crop_profile_versions where id = v_cocoa_v limit 1),
            'vegetative'
        ) into v_stage;
        insert into batches (id, farm_id, zone_id, subarea_key, stratum, crop_profile_version_id, status, start_date, stage, stage_updated_on, created_by)
        values ('99000000-0000-0000-0000-000000001631', v_farm, v_zone, 'layer:middle', 'middle', v_cocoa_v,
                'active', current_date - 45, v_stage, current_date - 45, 'b0000000-0000-0000-0000-000000000002')
        on conflict do nothing;
    end if;

    select id into v_prof_a from aqua_profile_versions order by created_at asc limit 1;
    select id into v_prof_b from aqua_profile_versions order by created_at desc limit 1;
    if v_prof_a is not null and exists (select 1 from water_units where id = '99000000-0000-0000-0000-000000000402') then
        insert into aqua_cohorts (id, farm_id, water_unit_id, aqua_profile_version_id, code, status, culture_mode,
                                  sub_slot_key, water_layer, start_date, initial_count, initial_biomass_kg, created_by)
        values
            ('99000000-0000-0000-0000-000000001632', v_farm, '99000000-0000-0000-0000-000000000402', v_prof_a,
             'AQ-POLY-SURF', 'active', 'polyculture', 'upper', 'surface', current_date - 20, 1200, 18.0,
             'b0000000-0000-0000-0000-000000000003'),
            ('99000000-0000-0000-0000-000000001633', v_farm, '99000000-0000-0000-0000-000000000402', coalesce(v_prof_b, v_prof_a),
             'AQ-POLY-BOT', 'active', 'polyculture', 'lower', 'bottom', current_date - 20, 800, 12.0,
             'b0000000-0000-0000-0000-000000000003')
        on conflict do nothing;
    end if;
end $$;

-- ---------------------------------------------------------------------
-- Forage (163): the demo dairy herd grazes a paddock with two measurements, a daily need and a minimum to leave
-- ---------------------------------------------------------------------
insert into lvs_grazing (id, farm_id, group_id, block_id, entered_on, recorded_by)
select '99000000-0000-0000-0000-00000000c162', g.farm_id, g.id, 'd0000000-0000-0000-0000-000000000002',
       current_date - 4, 'b0000000-0000-0000-0000-000000000003'
  from animal_groups g
 where g.id = '00000000-0000-0000-0012-000000000101'
on conflict do nothing;

update blocks b
   set min_residual_kg_dm_ha = 600
  from lvs_grazing gr
 where gr.group_id = '00000000-0000-0000-0012-000000000101' and gr.exited_on is null
   and b.id = gr.block_id and b.min_residual_kg_dm_ha is null;

insert into forage_measurements (farm_id, block_id, measured_on, forage_kg_dm_ha, method, note, recorded_by)
select gr.farm_id, gr.block_id, greatest(gr.entered_on, current_date - m.age), m.kg, m.method, 'DEV DEMO measurement',
       'b0000000-0000-0000-0000-000000000003'
  from lvs_grazing gr
 cross join (values (4, 1800, 'visual'), (1, 1500, 'plate_meter')) as m(age, kg, method)
 where gr.group_id = '00000000-0000-0000-0012-000000000101' and gr.exited_on is null
   and not exists (select 1 from forage_measurements where note = 'DEV DEMO measurement')
 order by m.age desc;

insert into herd_forage_needs (farm_id, group_id, effective_from, kg_dm_head_day, source_note, recorded_by)
select g.farm_id, g.id, current_date - 30, 9, 'DEV DEMO figure, not for real use', 'b0000000-0000-0000-0000-000000000002'
  from animal_groups g
 where g.id = '00000000-0000-0000-0012-000000000101'
   and not exists (select 1 from herd_forage_needs where group_id = g.id);

-- DEV DEMO opt-in actuation rule (module iot_actuation stays FALSE and rule stays disabled)
insert into actuation_rules (
    id, organization_id, farm_id, zone_id, name, channel, operator, threshold_value,
    action_type, debounce_sec, cooldown_sec, max_runtime_sec, stale_after_sec,
    require_feedback_check, enabled, created_by
)
select '00000000-0000-0000-0016-000000000001',
       f.organization_id, f.id, z.id,
       'DEV DEMO heat sprinkler (> 45 C)',
       'temp_c', 'gt', 45.0,
       'sprinkler_on', 120, 600, 300, 300,
       true, false, 'b0000000-0000-0000-0000-000000000002'
  from farms f
  join zones z on z.farm_id = f.id
 where not exists (select 1 from actuation_rules where id = '00000000-0000-0000-0016-000000000001')
 limit 1;


-- B2B document pack and labor export (168): a confirmed sale, one delivered sheet,
-- one checked sheet waiting for its delivery note, and one labor-only export batch.
do $$
declare
    v_org     uuid := 'a0000000-0000-0000-0000-000000000001';
    v_farm    uuid := 'c0000000-0000-0000-0000-000000000001';
    v_user    uuid := 'b0000000-0000-0000-0000-000000000003';
    v_manager uuid := 'b0000000-0000-0000-0000-000000000002';
    v_buyer   uuid := '99000000-0000-0000-0000-00000000d001';
    v_order   uuid := '99000000-0000-0000-0000-00000000d011';
    v_lot1    uuid := '99000000-0000-0000-0000-00000000d021';
    v_lot2    uuid := '99000000-0000-0000-0000-00000000d022';
    v_sheet1  uuid := '99000000-0000-0000-0000-00000000d031';
    v_sheet2  uuid := '99000000-0000-0000-0000-00000000d032';
    v_line1   uuid := '99000000-0000-0000-0000-00000000d041';
    v_note    uuid := '99000000-0000-0000-0000-00000000d051';
    v_receipt uuid := '99000000-0000-0000-0000-00000000d061';
    v_batch   uuid := '99000000-0000-0000-0000-00000000d071';
    v_item1   uuid := '99000000-0000-0000-0000-00000000d081';
    v_item2   uuid := '99000000-0000-0000-0000-00000000d082';
    v_worker  uuid := '99000000-0000-0000-0000-000000000111';
begin
    if not exists (select 1 from farms where id = v_farm)
       or not exists (select 1 from crew_workers where id = v_worker)
       or exists (select 1 from com_counterparties where id = v_buyer) then
        return;
    end if;

    insert into com_counterparties (id, organization_id, farm_id, code, name, party_kind, address, notes, created_by)
    values (v_buyer, v_org, v_farm, 'CUS-DEMO', 'DEV DEMO Palm Oil Mill', 'customer',
            'DEV DEMO Jalan Pabrik 1, Riau', 'DEV DEMO', v_manager);
    insert into com_orders (id, organization_id, farm_id, order_code, direction, counterparty_id, order_date,
                            expected_date, status, created_by)
    values (v_order, v_org, v_farm, 'SO-DEMO-1', 'sale', v_buyer, current_date - 2, current_date + 2,
            'confirmed', v_manager);
    insert into com_order_lines (organization_id, farm_id, order_id, line_no, product_code, quantity, uom_code)
    values (v_org, v_farm, v_order, 1, 'FFB', 2000, 'kg');

    insert into trace_lots (id, organization_id, farm_id, lot_code, lot_kind, origin_domain, quantity, uom_code,
                            weight_kg, status, created_by)
    values (v_lot1, v_org, v_farm, 'DEMO-DOC-LOT-1', 'crop_harvest', 'crop', 800, 'kg', 800, 'dispatched', v_user),
           (v_lot2, v_org, v_farm, 'DEMO-DOC-LOT-2', 'crop_harvest', 'crop', 750, 'kg', 750, 'active', v_user);

    insert into com_loading_sheets (id, organization_id, farm_id, sheet_no, order_id, vehicle_plate, driver_name,
                                    seal_number, created_by)
    values (v_sheet1, v_org, v_farm, 'LS-DEMO-1', v_order, 'BM 1234 DE', 'DEV DEMO Driver', 'SEAL-DEMO-1', v_user),
           (v_sheet2, v_org, v_farm, 'LS-DEMO-2', v_order, 'BM 5678 DE', 'DEV DEMO Driver 2', null, v_user);
    insert into com_loading_sheet_lines (id, organization_id, farm_id, sheet_id, line_no, trace_lot_id, quantity,
                                         uom_code, weight_kg, origin_label, created_by)
    values (v_line1, v_org, v_farm, v_sheet1, 1, v_lot1, 800, 'kg', 800, 'DEV DEMO block A1', v_user),
           (gen_random_uuid(), v_org, v_farm, v_sheet2, 1, v_lot2, 750, 'kg', null, 'DEV DEMO block A2', v_user);
    update com_loading_sheets set status = 'checked', checked_by = v_user, checked_at = now() - interval '1 day'
     where id in (v_sheet1, v_sheet2);
    update com_loading_sheets set status = 'issued' where id = v_sheet1;

    insert into com_delivery_notes (id, organization_id, farm_id, note_no, sheet_id, dispatched_at, vehicle_plate,
                                    driver_name, seal_number, created_by)
    values (v_note, v_org, v_farm, 'DN-DEMO-1', v_sheet1, now() - interval '1 day', 'BM 1234 DE',
            'DEV DEMO Driver', 'SEAL-DEMO-1', v_user);
    insert into com_lot_dispatches (organization_id, farm_id, dispatch_code, order_id, trace_lot_id, quantity,
                                    uom_code, weight_kg, dispatched_on, created_by)
    values (v_org, v_farm, 'DN-DEMO-1-1', v_order, v_lot1, 800, 'kg', 800, current_date - 1, v_user);

    insert into com_handover_receipts (id, organization_id, farm_id, receipt_no, sheet_id, delivery_note_id,
                                       received_at, receiver_name, received_weight_kg, signature_client_id,
                                       photo_client_id, created_by)
    values (v_receipt, v_org, v_farm, 'HR-DEMO-1', v_sheet1, v_note, now() - interval '20 hours',
            'DEV DEMO Receiver', null, gen_random_uuid(), gen_random_uuid(), v_user);
    insert into com_handover_proof_waivers (organization_id, farm_id, receipt_id, no_photo_reason, created_by)
    values (v_org, v_farm, v_receipt, 'DEV DEMO', v_user);
    insert into com_handover_receipt_lines (organization_id, farm_id, receipt_id, sheet_line_id, accepted_qty,
                                            rejected_qty, reject_reason, created_by)
    values (v_org, v_farm, v_receipt, v_line1, 790, 10, 'damaged', v_user);

    insert into com_export_batches (id, organization_id, farm_id, batch_code, invoice_count, total_amount_idr,
                                    labor_from, labor_to, labor_worker_count, labor_unpriced_count,
                                    labor_priced_idr, labor_total_idr, approved_by, approved_at, exported_by)
    values (v_batch, v_org, v_farm, 'EXP-LABOR-DEMO', 0, null, date '2026-01-01', date '2026-01-07', 1, 1,
            150000, null, v_manager, now(), v_manager);
    insert into com_export_batch_labor_items (id, organization_id, farm_id, batch_id, worker_id, worker_code,
                                              worker_name, worker_kind, source_type, entry_count, days_present,
                                              half_days, amount_idr, missing_reasons, created_by)
    values (v_item1, v_org, v_farm, v_batch, v_worker, 'W-001', 'Agus Salim', 'employee', 'crew_attendance', 1,
            1, 0, 150000, '{}', v_manager),
           (v_item2, v_org, v_farm, v_batch, v_worker, 'W-001', 'Agus Salim', 'employee', 'crew_piece_entries', 1,
            null, null, null, array['MISSING_PIECE_RATE:DEMO:kg'], v_manager);
    insert into com_export_batch_labor_sources (organization_id, farm_id, batch_id, item_id, source_type,
                                                source_id, amount_idr, created_by)
    values (v_org, v_farm, v_batch, v_item1, 'crew_attendance', '99000000-0000-0000-0000-00000000d0f1',
            150000, v_manager);
end $$;

-- ---------------------------------------------------------------------
-- Power supplies and pump loads (dev), so the Power Limits screen has data
-- ---------------------------------------------------------------------
insert into power_supplies (id, farm_id, code, name, created_by) values
    ('99000000-0000-0000-0000-00000000a001', 'c0000000-0000-0000-0000-000000000001', 'PWR-GRID', 'Grid connection (DEV)', 'b0000000-0000-0000-0000-000000000003'),
    ('99000000-0000-0000-0000-00000000a002', 'c0000000-0000-0000-0000-000000000001', 'PWR-GENSET', 'Backup genset (DEV)', 'b0000000-0000-0000-0000-000000000003')
on conflict do nothing;

insert into power_supply_versions (id, farm_id, power_supply_id, effective_from, max_power_w, created_by) values
    ('99000000-0000-0000-0000-00000000a011', 'c0000000-0000-0000-0000-000000000001', '99000000-0000-0000-0000-00000000a001', date '2026-01-01', 13200, 'b0000000-0000-0000-0000-000000000003'),
    ('99000000-0000-0000-0000-00000000a012', 'c0000000-0000-0000-0000-000000000001', '99000000-0000-0000-0000-00000000a002', date '2026-01-01', 48000, 'b0000000-0000-0000-0000-000000000003')
on conflict do nothing;

insert into pump_power_versions (id, farm_id, pump_id, power_supply_id, effective_from, rated_power_w, created_by)
select v.id::uuid, p.farm_id, p.id, '99000000-0000-0000-0000-00000000a001', date '2026-01-01', v.watts, 'b0000000-0000-0000-0000-000000000003'
  from (values ('99000000-0000-0000-0000-00000000a021', 'f1000000-0000-0000-0000-000000000001', 1500),
               ('99000000-0000-0000-0000-00000000a022', 'f1000000-0000-0000-0000-000000000002', 2200)) as v(id, pump_id, watts)
  join pumps p on p.id = v.pump_id::uuid
on conflict do nothing;
