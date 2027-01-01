-- =====================================================================
-- 158_retire_bioconversion_113.sql
-- The 113 catalogue and lot tables are superseded by 114. Their routes are
-- gone; the rows stay readable as history and every write is refused.
-- =====================================================================

do $$
declare t text;
begin
    foreach t in array array['bioconversion_substrate_profiles', 'bioconversion_substrate_profile_versions',
                             'bioconversion_lots', 'bioconversion_lot_outputs']
    loop
        execute format('create trigger trg_%s_retired before insert or update or delete on %I'
                       || ' for each statement execute function forbid_mutation()', t, t);
    end loop;
end $$;
