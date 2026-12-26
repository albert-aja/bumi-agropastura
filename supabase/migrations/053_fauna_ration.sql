-- =====================================================================
-- 053_fauna_ration.sql
-- Herd ration and feed efficiency (fauna.ration@1). Config only: subject_type 'herd' is already allowed.
-- 043 belongs to Phase 4C (flora NPK), 046-049 to other branches.
-- =====================================================================

-- =====================================================================
-- PLACEHOLDER DEFAULTS PENDING VETERINARY / NUTRITIONIST REVIEW
-- Heat intake factors, appetite ratios, feed runway days and FCR limits below are placeholders, not advice.
-- Organisations override them with their own config versions. 'fish' and 'other' are deliberately absent:
-- their herds are reported incomplete. Every alert is an operational advisory, never a diagnosis.
-- =====================================================================
insert into calc_config_versions (module, version, module_version, effective_from, organization_id, config, notes)
values
('fauna.ration', 1, 1, '1970-01-01', null, '{
  "appetite_window_days": 5,
  "appetite_consecutive_days": 3,
  "appetite_drop_ratio": 0.80,
  "thi_mild_intake_factor": 0.90,
  "thi_critical_intake_factor": 0.75,
  "feed_runway_warn_days": 7,
  "feed_runway_critical_days": 3,
  "fcr_window_days": 30,
  "fcr_min_span_days": 14,
  "species_max_fcr": {
    "cattle": 8.5,
    "buffalo": 9.0,
    "goat": 7.5,
    "sheep": 7.0,
    "pig": 3.5,
    "poultry": 2.0
  }
}'::jsonb, 'PLACEHOLDER ration and FCR limits pending veterinary/nutritionist review');

-- A ration run cites the pen THI result it used: input ref type 'prior_result'. Appended to whatever the constraint
-- allows today instead of restating the list, so types added by other branches survive.
do $$
declare def text;
begin
    select pg_get_constraintdef(oid) into strict def from pg_constraint
     where conrelid = 'run_input_refs'::regclass and conname = 'run_input_refs_ref_type_check';
    if def not like '%''prior_result''%' then
        alter table run_input_refs drop constraint run_input_refs_ref_type_check;
        execute 'alter table run_input_refs add constraint run_input_refs_ref_type_check '
            || replace(def, 'ARRAY[', 'ARRAY[''prior_result''::text, ');
    end if;
end $$;
