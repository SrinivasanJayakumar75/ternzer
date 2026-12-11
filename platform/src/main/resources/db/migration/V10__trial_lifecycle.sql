-- App-managed trial lifecycle. Existing teams do not receive a new trial.
alter table teams add column if not exists trial_started_at timestamptz;
alter table teams add column if not exists trial_ends_at timestamptz;
alter table teams add column if not exists trial_used boolean not null default true;
alter table teams add column if not exists suspended_at timestamptz;

alter table team_billing add column if not exists past_due_since timestamptz;

-- Existing workspaces keep their current plan and never receive a retroactive trial.
update teams
set trial_used = true
where trial_used is distinct from true;

create index if not exists idx_teams_trial_expiry
    on teams (trial_ends_at)
    where plan = 'trial' and suspended_at is null;

create index if not exists idx_team_billing_past_due
    on team_billing (past_due_since)
    where status = 'past_due';
