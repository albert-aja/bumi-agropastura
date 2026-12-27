do $$ begin
    if coalesce(current_setting('bumi.allow_demo_seed', true), '') <> 'on' then
        raise exception 'demo data refused: set bumi.allow_demo_seed = on, only on a development database';
    end if;
end $$;

-- Bumi Agropastura v1 - LOCAL DEV seed. Repeatable: fixed UUIDs + ON CONFLICT DO NOTHING.
-- Run AFTER supabase/migrations/001_v1_schema.sql (which already seeds the immutable profile versions
-- OIL_PALM, CORN, NAPIER_GRASS, CATTLE, GOAT, clay, loam, sandy and calc config v1).
-- Never run this against production: it creates users with a known dev password.
--
-- Users (password: bumi-dev-123)
--   owner@bumi.test       org owner        -> every farm
--   manager@bumi.test     org manager      -> every farm
--   supervisor@bumi.test  supervisor       -> Farm ALPHA only
--   operator@bumi.test    field_operator   -> Farm ALPHA only
-- Farm BRAVO is invisible to supervisor/operator (tenant/farm isolation demo).
--
-- Demo data on Farm ALPHA, 2026-03-01 .. 2026-03-05:
--   Z-CORN-01   03-03 rainfall MISSING (run -> incomplete); 03-04 irrigation planned but not logged (incomplete)
--   Z-NAPIER-01 03-02 temp_max missing (optional input: run completes, heat check skipped)
--   Z-CORN-02   harvest_ready (irrigation cutoff) but 60 min irrigation logged -> IRRIGATION_AFTER_CUTOFF

do $$
declare
    u record;
    has_email boolean;
    has_pgcrypto boolean;
    pw text := null;
begin
    select exists (select 1 from information_schema.columns
                    where table_schema = 'auth' and table_name = 'users' and column_name = 'email') into has_email;
    select exists (select 1 from pg_proc where proname = 'crypt') into has_pgcrypto;
    if has_pgcrypto then
        begin
            execute $q$select crypt('bumi-dev-123', gen_salt('bf'))$q$ into pw;
        exception when others then
            pw := null;
        end;
    end if;

    for u in select * from (values
        ('b0000000-0000-0000-0000-000000000001'::uuid, 'owner@bumi.test'),
        ('b0000000-0000-0000-0000-000000000002'::uuid, 'manager@bumi.test'),
        ('b0000000-0000-0000-0000-000000000003'::uuid, 'supervisor@bumi.test'),
        ('b0000000-0000-0000-0000-000000000004'::uuid, 'operator@bumi.test')) as v(id, email)
    loop
        if has_email then
            -- Supabase local stack: full GoTrue row + email identity so password sign-in works.
            execute $q$
                insert into auth.users (instance_id, id, aud, role, email, encrypted_password, email_confirmed_at,
                    raw_app_meta_data, raw_user_meta_data, created_at, updated_at,
                    confirmation_token, recovery_token, email_change_token_new, email_change)
                values ('00000000-0000-0000-0000-000000000000', $1, 'authenticated', 'authenticated', $2, $3, now(),
                    '{"provider":"email","providers":["email"]}', '{}', now(), now(), '', '', '', '')
                on conflict (id) do nothing$q$ using u.id, u.email, pw;
            begin
                execute $q$
                    insert into auth.identities (id, user_id, provider_id, identity_data, provider, created_at, updated_at, last_sign_in_at)
                    values (gen_random_uuid(), $1, $1::text, jsonb_build_object('sub', $1::text, 'email', $2), 'email', now(), now(), now())
                    on conflict do nothing$q$ using u.id, u.email;
            exception when others then
                raise notice 'auth.identities not seeded (%): create the user via the Supabase dashboard instead', sqlerrm;
            end;
        else
            insert into auth.users (id) values (u.id) on conflict (id) do nothing;   -- plain Postgres stub
        end if;
    end loop;
end $$;

-- ------------------------------------------------------------------ tenancy

insert into organizations (id, name) values ('a0000000-0000-0000-0000-000000000001', 'Bumi Demo Org')
on conflict (id) do nothing;

