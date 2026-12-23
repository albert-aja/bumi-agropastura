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
