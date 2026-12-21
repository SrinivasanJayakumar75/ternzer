-- Phase 1 multi-node runtime placement.
create table if not exists runtime_nodes (
    id uuid primary key,
    name text not null unique,
    docker_host text,
    tls_verify boolean not null default true,
    cert_path text,
    cpu_capacity double precision not null check (cpu_capacity > 0),
    memory_capacity_mb integer not null check (memory_capacity_mb > 0),
    state text not null default 'ONLINE' check (state in ('ONLINE', 'OFFLINE', 'DRAINING')),
    last_heartbeat_at timestamptz,
    last_error text,
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now()
);

-- Sticky service-to-node placement keeps Docker volumes and host TCP ports on one node.
create table if not exists service_placements (
    service_id uuid primary key references services(id) on delete cascade,
    node_id uuid not null references runtime_nodes(id),
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now()
);

create index if not exists idx_service_placements_node on service_placements(node_id);
