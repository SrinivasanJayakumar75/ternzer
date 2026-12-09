create extension if not exists "pgcrypto";

create table teams (
  id uuid primary key,
  name text not null,
  created_at timestamptz not null default now()
);

create table projects (
  id uuid primary key,
  team_id uuid not null references teams(id) on delete cascade,
  name text not null,
  slug text not null unique,
  created_at timestamptz not null default now()
);

create table environments (
  id uuid primary key,
  project_id uuid not null references projects(id) on delete cascade,
  name text not null,
  kind text not null,
  created_at timestamptz not null default now(),
  unique (project_id, name)
);

create table services (
  id uuid primary key,
  environment_id uuid not null references environments(id) on delete cascade,
  name text not null,
  kind text not null default 'APP',
  source text not null default 'IMAGE',
  image_ref text,
  repo_url text,
  branch text,
  dockerfile_path text,
  port integer,
  healthcheck_path text not null default '/',
  replicas integer not null default 1,
  cpu_limit numeric(4,2) not null default 1.0,
  memory_mb integer not null default 512,
  start_command text,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  unique (environment_id, name)
);

create table deployments (
  id uuid primary key,
  service_id uuid not null references services(id) on delete cascade,
  seq integer not null,
  status text not null,
  image_ref text,
  commit_sha text,
  reason text,
  error text,
  created_at timestamptz not null default now(),
  started_at timestamptz,
  ready_at timestamptz,
  superseded_at timestamptz,
  unique (service_id, seq)
);

create table instances (
  id uuid primary key,
  deployment_id uuid not null references deployments(id) on delete cascade,
  container_id text,
  container_name text,
  state text not null,
  ip text,
  port integer,
  restarts integer not null default 0,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);

create table builds (
  id uuid primary key,
  service_id uuid not null references services(id) on delete cascade,
  deployment_id uuid not null references deployments(id) on delete cascade,
  status text not null,
  log_path text,
  image_ref text,
  started_at timestamptz,
  finished_at timestamptz
);

create table domains (
  id uuid primary key,
  service_id uuid not null references services(id) on delete cascade,
  hostname text not null unique,
  is_custom boolean not null default false,
  cert_state text not null default 'PENDING',
  verified_at timestamptz,
  created_at timestamptz not null default now()
);

create table env_vars (
  id uuid primary key,
  service_id uuid not null references services(id) on delete cascade,
  key text not null,
  value text not null,
  scope text not null default 'RUN',
  unique (service_id, key, scope)
);

create table volumes (
  id uuid primary key,
  service_id uuid not null references services(id) on delete cascade,
  name text not null,
  mount_path text not null,
  created_at timestamptz not null default now()
);

create table events (
  id bigserial primary key,
  subject_type text not null,
  subject_id uuid,
  actor text,
  type text not null,
  payload jsonb,
  created_at timestamptz not null default now()
);

create index idx_deployments_service on deployments(service_id, seq desc);
create index idx_deployments_status on deployments(status);
create index idx_instances_deployment on instances(deployment_id);
create index idx_events_subject on events(subject_id, created_at desc);
create index idx_domains_service on domains(service_id);

-- bootstrap: a default team, project and production environment
insert into teams (id, name) values ('00000000-0000-0000-0000-000000000001', 'default');
insert into projects (id, team_id, name, slug)
  values ('00000000-0000-0000-0000-000000000002', '00000000-0000-0000-0000-000000000001', 'default', 'default');
insert into environments (id, project_id, name, kind)
  values ('00000000-0000-0000-0000-000000000003', '00000000-0000-0000-0000-000000000002', 'production', 'PRODUCTION');
