-- Phase 3 bridge infrastructure: hydraulic link uniqueness, outbox consumption ledger, org-scoped calc config.
-- 036 (weather), 037 (unify ops) and 038 (phase 1 hardening) are taken by other branches.

-- 1. A pump, manifold, water source or zone appears at most once on the hydraulic network of a farm.
--    hydraulic_edges.linked_irrigation_line_id stays non-unique: one line spans several edges.

-- Backfill from explicit data only (codes and link tables), never from geometry; a row with more than one
-- candidate stays unlinked.
update hydraulic_nodes n set linked_table = x.t, linked_id = x.id
  from (select farm_id, 'pumps'::text as t, 'pump'::text as kind, id, code from pumps
        union all select farm_id, 'manifolds', 'manifold', id, code from manifolds) x
 where n.linked_table is null and x.farm_id = n.farm_id and x.kind = n.node_kind
   and n.code in (x.code, 'HN-' || x.code)
   and not exists (select 1 from hydraulic_nodes o
                    where o.farm_id = n.farm_id and o.linked_table = x.t and o.linked_id = x.id)
   and (select count(*) from hydraulic_nodes o
         where o.farm_id = n.farm_id and o.node_kind = x.kind and o.linked_table is null
           and o.code in (x.code, 'HN-' || x.code)) = 1;

update hydraulic_edges e set linked_irrigation_line_id = c.line_id
  from (select e2.id, (array_agg(ml.irrigation_line_id))[1] as line_id
          from hydraulic_edges e2
          join hydraulic_nodes f on f.id = e2.from_node_id and f.linked_table = 'manifolds'
          join hydraulic_nodes t on t.id = e2.to_node_id and t.linked_table = 'zones'
          join manifold_line_links ml on ml.farm_id = e2.farm_id and ml.manifold_id = f.linked_id
          join zone_irrigation_lines zl on zl.farm_id = e2.farm_id and zl.zone_id = t.linked_id
                                       and zl.irrigation_line_id = ml.irrigation_line_id
         where e2.linked_irrigation_line_id is null
         group by e2.id
        having count(*) = 1) c
 where e.id = c.id;

create unique index ux_hydraulic_nodes_linked on hydraulic_nodes (farm_id, linked_table, linked_id)
    where linked_table is not null and linked_id is not null;

-- 2. Outbox: the columns it was missing, and the record of which consumer already handled which event.
alter table domain_events_outbox add column last_error text;
alter table domain_events_outbox add column idempotency_key text;
create unique index ux_outbox_idempotency on domain_events_outbox (organization_id, idempotency_key)
    where idempotency_key is not null;

create table domain_event_consumptions (
    event_id     uuid not null references domain_events_outbox(id),
    consumer_key text not null,
    processed_at timestamptz not null default now(),
    primary key (event_id, consumer_key)
);
-- backend only: row level security on and no policy at all
alter table domain_event_consumptions enable row level security;

-- A job that stored nothing (unchanged intraday result) still confirms the stored one.
create index ix_calc_jobs_confirmed on calc_jobs (module_key, subject_id, period_date, finished_at desc)
    where status = 'done' and run_id is null;

-- 3. Config versions are numbered per organization; the global rows (organization_id null) are one scope.
alter table calc_config_versions drop constraint calc_config_versions_module_version_key;
create unique index ux_calc_config_org_version on calc_config_versions
    (module, coalesce(organization_id, '00000000-0000-0000-0000-000000000000'::uuid), version);
