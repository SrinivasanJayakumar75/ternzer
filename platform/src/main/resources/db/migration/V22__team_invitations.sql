-- Email invitations for workspace membership.
create table if not exists team_invitations (
    id uuid primary key,
    team_id uuid not null references teams(id) on delete cascade,
    email text not null,
    role text not null check (role in ('OWNER', 'ADMIN', 'MEMBER')),
    token_hash text not null unique,
    invited_by uuid references users(id) on delete set null,
    expires_at timestamptz not null,
    accepted_at timestamptz,
    created_at timestamptz not null default now()
);

create index if not exists idx_team_invitations_team on team_invitations(team_id);
create unique index if not exists idx_team_invitations_pending
    on team_invitations(team_id, lower(email))
    where accepted_at is null;
