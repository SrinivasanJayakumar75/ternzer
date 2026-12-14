-- Container metrics samples and alert rules/events.
create table if not exists metric_samples (
    id bigserial primary key,
    service_id uuid not null references services(id) on delete cascade,
    container_id text,
    sampled_at timestamptz not null default now(),
    cpu_percent double precision not null default 0,
    memory_bytes bigint not null default 0,
    memory_limit_bytes bigint not null default 0,
    net_rx_bytes bigint not null default 0,
    net_tx_bytes bigint not null default 0,
    block_read_bytes bigint not null default 0,
    block_write_bytes bigint not null default 0,
    pids integer not null default 0
);

create index if not exists idx_metric_samples_service_time
    on metric_samples (service_id, sampled_at desc);

create table if not exists alert_rules (
    id uuid primary key,
    team_id uuid not null references teams(id) on delete cascade,
    service_id uuid not null references services(id) on delete cascade,
    metric text not null,
    threshold double precision not null default 80,
    webhook_url text,
    email text,
    cooldown_minutes integer not null default 15,
    enabled boolean not null default true,
    last_fired_at timestamptz,
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now()
);

create index if not exists idx_alert_rules_service on alert_rules (service_id);

create table if not exists alert_events (
    id bigserial primary key,
    rule_id uuid references alert_rules(id) on delete cascade,
    service_id uuid not null references services(id) on delete cascade,
    team_id uuid not null references teams(id) on delete cascade,
    metric text not null,
    message text not null,
    value double precision,
    delivered boolean not null default false,
    created_at timestamptz not null default now()
);

create index if not exists idx_alert_events_service_time
    on alert_events (service_id, created_at desc);
