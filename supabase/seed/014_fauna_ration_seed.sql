do $$ begin
    if coalesce(current_setting('bumi.allow_demo_seed', true), '') <> 'on' then
        raise exception 'demo data refused: set bumi.allow_demo_seed = on, only on a development database';
    end if;
end $$;

-- Repeatable LOCAL DEV seed: a feed item with stock, a ration plan and recent feedings for DAIRY-A (fauna.ration@1).
insert into inv_warehouses (id, organization_id, farm_id, code, name, created_by)
select '00000000-0000-0000-0013-000000000001', organization_id, id, 'WH-FEED', 'Feed shed',
       'b0000000-0000-0000-0000-000000000003'
from farms where id = 'c0000000-0000-0000-0000-000000000001'
on conflict do nothing;

insert into inv_bins (id, warehouse_id, farm_id, code, created_by) values
('00000000-0000-0000-0013-000000000002', '00000000-0000-0000-0013-000000000001',
 'c0000000-0000-0000-0000-000000000001', 'F1', 'b0000000-0000-0000-0000-000000000003')
on conflict do nothing;

insert into inv_items (id, organization_id, code, name, category, uom_code, created_by)
select '00000000-0000-0000-0013-000000000003', organization_id, 'FEED-DAIRY', 'Dairy feed mix', 'feed', 'kg',
       'b0000000-0000-0000-0000-000000000003'
from farms where id = 'c0000000-0000-0000-0000-000000000001'
on conflict do nothing;

insert into inv_lots (id, organization_id, farm_id, item_id, lot_code, created_by)
select '00000000-0000-0000-0013-000000000004', organization_id, id, '00000000-0000-0000-0013-000000000003',
       'DEV-1', 'b0000000-0000-0000-0000-000000000003'
from farms where id = 'c0000000-0000-0000-0000-000000000001'
on conflict do nothing;

insert into inv_ledger (id, farm_id, item_id, lot_id, bin_id, movement_type, quantity, recorded_by) values
('00000000-0000-0000-0013-000000000005', 'c0000000-0000-0000-0000-000000000001',
 '00000000-0000-0000-0013-000000000003', '00000000-0000-0000-0013-000000000004',
 '00000000-0000-0000-0013-000000000002', 'receipt', 2000, 'b0000000-0000-0000-0000-000000000003')
on conflict (id) do nothing;

insert into lvs_ration_plans (id, farm_id, group_id, item_id, kg_per_head_day, valid_from, created_by) values
('00000000-0000-0000-0013-000000000006', 'c0000000-0000-0000-0000-000000000001',
 '00000000-0000-0000-0012-000000000101', '00000000-0000-0000-0013-000000000003', 8, '2026-01-01',
 'b0000000-0000-0000-0000-000000000003')
on conflict (id) do nothing;

-- one feeding per day for the 5 days before today (farm time); the id carries the day, so a later run only adds days
insert into livestock_events (id, farm_id, group_id, event_type, head, quantity, uom, item, item_id, observed_at,
                              recorded_by)
select md5('dev-feeding-' || d.day)::uuid, f.id, '00000000-0000-0000-0012-000000000101', 'feeding', 10, 80, 'kg',
       'Dairy feed mix', '00000000-0000-0000-0013-000000000003',
       (d.day + time '07:00') at time zone f.timezone, 'b0000000-0000-0000-0000-000000000003'
from farms f
cross join lateral (select (now() at time zone f.timezone)::date - n as day from generate_series(1, 5) n) d
where f.id = 'c0000000-0000-0000-0000-000000000001'
on conflict (id) do nothing;