insert into organization_memberships (organization_id, user_id, role) values
    ('a0000000-0000-0000-0000-000000000001', 'b0000000-0000-0000-0000-000000000001', 'owner'),
    ('a0000000-0000-0000-0000-000000000001', 'b0000000-0000-0000-0000-000000000002', 'manager'),
    ('a0000000-0000-0000-0000-000000000001', 'b0000000-0000-0000-0000-000000000003', 'supervisor'),
    ('a0000000-0000-0000-0000-000000000001', 'b0000000-0000-0000-0000-000000000004', 'field_operator')
on conflict (organization_id, user_id) do nothing;

insert into farms (id, organization_id, code, name) values
    ('c0000000-0000-0000-0000-000000000001', 'a0000000-0000-0000-0000-000000000001', 'ALPHA', 'Farm Alpha'),
    ('c0000000-0000-0000-0000-000000000002', 'a0000000-0000-0000-0000-000000000001', 'BRAVO', 'Farm Bravo')
on conflict (id) do nothing;

insert into farm_memberships (farm_id, user_id, role) values
    ('c0000000-0000-0000-0000-000000000001', 'b0000000-0000-0000-0000-000000000003', 'supervisor'),
    ('c0000000-0000-0000-0000-000000000001', 'b0000000-0000-0000-0000-000000000004', 'field_operator')
on conflict (farm_id, user_id) do nothing;

-- ------------------------------------------------------------------ blocks and zones

insert into blocks (id, farm_id, code, name, area_m2) values
    ('d0000000-0000-0000-0000-000000000001', 'c0000000-0000-0000-0000-000000000001', 'B-NORTH', 'North block', 3000),
    ('d0000000-0000-0000-0000-000000000002', 'c0000000-0000-0000-0000-000000000001', 'B-SOUTH', 'South block', 4000),
    ('d0000000-0000-0000-0000-000000000003', 'c0000000-0000-0000-0000-000000000002', 'B-EAST',  'East block', 6000)
on conflict (id) do nothing;

insert into zones (id, farm_id, block_id, code, name, zone_type, area_m2, soil_profile_version_id)
select z.id, z.farm_id, z.block_id, z.code, z.name, z.zone_type, z.area_m2, sv.id
  from (values
    ('e0000000-0000-0000-0000-000000000001'::uuid, 'c0000000-0000-0000-0000-000000000001'::uuid, 'd0000000-0000-0000-0000-000000000001'::uuid, 'Z-CORN-01',   'Corn field 1',   'field',   1000, 'loam'),
    ('e0000000-0000-0000-0000-000000000002'::uuid, 'c0000000-0000-0000-0000-000000000001'::uuid, 'd0000000-0000-0000-0000-000000000002'::uuid, 'Z-NAPIER-01', 'Napier forage 1','pasture', 2500, 'sandy'),
    ('e0000000-0000-0000-0000-000000000003'::uuid, 'c0000000-0000-0000-0000-000000000001'::uuid, 'd0000000-0000-0000-0000-000000000002'::uuid, 'Z-CORN-02',   'Corn field 2',   'field',    800, 'clay'),
    ('e0000000-0000-0000-0000-000000000004'::uuid, 'c0000000-0000-0000-0000-000000000002'::uuid, 'd0000000-0000-0000-0000-000000000003'::uuid, 'Z-PALM-01',   'Oil palm block', 'orchard', 5000, 'clay')
  ) as z(id, farm_id, block_id, code, name, zone_type, area_m2, soil_code)
  join soil_profiles sp on sp.code = z.soil_code
  join soil_profile_versions sv on sv.soil_profile_id = sp.id and sv.version = 1
on conflict (id) do nothing;

-- ------------------------------------------------------------------ shared irrigation topology (N:M)

insert into pumps (id, farm_id, code, name, rated_flow_l_min) values
    ('f1000000-0000-0000-0000-000000000001', 'c0000000-0000-0000-0000-000000000001', 'P-1', 'Pump 1', 600),
    ('f1000000-0000-0000-0000-000000000002', 'c0000000-0000-0000-0000-000000000001', 'P-2', 'Pump 2', 300),
    ('f1000000-0000-0000-0000-000000000009', 'c0000000-0000-0000-0000-000000000002', 'P-9', 'Pump 9', 500)
on conflict (id) do nothing;

