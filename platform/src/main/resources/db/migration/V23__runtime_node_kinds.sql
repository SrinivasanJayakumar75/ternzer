-- Runtime nodes can drive either a Docker endpoint or a Kubernetes cluster context.
alter table runtime_nodes
    add column if not exists kind text not null default 'DOCKER'
        check (kind in ('DOCKER', 'KUBERNETES'));
alter table runtime_nodes
    add column if not exists kube_context text;
