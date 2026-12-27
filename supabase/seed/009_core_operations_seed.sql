do $$ begin
    if coalesce(current_setting('bumi.allow_demo_seed', true), '') <> 'on' then
        raise exception 'demo data refused: set bumi.allow_demo_seed = on, only on a development database';
    end if;
end $$;

-- Repeatable LOCAL DEV seed: pens and animal groups on farm ALPHA.
insert into livestock_pens (id, farm_id, code, name, is_quarantine) values
('00000000-0000-0000-0012-000000000001', 'c0000000-0000-0000-0000-000000000001', 'P1', 'Barn 1', false),
('00000000-0000-0000-0012-000000000002', 'c0000000-0000-0000-0000-000000000001', 'Q1', 'Quarantine pen', true),
('00000000-0000-0000-0012-000000000003', 'c0000000-0000-0000-0000-000000000001', 'P2', 'Barn 2', false)
on conflict (id) do nothing;

insert into animal_groups (id, farm_id, code, name, species, pen_id, initial_head) values
('00000000-0000-0000-0012-000000000101', 'c0000000-0000-0000-0000-000000000001', 'DAIRY-A', 'Dairy herd A', 'cattle',
 '00000000-0000-0000-0012-000000000001', 10),
('00000000-0000-0000-0012-000000000102', 'c0000000-0000-0000-0000-000000000001', 'LAYER-1', 'Layer flock 1', 'poultry',
 '00000000-0000-0000-0012-000000000003', 200)
on conflict (id) do nothing;

-- areas and a group weighing so the stocking check of the dev pens is complete (fauna.stocking@1)
update livestock_pens set area_m2 = 60 where id = '00000000-0000-0000-0012-000000000001' and area_m2 is null;
update livestock_pens set area_m2 = 20 where id = '00000000-0000-0000-0012-000000000002' and area_m2 is null;
update livestock_pens set area_m2 = 20 where id = '00000000-0000-0000-0012-000000000003' and area_m2 is null;

-- average kg per head of 20 birds weighed out of the flock
insert into livestock_events (id, farm_id, group_id, event_type, head, quantity, uom, observed_at, recorded_by) values
('00000000-0000-0000-0012-000000000201', 'c0000000-0000-0000-0000-000000000001',
 '00000000-0000-0000-0012-000000000102', 'weighing', 20, 1.8, 'kg', '2026-01-02T01:00:00Z',
 'b0000000-0000-0000-0000-000000000003')
on conflict (id) do nothing;
