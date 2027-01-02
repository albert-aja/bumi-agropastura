-- =====================================================================
-- 165_iot_actuation.sql
-- Opt-in remote & automated actuation (iot_actuation, default FALSE).
--
-- Strictly isolated from existing advisory-only flows:
--   * Module switch defaults to false in seed_default_org_modules() and
--     for all existing organizations.
--   * All command, ACK/event, and rule-evaluation tables are append-only
--     via forbid_mutation(), separate from telemetry_readings.
--   * Missing/stale/simulated readings never trigger auto-rules (NULL
--     stays NULL, never coerced to 0).
--   * Fail-safe interlocks (debounce, cooldown, max runtime <= 3600s,
--     emergency stop, PHI/quarantine hold checks) are enforced in Java
--     and recorded immutably.
-- =====================================================================

-- ---------------------------------------------------------------------
-- 1. Opt-in module flag (default false)
-- ---------------------------------------------------------------------
alter table org_module_configs drop constraint org_module_configs_module_key_check;
alter table org_module_configs add constraint org_module_configs_module_key_check check (module_key in (
    'crop_plantation', 'horticulture_hydroponics', 'livestock', 'water_iot',
    'field_ops', 'inventory', 'health_biosecurity',
    'post_production', 'commerce_b2b', 'ag_business', 'aquaculture',
    'bioconversion_substrate', 'iot_actuation'));

create or replace function seed_default_org_modules()
returns trigger language plpgsql security definer set search_path = public as $$
begin
    insert into org_module_configs (organization_id, module_key, enabled)
    values
        (new.id, 'crop_plantation',          true),
        (new.id, 'horticulture_hydroponics', true),
        (new.id, 'livestock',                true),
        (new.id, 'water_iot',                true),
        (new.id, 'field_ops',                true),
        (new.id, 'inventory',                true),
        (new.id, 'health_biosecurity',       true),
        (new.id, 'ag_business',              true),
        (new.id, 'post_production',          false),
        (new.id, 'commerce_b2b',             false),
        (new.id, 'aquaculture',              false),
        (new.id, 'bioconversion_substrate',  false),
        (new.id, 'iot_actuation',            false)
    on conflict (organization_id, module_key) do nothing;
    return new;
end $$;

insert into org_module_configs (organization_id, module_key, enabled)
select id, 'iot_actuation', false from organizations
on conflict (organization_id, module_key) do nothing;

-- ---------------------------------------------------------------------
-- 2. Actuation rules (mutable only for enabled/updated_at; default OFF)
-- ---------------------------------------------------------------------
create table actuation_rules (
    id                      uuid primary key default gen_random_uuid(),
    organization_id         uuid not null references organizations(id),
    farm_id                 uuid not null references farms(id),
    zone_id                 uuid,
    name                    text not null check (length(btrim(name)) between 1 and 160),
    source_device_id        uuid references devices(id),
    channel                 text not null check (length(btrim(channel)) between 1 and 80),
    operator                text not null check (operator in ('gt', 'gte', 'lt', 'lte')),
    threshold_value         numeric(14,4) not null,
    target_device_id        uuid references devices(id),
    action_type             text not null check (action_type in (
                                'sprinkler_on', 'sprinkler_off',
                                'valve_open', 'valve_close',
                                'pump_on', 'pump_off',
                                'fan_on', 'fan_off')),
    debounce_sec            int not null default 120 check (debounce_sec between 0 and 3600),
    cooldown_sec            int not null default 600 check (cooldown_sec between 0 and 86400),
    max_runtime_sec         int not null default 300 check (max_runtime_sec between 1 and 3600),
    stale_after_sec         int not null default 300 check (stale_after_sec between 10 and 86400),
    require_feedback_check  boolean not null default true,
    feedback_device_id      uuid references devices(id),
    enabled                 boolean not null default false,
    created_by              uuid not null,
    created_at              timestamptz not null default now(),
    updated_at              timestamptz not null default now(),
    unique (id, farm_id),
    foreign key (zone_id, farm_id) references zones(id, farm_id)
);

create index ix_actuation_rules_farm on actuation_rules (farm_id, enabled);

