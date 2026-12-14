-- Cron services: a service that starts on a schedule, runs to completion, and exits.
alter table services
    add column if not exists cron_expression text,
    add column if not exists cron_next_run_at timestamptz;

create index if not exists idx_services_cron_due
    on services (cron_next_run_at)
    where cron_expression is not null;
