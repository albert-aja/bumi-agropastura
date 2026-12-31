-- 124_water_network_unified_model.sql: Unified Water-Network Model convergence (PR 1).
-- Non-destructive bridge between operational tables (pumps, manifolds, irrigation_lines, *_links)
-- and GIS hydraulic topology tables (water_sources, hydraulic_nodes, hydraulic_edges).
-- Advisory only: zero pump/valve/actuator control columns or tables.
-- Never invents geometry: unplaced assets keep spatial_asset_id = null.

-- =====================================================================
-- 1. Soft-retire lifecycle status on operational water assets
--    (preserves append-only history and historical FK references)
-- =====================================================================
alter table pumps
    add column if not exists status text not null default 'active'
    check (status in ('planned', 'active', 'inactive', 'retired'));

alter table manifolds
    add column if not exists status text not null default 'active'
    check (status in ('planned', 'active', 'inactive', 'retired'));

alter table irrigation_lines
    add column if not exists status text not null default 'active'
    check (status in ('planned', 'active', 'inactive', 'retired'));

-- Fast lookup of GIS edges projecting a given operational irrigation line
create index if not exists ix_hydraulic_edges_linked_line
    on hydraulic_edges (farm_id, linked_irrigation_line_id)
    where linked_irrigation_line_id is not null;

-- Fast lookup of spatial asset reverse-links on hydraulic tables
create index if not exists ix_hydraulic_nodes_spatial_asset
    on hydraulic_nodes (farm_id, spatial_asset_id)
    where spatial_asset_id is not null;

create index if not exists ix_hydraulic_edges_spatial_asset
    on hydraulic_edges (farm_id, spatial_asset_id)
    where spatial_asset_id is not null;

-- =====================================================================
-- 2. Strict farm-scoped polymorphic link integrity on hydraulic_nodes
--    Ensures a node in Farm A can never link to a row in Farm B even
--    outside the Java service layer.
-- =====================================================================
create or replace function check_hydraulic_node_linked_farm()
returns trigger language plpgsql as $$
declare
    v_found boolean := false;
begin
    if new.linked_table is null and new.linked_id is null then
        return new;
    end if;
    if new.linked_table is null or new.linked_id is null then
        raise exception 'linked_table and linked_id must both be set or both be null'
            using errcode = '23514';
    end if;

    case new.linked_table
        when 'water_sources' then
            select exists(select 1 from water_sources where id = new.linked_id and farm_id = new.farm_id) into v_found;
        when 'pumps' then
            select exists(select 1 from pumps where id = new.linked_id and farm_id = new.farm_id) into v_found;
        when 'manifolds' then
            select exists(select 1 from manifolds where id = new.linked_id and farm_id = new.farm_id) into v_found;
        when 'irrigation_lines' then
            select exists(select 1 from irrigation_lines where id = new.linked_id and farm_id = new.farm_id) into v_found;
        when 'zones' then
            select exists(select 1 from zones where id = new.linked_id and farm_id = new.farm_id) into v_found;
        when 'spatial_assets' then
            select exists(select 1 from spatial_assets where id = new.linked_id and farm_id = new.farm_id) into v_found;
        else
            raise exception 'unsupported linked_table: %', new.linked_table
                using errcode = '23514';
    end case;

    if not v_found then
        raise exception 'linked % (%) does not belong to farm %',
            new.linked_table, new.linked_id, new.farm_id
            using errcode = '23503';
    end if;

    return new;
end $$;

drop trigger if exists trg_hydraulic_nodes_check_linked_farm on hydraulic_nodes;
create trigger trg_hydraulic_nodes_check_linked_farm
    before insert or update of farm_id, linked_table, linked_id on hydraulic_nodes
    for each row execute function check_hydraulic_node_linked_farm();

-- =====================================================================
-- 3. Idempotent backfill: project existing operational pumps, manifolds,
--    and water_sources into hydraulic_nodes (geometry stays NULL until placed).
--    Codes use safe prefixes only when a collision already exists.
-- =====================================================================
insert into hydraulic_nodes (farm_id, node_kind, code, name, linked_table, linked_id, status)
select
    ws.farm_id,
    'water_source',
    case
        when not exists (select 1 from hydraulic_nodes h where h.farm_id = ws.farm_id and h.code = ws.code)
            then ws.code
        else 'WS-' || ws.code || '-' || left(ws.id::text, 6)
    end,
    ws.name,
    'water_sources',
    ws.id,
    case when ws.status = 'seasonal' then 'active' else ws.status end
from water_sources ws
where not exists (
    select 1 from hydraulic_nodes h
     where h.farm_id = ws.farm_id
       and h.linked_table = 'water_sources'
       and h.linked_id = ws.id
)
on conflict do nothing;

insert into hydraulic_nodes (farm_id, node_kind, code, name, linked_table, linked_id, status)
select
    p.farm_id,
    'pump',
    case
        when not exists (select 1 from hydraulic_nodes h where h.farm_id = p.farm_id and h.code = p.code)
            then p.code
        else 'P-' || p.code || '-' || left(p.id::text, 6)
    end,
    p.name,
    'pumps',
    p.id,
    p.status
