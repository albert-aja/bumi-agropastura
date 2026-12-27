do $$ begin
    if coalesce(current_setting('bumi.allow_demo_seed', true), '') <> 'on' then
        raise exception 'demo data refused: set bumi.allow_demo_seed = on, only on a development database';
    end if;
end $$;

-- flora.npk@1 baseline for the dev zones (elemental kg/ha). Dated more than a year before the 2027 test days so
-- its EC_e is too old for flora.salinity (soil_test_max_age_days 365) while its N/P/K still starts the balance.
insert into soil_tests (id, farm_id, zone_id, sample_date, ec_e_ds_m, available_n_kg_ha, available_p_kg_ha,
                        available_k_kg_ha, organic_n_kg_ha, input_unit, pk_basis, source, quality, notes)
select t.id, t.farm_id, t.zone_id, date '2025-12-01', t.ec, t.n, t.p, t.k, t.org, 'kg_ha', 'elemental', 'manual',
       'estimated', 'dev seed baseline'
  from (values
    ('5e000000-0000-0000-0000-000000000001'::uuid, 'c0000000-0000-0000-0000-000000000001'::uuid,
     'e0000000-0000-0000-0000-000000000001'::uuid, 1.2, 120, 40, 180, 200),
    ('5e000000-0000-0000-0000-000000000002'::uuid, 'c0000000-0000-0000-0000-000000000001'::uuid,
     'e0000000-0000-0000-0000-000000000002'::uuid, 0.8, 90, 25, 140, 150),
    ('5e000000-0000-0000-0000-000000000003'::uuid, 'c0000000-0000-0000-0000-000000000001'::uuid,
     'e0000000-0000-0000-0000-000000000003'::uuid, 1.0, 100, 30, 160, 180),
    ('5e000000-0000-0000-0000-000000000004'::uuid, 'c0000000-0000-0000-0000-000000000002'::uuid,
     'e0000000-0000-0000-0000-000000000004'::uuid, 0.9, 110, 35, 220, 250)
  ) as t(id, farm_id, zone_id, ec, n, p, k, org)
on conflict (id) do nothing;
