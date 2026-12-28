-- 089 to 095 rewrote run_input_refs_ref_type_check from a fixed list and dropped three types that 032 and 075 had
-- added. flora.npk runs with a fertilizer credit or nutrient entry, and runs that cite a species profile, failed on
-- insert. Additive: each missing type is put back into whatever list the constraint holds now.
do $$
declare
    t   text;
    def text;
begin
    foreach t in array array['fertilizer_nutrient_credit', 'block_nutrient_entry', 'species_profile_version'] loop
        select pg_get_constraintdef(oid) into def from pg_constraint
         where conrelid = 'run_input_refs'::regclass and conname = 'run_input_refs_ref_type_check';
        if def not like '%''' || t || '''%' then
            execute 'alter table run_input_refs drop constraint run_input_refs_ref_type_check';
            execute 'alter table run_input_refs add constraint run_input_refs_ref_type_check '
                || replace(def, 'ARRAY[', 'ARRAY[' || quote_literal(t) || '::text, ');
        end if;
    end loop;
end $$;
