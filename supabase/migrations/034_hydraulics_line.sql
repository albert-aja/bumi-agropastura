-- Bumi Agropastura F2 part 2 - hydraulics.line@1: nominal line pressure and calc config. Advisory only.
-- The new column is nullable, so this applies on a database that has data (null = unknown: a flow fault is then only a
-- suspicion, see the module).

alter table irrigation_line_attribute_versions
    add column nominal_pressure_kpa numeric(7,1) check (nominal_pressure_kpa > 0);

insert into calc_config_versions (module, version, module_version, effective_from, organization_id, config, notes)
values ('hydraulics.line', 1, 1, '1970-01-01', null,
        '{"q_low":0.8,
          "q_high":1.2,
          "p_low":0.8,
          "p_high":1.2,
          "min_window_min":10,
          "running_flow_fraction":0.05,
          "min_completeness":0.8,
          "max_gap_share":0.05}'::jsonb,
        'PLACEHOLDER thresholds pending review by an irrigation engineer');
