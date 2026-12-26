-- =====================================================================
-- 061_flora_npk_ledger.sql
-- Connects flora.npk@1 to the block fertilizer ledger (058-060):
--   1. Re-appends flora.npk run_input_refs types (052 overwrites the check constraint on fresh DBs).
--   2. Allows confirming a NULL pk_unit once on block_nutrient_entries and fertilizer_nutrient_credits.
-- =====================================================================

do $$
declare
    def text;
    t text;
begin
    foreach t in array array['prior_result', 'water_balance_snapshot', 'fertilizer_nutrient_credit', 'block_nutrient_entry']
    loop
        select pg_get_constraintdef(oid) into strict def from pg_constraint
         where conrelid = 'run_input_refs'::regclass and conname = 'run_input_refs_ref_type_check';
        if def not like '%' || quote_literal(t) || '%' then
            alter table run_input_refs drop constraint run_input_refs_ref_type_check;
            execute 'alter table run_input_refs add constraint run_input_refs_ref_type_check '
                || replace(def, 'ARRAY[', 'ARRAY[' || quote_literal(t) || '::text, ');
        end if;
    end loop;
end $$;

create function guard_pk_unit_confirm() returns trigger language plpgsql as $$
begin
    if tg_op = 'UPDATE' and old.pk_unit is null and new.pk_unit in ('element', 'oxide')
       and to_jsonb(new) - 'pk_unit' is not distinct from to_jsonb(old) - 'pk_unit' then
        return new;
    end if;
    raise exception '% on % is not allowed (append-only, confirming null pk_unit once only)', tg_op, tg_table_name
        using errcode = '55000';
end $$;

drop trigger trg_block_nutrient_entries_append_only on block_nutrient_entries;
create trigger trg_block_nutrient_entries_append_only
    before update or delete on block_nutrient_entries
    for each row execute function guard_pk_unit_confirm();

drop trigger trg_fertilizer_nutrient_credits_append_only on fertilizer_nutrient_credits;
create trigger trg_fertilizer_nutrient_credits_append_only
    before update or delete on fertilizer_nutrient_credits
    for each row execute function guard_pk_unit_confirm();
