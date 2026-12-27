do $$ begin
    if coalesce(current_setting('bumi.allow_demo_seed', true), '') <> 'on' then
        raise exception 'demo data refused: set bumi.allow_demo_seed = on, only on a development database';
    end if;
end $$;

-- Repeatable LOCAL DEV seed: equipment and one facility on farm ALPHA.
insert into equipment (id, farm_id, code, name, category, location, initial_hours) values
('00000000-0000-0000-0020-000000000001', 'c0000000-0000-0000-0000-000000000001', 'TR-01', 'Tractor 1', 'tractor', 'Main shed', 1200),
('00000000-0000-0000-0020-000000000002', 'c0000000-0000-0000-0000-000000000001', 'WH-01', 'Feed store', 'facility', 'Barn 1', 0)
on conflict (id) do nothing;