insert into manifolds (id, farm_id, code, name) values
    ('f2000000-0000-0000-0000-000000000001', 'c0000000-0000-0000-0000-000000000001', 'M-1', 'Manifold 1'),
    ('f2000000-0000-0000-0000-000000000002', 'c0000000-0000-0000-0000-000000000001', 'M-2', 'Manifold 2'),
    ('f2000000-0000-0000-0000-000000000009', 'c0000000-0000-0000-0000-000000000002', 'M-9', 'Manifold 9')
on conflict (id) do nothing;

insert into irrigation_lines (id, farm_id, code, name, flow_rate_l_min) values
    ('f3000000-0000-0000-0000-00000000000a', 'c0000000-0000-0000-0000-000000000001', 'L-A', 'Drip line A',      100),
    ('f3000000-0000-0000-0000-00000000000b', 'c0000000-0000-0000-0000-000000000001', 'L-B', 'Sprinkler line B', 250),
    ('f3000000-0000-0000-0000-00000000000c', 'c0000000-0000-0000-0000-000000000001', 'L-C', 'Drip line C',       80),
    ('f3000000-0000-0000-0000-000000000009', 'c0000000-0000-0000-0000-000000000002', 'L-9', 'Palm line 9',      400)
on conflict (id) do nothing;

-- P-1 feeds M-1 and M-2; M-2 is fed by P-1 and P-2; L-B hangs on both manifolds
insert into pump_manifold_links (farm_id, pump_id, manifold_id) values
    ('c0000000-0000-0000-0000-000000000001', 'f1000000-0000-0000-0000-000000000001', 'f2000000-0000-0000-0000-000000000001'),
    ('c0000000-0000-0000-0000-000000000001', 'f1000000-0000-0000-0000-000000000001', 'f2000000-0000-0000-0000-000000000002'),
    ('c0000000-0000-0000-0000-000000000001', 'f1000000-0000-0000-0000-000000000002', 'f2000000-0000-0000-0000-000000000002'),
    ('c0000000-0000-0000-0000-000000000002', 'f1000000-0000-0000-0000-000000000009', 'f2000000-0000-0000-0000-000000000009')
on conflict (pump_id, manifold_id) do nothing;

insert into manifold_line_links (farm_id, manifold_id, irrigation_line_id) values
    ('c0000000-0000-0000-0000-000000000001', 'f2000000-0000-0000-0000-000000000001', 'f3000000-0000-0000-0000-00000000000a'),
    ('c0000000-0000-0000-0000-000000000001', 'f2000000-0000-0000-0000-000000000001', 'f3000000-0000-0000-0000-00000000000b'),
    ('c0000000-0000-0000-0000-000000000001', 'f2000000-0000-0000-0000-000000000002', 'f3000000-0000-0000-0000-00000000000b'),
    ('c0000000-0000-0000-0000-000000000001', 'f2000000-0000-0000-0000-000000000002', 'f3000000-0000-0000-0000-00000000000c'),
    ('c0000000-0000-0000-0000-000000000002', 'f2000000-0000-0000-0000-000000000009', 'f3000000-0000-0000-0000-000000000009')
on conflict (manifold_id, irrigation_line_id) do nothing;

-- line L-A is shared: 60% to corn 1, 40% to napier 1
insert into zone_irrigation_lines (farm_id, zone_id, irrigation_line_id, allocation_fraction) values
    ('c0000000-0000-0000-0000-000000000001', 'e0000000-0000-0000-0000-000000000001', 'f3000000-0000-0000-0000-00000000000a', 0.6),
    ('c0000000-0000-0000-0000-000000000001', 'e0000000-0000-0000-0000-000000000002', 'f3000000-0000-0000-0000-00000000000a', 0.4),
    ('c0000000-0000-0000-0000-000000000001', 'e0000000-0000-0000-0000-000000000002', 'f3000000-0000-0000-0000-00000000000b', 1.0),
    ('c0000000-0000-0000-0000-000000000001', 'e0000000-0000-0000-0000-000000000003', 'f3000000-0000-0000-0000-00000000000c', 1.0),
    ('c0000000-0000-0000-0000-000000000002', 'e0000000-0000-0000-0000-000000000004', 'f3000000-0000-0000-0000-000000000009', 1.0)
