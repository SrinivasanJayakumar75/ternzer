-- Polar billing: one subscription per team (team = billing account). `teams.plan`
-- stays the entitlement source of truth; this table keeps the provider details.
create table if not exists team_billing (
    team_id uuid primary key references teams(id) on delete cascade,
    status text not null default 'inactive',
    polar_customer_id text,
    polar_subscription_id text,
    current_period_end timestamptz,
    trial_end timestamptz,
    cancel_at_period_end boolean not null default false,
    updated_at timestamptz not null default now()
);

create index if not exists idx_team_billing_customer on team_billing (polar_customer_id);

-- Webhook idempotency: Polar retries and redeliveries reuse the same webhook-id.
create table if not exists billing_events (
    webhook_id text primary key,
    type text,
    received_at timestamptz not null default now()
);
