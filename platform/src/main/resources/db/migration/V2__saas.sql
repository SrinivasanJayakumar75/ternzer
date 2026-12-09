alter table teams add column plan text not null default 'free';
alter table events add column team_id uuid;

create table users (
  id uuid primary key,
  email text not null unique,
  name text not null,
  password_hash text not null,
  created_at timestamptz not null default now()
);

create table memberships (
  id uuid primary key,
  user_id uuid not null references users(id) on delete cascade,
  team_id uuid not null references teams(id) on delete cascade,
  role text not null default 'MEMBER',
  created_at timestamptz not null default now(),
  unique (user_id, team_id)
);

create table sessions (
  id uuid primary key,
  user_id uuid not null references users(id) on delete cascade,
  token_hash text not null unique,
  created_at timestamptz not null default now(),
  expires_at timestamptz not null,
  user_agent text
);

create table api_tokens (
  id uuid primary key,
  user_id uuid not null references users(id) on delete cascade,
  team_id uuid not null references teams(id) on delete cascade,
  name text not null,
  token_hash text not null unique,
  prefix text not null,
  created_at timestamptz not null default now(),
  last_used_at timestamptz
);

create index idx_memberships_user on memberships(user_id);
create index idx_sessions_user on sessions(user_id);
create index idx_api_tokens_team on api_tokens(team_id);
create index idx_events_team on events(team_id, created_at desc);
