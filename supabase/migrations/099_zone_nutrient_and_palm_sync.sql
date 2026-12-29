-- =====================================================================
-- 099_zone_nutrient_and_palm_sync.sql
-- Quick Wins PR B:
--   1. Optional zone_id on block_nutrient_entries (validated against block_id)
--      so flora.npk@1 can credit 100% of an entry to a specific zone instead
--      of splitting proportionally across the block when zone_id is set.
--   2. Read-only current_block_palm_counts view deriving effective palm count
--      from append-only plantation_palm_counts without mutating historical
--      stand snapshots or overwriting blocks.palm_count.
-- =====================================================================

-- 1. Optional zone targeting on block_nutrient_entries
alter table block_nutrient_entries
    add column if not exists zone_id uuid;

alter table block_nutrient_entries
    drop constraint if exists fk_block_nutrient_entries_zone_farm;

alter table block_nutrient_entries
    add constraint fk_block_nutrient_entries_zone_farm
    foreign key (zone_id, farm_id) references zones(id, farm_id);

create index if not exists ix_block_nutrient_entries_zone
    on block_nutrient_entries (farm_id, zone_id, entry_date)
    where zone_id is not null;

create or replace function guard_block_nutrient_entry_zone()
returns trigger language plpgsql as $$
declare
    v_zone_block_id uuid;
begin
    if new.zone_id is null then
        return new;
    end if;
    select block_id into v_zone_block_id
      from zones
     where id = new.zone_id and farm_id = new.farm_id;
    if not found then
        raise exception 'zone % does not belong to farm %', new.zone_id, new.farm_id
            using errcode = '23503';
    end if;
    if v_zone_block_id is distinct from new.block_id then
        raise exception 'zone % does not belong to block %', new.zone_id, new.block_id
            using errcode = '23514';
    end if;
    return new;
end $$;

drop trigger if exists trg_block_nutrient_entries_zone_block on block_nutrient_entries;
create trigger trg_block_nutrient_entries_zone_block
    before insert on block_nutrient_entries
    for each row execute function guard_block_nutrient_entry_zone();

-- 2. Read-only effective palm count rollup per block from plantation_palm_counts
create or replace view current_block_palm_counts as
select
    b.farm_id,
    b.id as block_id,
    count(s.id)::int as stand_count,
    case
        when count(s.id) > 0 then sum(greatest(0, s.initial_palm_count + coalesce(pc.delta_sum, 0)))::int
        else null
    end as stand_palm_count,
    max(pc.last_counted_on) as last_counted_on,
    b.palm_count as manual_palm_count,
    case
        when count(s.id) > 0 then sum(greatest(0, s.initial_palm_count + coalesce(pc.delta_sum, 0)))::int
        else b.palm_count
    end as effective_palm_count
from blocks b
left join plantation_stands s
    on s.farm_id = b.farm_id
   and s.block_id = b.id
   and s.status <> 'cleared'
left join lateral (
    select
        sum(c.delta_count) as delta_sum,
        max(c.counted_on) as last_counted_on
    from plantation_palm_counts c
    where c.stand_id = s.id
      and c.farm_id = s.farm_id
) pc on true
group by b.farm_id, b.id, b.palm_count;

grant select on current_block_palm_counts to authenticated;

call public.apply_api_policies();
