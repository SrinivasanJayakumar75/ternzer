-- GitHub OAuth connections. A user can link exactly one GitHub account; the token is
-- encrypted with DP_SECRET_KEY. The token lets the dashboard list repositories and lets
-- the worker clone private repositories for builds.
create table if not exists user_github (
    user_id uuid primary key references users(id) on delete cascade,
    github_user_id bigint not null unique,
    login text not null,
    access_token text not null,
    scopes text,
    avatar_url text,
    connected_at timestamptz not null default now(),
    updated_at timestamptz not null default now()
);

create unique index if not exists uq_user_github_login on user_github (lower(login));

-- Monorepo builds: paths are relative to the repository root. repo_token is an
-- encrypted clone credential for private GitHub repositories.
alter table services
    add column root_directory text,
    add column repo_token text;
