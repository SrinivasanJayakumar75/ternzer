-- Monthly outbound bandwidth accounting and plan limit changes.
create table if not exists team_bandwidth_usage (
    team_id uuid not null references teams(id) on delete cascade,
    period_start date not null,
    egress_bytes bigint not null default 0 check (egress_bytes >= 0),
    updated_at timestamptz not null default now(),
    primary key (team_id, period_start)
);

-- Tracks the last Docker network TX counter per service so restarts and new
-- deployments do not double-count bytes already accounted for.
create table if not exists bandwidth_counters (
    service_id uuid primary key references services(id) on delete cascade,
    container_id text not null,
    last_tx_bytes bigint not null check (last_tx_bytes >= 0),
    updated_at timestamptz not null default now()
);

alter table teams add column if not exists bandwidth_blocked_at timestamptz;

alter table team_custom_plans add column if not exists bandwidth_limit_bytes bigint;
update team_custom_plans
set bandwidth_limit_bytes = 26843545600
where bandwidth_limit_bytes is null;
alter table team_custom_plans alter column bandwidth_limit_bytes set not null;
alter table team_custom_plans
    add constraint team_custom_plans_bandwidth_positive check (bandwidth_limit_bytes > 0);

-- CPU/RAM columns remain as internal runtime safety fields; custom plans no
-- longer expose them. Give the unused columns safe defaults so inserts can omit them.
alter table team_custom_plans alter column team_cpu_limit set default 0.5;
alter table team_custom_plans alter column team_memory_limit_mb set default 512;
alter table team_custom_plans alter column service_cpu_limit set default 0.5;
alter table team_custom_plans alter column service_memory_limit_mb set default 512;

create index if not exists idx_team_bandwidth_blocked
    on teams (bandwidth_blocked_at)
    where bandwidth_blocked_at is not null;