on conflict (zone_id, irrigation_line_id) do nothing;

-- ------------------------------------------------------------------ batches (active + one planned next cycle)

insert into batches (id, farm_id, zone_id, subarea_key, crop_profile_version_id, status, start_date, end_date, stage, stage_updated_on)
select b.id, b.farm_id, b.zone_id, '', cv.id, b.status, b.start_date, b.end_date, b.stage, b.start_date
  from (values
    ('91000000-0000-0000-0000-000000000001'::uuid, 'c0000000-0000-0000-0000-000000000001'::uuid, 'e0000000-0000-0000-0000-000000000001'::uuid, 'CORN',         'active',  date '2026-01-15', date '2026-06-01', 'growing'),
    ('91000000-0000-0000-0000-000000000005'::uuid, 'c0000000-0000-0000-0000-000000000001'::uuid, 'e0000000-0000-0000-0000-000000000001'::uuid, 'CORN',         'planned', date '2026-06-01', null,              'seedling'),
    ('91000000-0000-0000-0000-000000000002'::uuid, 'c0000000-0000-0000-0000-000000000001'::uuid, 'e0000000-0000-0000-0000-000000000002'::uuid, 'NAPIER_GRASS', 'active',  date '2026-02-01', null,              'growing'),
    ('91000000-0000-0000-0000-000000000003'::uuid, 'c0000000-0000-0000-0000-000000000001'::uuid, 'e0000000-0000-0000-0000-000000000003'::uuid, 'CORN',         'active',  date '2025-12-01', null,              'harvest_ready'),
    ('91000000-0000-0000-0000-000000000004'::uuid, 'c0000000-0000-0000-0000-000000000002'::uuid, 'e0000000-0000-0000-0000-000000000004'::uuid, 'OIL_PALM',     'active',  date '2020-01-01', null,              'mature')
  ) as b(id, farm_id, zone_id, crop_code, status, start_date, end_date, stage)
  join crop_profiles cp on cp.code = b.crop_code
  join crop_profile_versions cv on cv.crop_profile_id = cp.id and cv.version = 1
on conflict (id) do nothing;

-- ------------------------------------------------------------------ opening storage baselines (start of 2026-03-01)

insert into storage_baselines (farm_id, zone_id, as_of_date, storage_mm, source, quality, recorded_by) values
    ('c0000000-0000-0000-0000-000000000001', 'e0000000-0000-0000-0000-000000000001', '2026-03-01', 140, 'manual', 'measured', 'b0000000-0000-0000-0000-000000000003'),
    ('c0000000-0000-0000-0000-000000000001', 'e0000000-0000-0000-0000-000000000002', '2026-03-01',  70, 'manual', 'measured', 'b0000000-0000-0000-0000-000000000003'),
    ('c0000000-0000-0000-0000-000000000001', 'e0000000-0000-0000-0000-000000000003', '2026-03-01', 150, 'manual', 'measured', 'b0000000-0000-0000-0000-000000000003'),
    ('c0000000-0000-0000-0000-000000000002', 'e0000000-0000-0000-0000-000000000004', '2026-03-01', 160, 'manual', 'estimated', 'b0000000-0000-0000-0000-000000000002')
on conflict (zone_id, as_of_date) do nothing;

-- ------------------------------------------------------------------ daily readings (NULL value => quality 'missing', never 0)

insert into field_readings (farm_id, zone_id, reading_date, revision, is_current,
        rainfall_mm, rainfall_source, rainfall_quality,
        temp_max_c, temp_max_source, temp_max_quality,
        et0_mm, et0_source, et0_quality, recorded_by)