from pumps p
where not exists (
    select 1 from hydraulic_nodes h
     where h.farm_id = p.farm_id
       and h.linked_table = 'pumps'
       and h.linked_id = p.id
)
on conflict do nothing;

insert into hydraulic_nodes (farm_id, node_kind, code, name, linked_table, linked_id, status)
select
    m.farm_id,
    'manifold',
    case
        when not exists (select 1 from hydraulic_nodes h where h.farm_id = m.farm_id and h.code = m.code)
            then m.code
        else 'M-' || m.code || '-' || left(m.id::text, 6)
    end,
    m.name,
    'manifolds',
    m.id,
    m.status
from manifolds m
where not exists (
    select 1 from hydraulic_nodes h
     where h.farm_id = m.farm_id
       and h.linked_table = 'manifolds'
       and h.linked_id = m.id
)
on conflict do nothing;

-- Backfill zone_intake nodes only for zones already participating in operational zone_irrigation_lines
insert into hydraulic_nodes (farm_id, node_kind, code, name, linked_table, linked_id, status)
select distinct
    z.farm_id,
    'zone_intake',
    case
        when not exists (select 1 from hydraulic_nodes h where h.farm_id = z.farm_id and h.code = 'Z-' || z.code)
            then 'Z-' || z.code
        else 'Z-' || z.code || '-' || left(z.id::text, 6)
    end,
    z.name,
    'zones',
    z.id,
    'active'
from zones z
join zone_irrigation_lines zl on zl.zone_id = z.id and zl.farm_id = z.farm_id
where not exists (
    select 1 from hydraulic_nodes h
     where h.farm_id = z.farm_id
       and h.linked_table = 'zones'
       and h.linked_id = z.id
)
on conflict do nothing;

-- Backfill hydraulic_edges for pump_manifold_links where no edge already connects the two nodes
insert into hydraulic_edges (
    farm_id, code, name, edge_kind, from_node_id, to_node_id, status
)
select
    pml.farm_id,
    'PM-' || left(pml.id::text, 8),
    pn.name || ' -> ' || mn.name,
    'main_line',
    pn.id,
    mn.id,
    'active'
from pump_manifold_links pml
join hydraulic_nodes pn on pn.farm_id = pml.farm_id and pn.linked_table = 'pumps' and pn.linked_id = pml.pump_id
join hydraulic_nodes mn on mn.farm_id = pml.farm_id and mn.linked_table = 'manifolds' and mn.linked_id = pml.manifold_id
where pn.id <> mn.id
  and not exists (
      select 1 from hydraulic_edges e
       where e.farm_id = pml.farm_id
         and e.from_node_id = pn.id
         and e.to_node_id = mn.id
  )
on conflict do nothing;

-- Backfill hydraulic_edges for manifold -> line -> zone links where no edge already links that line & zone
insert into hydraulic_edges (
    farm_id, code, name, edge_kind, from_node_id, to_node_id,
    linked_irrigation_line_id, rated_flow_l_min, allocation_fraction, status
)
select
    zl.farm_id,
    'MLZ-' || left(md5(mll.manifold_id::text || ':' || zl.irrigation_line_id::text || ':' || zl.zone_id::text), 8),
    il.name || ' -> ' || zn.name,
    'lateral_line',
    mn.id,
    zn.id,
    il.id,
    il.flow_rate_l_min,
    zl.allocation_fraction,
    il.status
from zone_irrigation_lines zl
join irrigation_lines il on il.id = zl.irrigation_line_id and il.farm_id = zl.farm_id
join manifold_line_links mll on mll.irrigation_line_id = zl.irrigation_line_id and mll.farm_id = zl.farm_id
join hydraulic_nodes mn on mn.farm_id = zl.farm_id and mn.linked_table = 'manifolds' and mn.linked_id = mll.manifold_id
join hydraulic_nodes zn on zn.farm_id = zl.farm_id and zn.linked_table = 'zones' and zn.linked_id = zl.zone_id
where mn.id <> zn.id
  and not exists (
      select 1 from hydraulic_edges e
       where e.farm_id = zl.farm_id
         and e.from_node_id = mn.id
         and e.to_node_id = zn.id
         and e.linked_irrigation_line_id = il.id
  )
on conflict do nothing;

-- =====================================================================
-- 4. RLS policies: allow supervisor+ for unified topology writes
--    (field_operator+ remains read-only)
-- =====================================================================
do $$
declare
    t text;
begin
    foreach t in array array['water_sources', 'hydraulic_nodes', 'hydraulic_edges']
    loop
        execute format('drop policy if exists %I on %I', t || '_ins', t);
        execute format('drop policy if exists %I on %I', t || '_upd', t);
        execute format('drop policy if exists %I on %I', t || '_del', t);
        execute format('create policy %I on %I for insert with check (auth_has_farm_role(farm_id, ''supervisor''))',
                       t || '_ins', t);
        execute format('create policy %I on %I for update using (auth_has_farm_role(farm_id, ''supervisor'')) with check (auth_has_farm_role(farm_id, ''supervisor''))',
                       t || '_upd', t);
        execute format('create policy %I on %I for delete using (auth_has_farm_role(farm_id, ''supervisor''))',
                       t || '_del', t);
    end loop;
end $$;

call public.apply_api_policies();
