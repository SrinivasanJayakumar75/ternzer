-- S3-compatible storage connections. Credentials are encrypted at rest.
create table if not exists storage_connections (
    id uuid primary key,
    team_id uuid not null references teams(id) on delete cascade,
    project_id uuid not null references projects(id) on delete cascade,
    environment_id uuid not null references environments(id) on delete cascade,
    name text not null,
    provider text not null default 'S3',
    endpoint text not null,
    region text not null default 'auto',
    bucket text not null,
    access_key text not null,
    secret_key text not null,
    path_style boolean not null default true,
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now(),
    unique (environment_id, name)
);

-- A service can be linked to at most one bucket; the injected env vars use fixed names.
create table if not exists service_storage (
    service_id uuid primary key references services(id) on delete cascade,
    storage_id uuid not null unique references storage_connections(id) on delete cascade
);

create index if not exists idx_storage_connections_team on storage_connections (team_id);
create index if not exists idx_service_storage_storage on service_storage (storage_id);