select z.farm_id, z.id, r.d, 1, true,
       r.rain, 'manual',      case when r.rain is null then 'missing' else 'measured' end,
       r.temp, 'iot_sensor',  case when r.temp is null then 'missing' else 'measured' end,
       r.et0,  'weather_api', case when r.et0  is null then 'missing' else 'imported' end,
       'b0000000-0000-0000-0000-000000000004'
  from (values
    -- Z-CORN-01 (loam)
    ('Z-CORN-01',   date '2026-03-01', 20.0, 31.0, 5.0),
    ('Z-CORN-01',   date '2026-03-02',  0.0, 33.0, 5.5),
    ('Z-CORN-01',   date '2026-03-03', null, 32.0, 5.0),   -- MISSING rainfall -> incomplete run
    ('Z-CORN-01',   date '2026-03-04',  0.0, 34.0, 6.0),
    ('Z-CORN-01',   date '2026-03-05',  0.0, 30.0, 5.0),
    -- Z-NAPIER-01 (sandy)
    ('Z-NAPIER-01', date '2026-03-01',  0.0, 33.0, 5.0),
    ('Z-NAPIER-01', date '2026-03-02',  0.0, null, 5.5),   -- missing temp_max (optional input)
    ('Z-NAPIER-01', date '2026-03-03', 12.0, 30.0, 4.0),
    -- Z-CORN-02 (clay, harvest_ready)
    ('Z-CORN-02',   date '2026-03-01',  0.0, 32.0, 5.0),
    ('Z-CORN-02',   date '2026-03-02',  0.0, 33.0, 5.0),
    -- Z-PALM-01 (clay, other farm)
    ('Z-PALM-01',   date '2026-03-01',  3.0, 31.0, 4.5),
    ('Z-PALM-01',   date '2026-03-02',  0.0, 32.0, 4.5)
  ) as r(zone_code, d, rain, temp, et0)
  join zones z on z.code = r.zone_code
on conflict (zone_id, reading_date, revision) do nothing;

-- ------------------------------------------------------------------ planned vs actual irrigation

insert into irrigation_plans (id, farm_id, zone_id, irrigation_line_id, plan_date, planned_depth_mm, note, created_by) values
    ('92000000-0000-0000-0000-000000000001', 'c0000000-0000-0000-0000-000000000001', 'e0000000-0000-0000-0000-000000000001', 'f3000000-0000-0000-0000-00000000000a', '2026-03-02', 10, 'planned top-up', 'b0000000-0000-0000-0000-000000000003'),
    ('92000000-0000-0000-0000-000000000002', 'c0000000-0000-0000-0000-000000000001', 'e0000000-0000-0000-0000-000000000001', 'f3000000-0000-0000-0000-00000000000a', '2026-03-04',  8, 'planned but NOT logged -> run incomplete', 'b0000000-0000-0000-0000-000000000003'),
    ('92000000-0000-0000-0000-000000000003', 'c0000000-0000-0000-0000-000000000001', 'e0000000-0000-0000-0000-000000000002', 'f3000000-0000-0000-0000-00000000000b', '2026-03-01', 12, 'forage top-up', 'b0000000-0000-0000-0000-000000000003')
on conflict (id) do nothing;

insert into irrigation_events (id, farm_id, zone_id, irrigation_line_id, plan_id, event_date, duration_min, volume_l, source, quality, recorded_by) values
    -- no meter: 100 L/min * 60 min * 0.6 share / 1000 m2 = 3.6 mm (under plan 10 mm -> deviation info)
    ('93000000-0000-0000-0000-000000000001', 'c0000000-0000-0000-0000-000000000001', 'e0000000-0000-0000-0000-000000000001', 'f3000000-0000-0000-0000-00000000000a', '92000000-0000-0000-0000-000000000001', '2026-03-02', 60, null, 'manual', 'measured', 'b0000000-0000-0000-0000-000000000004'),
    -- metered: 30 000 L / 2500 m2 = 12 mm (matches plan)
    ('93000000-0000-0000-0000-000000000002', 'c0000000-0000-0000-0000-000000000001', 'e0000000-0000-0000-0000-000000000002', 'f3000000-0000-0000-0000-00000000000b', '92000000-0000-0000-0000-000000000003', '2026-03-01', 120, 30000, 'iot_sensor', 'measured', 'b0000000-0000-0000-0000-000000000004'),
    -- harvest_ready zone: irrigation logged anyway -> IRRIGATION_AFTER_CUTOFF, not counted
    ('93000000-0000-0000-0000-000000000003', 'c0000000-0000-0000-0000-000000000001', 'e0000000-0000-0000-0000-000000000003', 'f3000000-0000-0000-0000-00000000000c', null, '2026-03-01', 60, null, 'manual', 'measured', 'b0000000-0000-0000-0000-000000000004')
on conflict (id) do nothing;
