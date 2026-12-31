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

alter table worker_runs enable row level security;   -- no policy: only the server reads it

call public.apply_api_policies();
