-- A herd costing.batch@1 run cites its animal group. No migration ever allowed that ref type, so every such run
-- failed on insert. Appended to whatever the constraint allows today.
do $$
declare def text;
begin
    select pg_get_constraintdef(oid) into strict def from pg_constraint
     where conrelid = 'run_input_refs'::regclass and conname = 'run_input_refs_ref_type_check';
    if def not like '%''animal_group''%' then
        alter table run_input_refs drop constraint run_input_refs_ref_type_check;
        execute 'alter table run_input_refs add constraint run_input_refs_ref_type_check '
            || replace(def, 'ARRAY[', 'ARRAY[''animal_group''::text, ');
    end if;
end $$;
