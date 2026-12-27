do $$ begin
    if coalesce(current_setting('bumi.allow_demo_seed', true), '') <> 'on' then
        raise exception 'demo data refused: set bumi.allow_demo_seed = on, only on a development database';
    end if;
end $$;

-- Repeatable LOCAL DEV seed: Phase 2 report templates and two work orders on farm ALPHA.

insert into field_report_templates (id, organization_id, code, version, kind, name_en, name_id, fields) values
('00000000-0000-0000-0010-000000000001', null, 'PROBLEM', 1, 'report', 'Problem report', 'Laporan masalah',
 '[{"key":"category","type":"choice","required":true,"labelEn":"Category","labelId":"Kategori",
    "options":["pest","disease","leak","damage","other"]},
   {"key":"description","type":"text","required":true,"labelEn":"What happened","labelId":"Apa yang terjadi"},
   {"key":"urgent","type":"boolean","required":false,"labelEn":"Urgent","labelId":"Mendesak"}]'::jsonb),
('00000000-0000-0000-0010-000000000002', null, 'PUMP_CHECK', 1, 'inspection', 'Pump inspection', 'Inspeksi pompa',
 '[{"key":"running","type":"boolean","required":true,"labelEn":"Pump runs","labelId":"Pompa menyala"},
   {"key":"pressureBar","type":"number","required":false,"labelEn":"Pressure (bar)","labelId":"Tekanan (bar)"},
   {"key":"notes","type":"text","required":false,"labelEn":"Notes","labelId":"Catatan"}]'::jsonb)
on conflict do nothing;

-- Version 2 adds Indonesian and English choice labels; version 1 stays, templates are append-only.
insert into field_report_templates (id, organization_id, code, version, kind, name_en, name_id, fields) values
('00000000-0000-0000-0010-000000000011', null, 'PROBLEM', 2, 'report', 'Problem report', 'Laporan masalah',
 '[{"key":"category","type":"choice","required":true,"labelEn":"Category","labelId":"Kategori",
    "options":["pest","disease","leak","damage","other"],
    "optionLabels":{"pest":{"labelEn":"Pest","labelId":"Hama"},
                    "disease":{"labelEn":"Disease","labelId":"Penyakit"},
                    "leak":{"labelEn":"Leak","labelId":"Kebocoran"},
                    "damage":{"labelEn":"Damage","labelId":"Kerusakan"},
                    "other":{"labelEn":"Other","labelId":"Lainnya"}}},
   {"key":"description","type":"text","required":true,"labelEn":"What happened","labelId":"Apa yang terjadi"},
   {"key":"urgent","type":"boolean","required":false,"labelEn":"Urgent","labelId":"Mendesak"}]'::jsonb)
on conflict do nothing;

insert into user_profiles (user_id, display_name) values
('b0000000-0000-0000-0000-000000000001', 'Demo Owner'),
('b0000000-0000-0000-0000-000000000002', 'Demo Manager'),
('b0000000-0000-0000-0000-000000000003', 'Demo Supervisor'),
('b0000000-0000-0000-0000-000000000004', 'Demo Operator')
on conflict (user_id) do nothing;

insert into work_orders (id, farm_id, zone_id, title, description, priority, assigned_to, due_date, created_by) values
('00000000-0000-0000-0010-000000000101', 'c0000000-0000-0000-0000-000000000001',
 'e0000000-0000-0000-0000-000000000002', 'Flush drip lines', 'Open end caps and flush until clear.', 'high',
 'b0000000-0000-0000-0000-000000000004', current_date, 'b0000000-0000-0000-0000-000000000003'),
('00000000-0000-0000-0010-000000000102', 'c0000000-0000-0000-0000-000000000001',
 null, 'Clear access road', null, 'normal',
 null, current_date + 2, 'b0000000-0000-0000-0000-000000000003')
on conflict (id) do nothing;

insert into work_order_checklist_items (id, work_order_id, farm_id, position, label, required) values
('00000000-0000-0000-0010-000000000201', '00000000-0000-0000-0010-000000000101',
 'c0000000-0000-0000-0000-000000000001', 1, 'Close main valve', true),
('00000000-0000-0000-0010-000000000202', '00000000-0000-0000-0010-000000000101',
 'c0000000-0000-0000-0000-000000000001', 2, 'Flush each line', true),
('00000000-0000-0000-0010-000000000203', '00000000-0000-0000-0010-000000000101',
 'c0000000-0000-0000-0000-000000000001', 3, 'Note clogged emitters', false)
on conflict (id) do nothing;
