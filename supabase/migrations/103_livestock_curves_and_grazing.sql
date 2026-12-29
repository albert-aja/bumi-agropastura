-- =====================================================================
-- 103_livestock_curves_and_grazing.sql
-- PR F: Milk/Egg Production Curves, Target-Weight Sale Planner &
-- Paddock Rest Days.
--   - Adds optional nullable rest_target_days to blocks (paddock default)
--     and lvs_grazing (per-visit override).
--   - Adds optional nullable residual_forage_kg_dm_ha to lvs_grazing
--     (recorded once on exit).
--   - Updates guard_lvs_grazing() so closing an open row may set
--     exited_on and residual_forage_kg_dm_ha strictly once; closed rows
--     and all other columns remain immutable. Zero historical mutations.
-- =====================================================================

alter table blocks
    add column if not exists rest_target_days integer
        check (rest_target_days is null or rest_target_days > 0);

alter table lvs_grazing
    add column if not exists rest_target_days integer
        check (rest_target_days is null or rest_target_days > 0),
    add column if not exists residual_forage_kg_dm_ha numeric(12,2)
        check (residual_forage_kg_dm_ha is null or residual_forage_kg_dm_ha >= 0);

create or replace function guard_lvs_grazing() returns trigger language plpgsql as $$
begin
    if tg_op = 'DELETE' then
        raise exception 'grazing records cannot be deleted' using errcode = '55000';
    end if;
    if old.exited_on is not null
       or to_jsonb(new) - 'exited_on' - 'residual_forage_kg_dm_ha'
          is distinct from to_jsonb(old) - 'exited_on' - 'residual_forage_kg_dm_ha' then
        raise exception 'grazing facts are immutable' using errcode = '55000';
    end if;
    return new;
end $$;

call public.apply_api_policies();