-- ---------------------------------------------------------------------
-- 3. Append-only command ledger
-- ---------------------------------------------------------------------
create table actuation_commands (
    id                  uuid primary key default gen_random_uuid(),
    organization_id     uuid not null references organizations(id),
    farm_id             uuid not null references farms(id),
    zone_id             uuid,
    target_device_id    uuid references devices(id),
    rule_id             uuid,
    action_type         text not null check (action_type in (
                            'sprinkler_on', 'sprinkler_off',
                            'valve_open', 'valve_close',
                            'pump_on', 'pump_off',
                            'fan_on', 'fan_off',
                            'emergency_stop')),
    trigger_source      text not null check (trigger_source in (
                            'manual', 'rule', 'watchdog', 'emergency_stop')),
    max_runtime_sec     int check (max_runtime_sec is null or max_runtime_sec between 1 and 3600),
    status_at_issue     text not null check (status_at_issue in ('issued', 'blocked', 'cancelled')),
    block_reason        text check (block_reason is null or block_reason in (
                            'module_disabled', 'phi_hold', 'quarantine_hold',
                            'stale_telemetry', 'missing_telemetry', 'cooldown_active',
                            'debounce_pending', 'emergency_stop_active', 'simulated_source')),
    note                text check (note is null or length(note) <= 1000),
    requested_by        uuid not null,
    idempotency_key     text,
    expires_at          timestamptz,
    created_at          timestamptz not null default now(),
    unique (id, farm_id),
    foreign key (zone_id, farm_id) references zones(id, farm_id),
    foreign key (rule_id, farm_id) references actuation_rules(id, farm_id)
);

create unique index ux_actuation_commands_idem
    on actuation_commands (farm_id, idempotency_key)
    where idempotency_key is not null;
create index ix_actuation_commands_farm_ts on actuation_commands (farm_id, created_at desc);

-- ---------------------------------------------------------------------
-- 4. Append-only command events (ACKs, watchdog timeouts, feedback checks)
-- ---------------------------------------------------------------------
create table actuation_command_events (
    id                  uuid primary key default gen_random_uuid(),
    organization_id     uuid not null references organizations(id),
    farm_id             uuid not null references farms(id),
    command_id          uuid not null,
    event_type          text not null check (event_type in (
                            'queued', 'published', 'ack_received',
                            'completed', 'cancelled', 'emergency_stopped',
                            'watchdog_timeout', 'feedback_ok',
                            'feedback_no_flow', 'feedback_stuck_on')),
    detail              jsonb,
    telemetry_value     numeric(14,4),
    recorded_by         uuid,
    created_at          timestamptz not null default now(),
    foreign key (command_id, farm_id) references actuation_commands(id, farm_id)
);

create index ix_actuation_command_events_cmd on actuation_command_events (command_id, created_at desc);

-- ---------------------------------------------------------------------
-- 5. Append-only rule evaluations (preserves NULL observed_value)
-- ---------------------------------------------------------------------
create table actuation_rule_evaluations (
    id                  uuid primary key default gen_random_uuid(),
    organization_id     uuid not null references organizations(id),
    farm_id             uuid not null references farms(id),
    rule_id             uuid not null,
    source_reading_ts   timestamptz,
    observed_value      numeric(14,4),
    data_quality        text not null check (data_quality in (
                            'measured', 'missing', 'stale', 'simulated')),
    decision            text not null check (decision in (
                            'triggered', 'blocked', 'below_threshold',
                            'debounce_pending', 'cooldown_active',
                            'skipped_missing', 'skipped_stale',
                            'skipped_simulated', 'hold_blocked', 'estop_active')),
    reason              text,
    command_id          uuid,
    evaluated_at        timestamptz not null default now(),
    foreign key (rule_id, farm_id) references actuation_rules(id, farm_id),
    foreign key (command_id, farm_id) references actuation_commands(id, farm_id)
);

create index ix_actuation_rule_evals_rule on actuation_rule_evaluations (rule_id, evaluated_at desc);

-- ---------------------------------------------------------------------
-- 6. Immutability triggers (append-only audit ledgers)
-- ---------------------------------------------------------------------
create trigger trg_actuation_commands_append_only
    before update or delete on actuation_commands
    for each row execute function forbid_mutation();

create trigger trg_actuation_command_events_append_only
    before update or delete on actuation_command_events
    for each row execute function forbid_mutation();

create trigger trg_actuation_rule_evaluations_append_only
    before update or delete on actuation_rule_evaluations
    for each row execute function forbid_mutation();

-- ---------------------------------------------------------------------
-- 7. Row Level Security (SELECT for manager+ with sensors scope;
--    writes go strictly through backend / bumi_api policies)
-- ---------------------------------------------------------------------
do $$
declare
    t text;
begin
    foreach t in array array[
        'actuation_rules',
        'actuation_commands',
        'actuation_command_events',
        'actuation_rule_evaluations'
    ] loop
        execute format('alter table %I enable row level security', t);
        execute format(
            'create policy %s_sel on %I for select using (auth_has_farm_role(farm_id, ''manager''))',
            t, t
        );
    end loop;
end $$;

revoke insert, update, delete on
    actuation_rules,
    actuation_commands,
    actuation_command_events,
    actuation_rule_evaluations
from authenticated;

call public.apply_api_policies();
