-- Negotiated flat-rate plans with hard limits, configured by the platform operator.
-- teams.plan becomes 'custom' while a row exists here; removing the row returns the team to free.
create table if not exists team_custom_plans (
    team_id uuid primary key references teams(id) on delete cascade,
    name text not null,
    price_minor bigint not null check (price_minor >= 0),
    currency text not null default 'inr' check (currency in ('inr', 'usd')),
    billing_interval text not null default 'month' check (billing_interval in ('month', 'year')),
    project_limit integer not null check (project_limit > 0),
    service_limit integer not null check (service_limit > 0),
    team_cpu_limit numeric(8, 2) not null check (team_cpu_limit > 0),
    team_memory_limit_mb integer not null check (team_memory_limit_mb > 0),
    service_cpu_limit numeric(8, 2) not null check (service_cpu_limit > 0),
    service_memory_limit_mb integer not null check (service_memory_limit_mb > 0),
    domain_limit integer not null check (domain_limit >= 0),
    status text not null default 'active' check (status in ('active', 'past_due', 'canceled')),
    contract_start date,
    contract_end date,
    next_invoice_at timestamptz,
    invoice_note text,
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now(),
    check (service_cpu_limit <= team_cpu_limit),
    check (service_memory_limit_mb <= team_memory_limit_mb),
    check (contract_end is null or contract_start is null or contract_end >= contract_start)
);
