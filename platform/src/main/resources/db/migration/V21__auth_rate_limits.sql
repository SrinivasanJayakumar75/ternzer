-- Shared auth rate-limit buckets so limits work across multiple API replicas.
create table if not exists auth_rate_limits (
    bucket_key text primary key,
    window_start timestamptz not null,
    attempt_count integer not null,
    updated_at timestamptz not null default now()
);

create index if not exists idx_auth_rate_limits_updated on auth_rate_limits(updated_at);
