-- One row per background worker, updated in place: technical state like aggregation_state, not a business record.
create table if not exists worker_runs (
    worker           text primary key,          -- e.g. WeatherSyncWorker.scheduledForecasts
    last_started_at  timestamptz not null,
    last_success_at  timestamptz,
    last_failure_at  timestamptz,
    last_error       text,                      -- exception class name only
    last_run_id      text,                      -- the ID printed in the log lines of that run
    failed_items     int not null default 0 check (failed_items >= 0)
);

alter table worker_runs enable row level security;   -- nothing for authenticated: only the server reads it

-- With BUMI_DB_RLS_ROLE set, a health call reads as bumi_api. Without this, apply_api_policies() would add a
-- "false" select policy and every worker would look as if it had never run. The table holds no farm data.
drop policy if exists worker_runs_api_sel on worker_runs;
create policy worker_runs_api_sel on worker_runs for select to bumi_api using (true);

call public.apply_api_policies();
