# Runtime nodes (Phase 1) and workspace isolation

Phase 1 moves service placement off a single Docker host by adding a registry of
runtime nodes, a capacity-aware scheduler, and sticky placement per service. Customer
containers run on a **per-workspace Docker network** (`dp-team-<12 hex>`), so two
workspaces on the same node cannot reach each other's containers directly.

## Default local node

On startup `RuntimeNodeBootstrap` creates or updates the `local` runtime node from:

```env
DP_HOST_CPU_BUDGET=8.0
DP_HOST_MEMORY_BUDGET_MB=8192
```

Existing services are assigned to the default node. The local node uses the API/worker
process's normal Docker environment, so single-host and single-remote deployments keep
working as before.

## Adding remote runtime nodes

Each runtime node needs a Docker endpoint reachable by the API and worker (ideally TCP
with mutual TLS on port 2376, firewalled to the control plane), plus its own Traefik
instance in Docker-provider mode for customer HTTP routes. The repository example is
`docker-compose.runtime.yml`.

Register a node with the operator-only Admin API:

```bash
export DP_URL=https://console.ternzer.com
export DP_ADMIN_TOKEN=<operator token>

curl -sS -X POST "$DP_URL/api/v1/admin/runtime-nodes" \
  -H "X-Admin-Token: $DP_ADMIN_TOKEN" \
  -H "Content-Type: application/json" \
  -d '{
    "name": "runtime-2",
    "dockerHost": "tcp://10.0.0.20:2376",
    "tlsVerify": true,
    "certPath": "/certs/runtime-2",
    "cpuCapacity": 14,
    "memoryCapacityMb": 65536,
    "state": "ONLINE"
  }'
```

`certPath` is a path inside the `api` and `worker` containers; mount the client
certificates there in Compose. Do not expose the Docker daemon port publicly. The same
registry is available in the console's `/admin` page under **Runtime nodes**.

The `local` node is always present and inherits the control-plane Docker environment;
it rejects a `dockerHost` and cannot be deleted (set it to `DRAINING` instead). Every
other node must provide a `dockerHost`.

## Workspace network isolation

- Each workspace gets a dedicated bridge network named from its team UUID.
- Service containers, workers, cron runs, and databases join that workspace network with
  the stable `dp-svc-…` internal alias. Services in different workspaces are on separate
  Docker networks.
- Health checks now run from short-lived, resource-limited probe containers on the
  workspace network (same model for local and remote nodes).
- Traefik must share the workspace network to reach containers. Compose files label
  Traefik with `dp.managed-traefik=true`; the runtime finds those containers and connects
  each workspace network on demand. If you run Traefik outside the provided Compose files,
  add that label or attach it to the workspace networks yourself.
- Container traffic is isolated per workspace on a node. Cross-node workspace networking
  is not implemented in Phase 1. Very old containers created before this change stay on
  the shared `dp-apps`/`dp-probe` networks until redeployed: **redeploy every existing
  service once after upgrading** and recreate Traefik so it picks up the new label.

## Scheduler and replicas

- New services are placed on an `ONLINE` node with enough remaining CPU and memory,
  choosing the node with the most free CPU (ties: more free memory, then name).
- Placement is sticky per service so Docker volumes, host TCP ports, and Traefik labels
  stay on one node. Resizing and replica changes are checked against that node's remaining
  capacity. Reservations multiply CPU/memory by the service replica count.
- `replicas` (1–20) creates that many identical containers per deployment, health-gates
  all of them, then publishes one route across every replica. Cron jobs, databases, and
  services with a host TCP port are single-replica only.
- Nodes with state `DRAINING` or `OFFLINE` get no new services. Existing services remain
  but can be deleted/migrated manually (Phase 1 does not live-migrate workloads or volumes).
- The worker pings every node every 30 seconds and updates `last_heartbeat_at`,
  `last_error`, and `ONLINE`/`OFFLINE` state. `DRAINING` is preserved.
- Git builds still run on the worker's build daemon. When the target node is a different
  Docker endpoint, the worker exports the built image to a temporary tar, streams it to
  the node with `docker load` over the node's Docker endpoint, then removes the build-host
  copy. `docker` services and other `imageRef` deploys pull on the node as usual.
  Make sure `api`/`worker` have enough temporary disk in `DP_DATA_DIR/builds` for one
  image archive.
- For multi-node scale, configure a private registry instead of tar transfer:
  set `DP_IMAGE_PREFIX` to `<registry>/<namespace>/<repo>` (e.g.
  `ghcr.io/acme/ternzer`), set `DP_REGISTRY_PUSH=true`, and configure registry
  credentials for the worker/BuildKit host (`docker login` / `DOCKER_CONFIG`) and every
  runtime node so `docker push` and `docker pull` authenticate. BuildKit pushes with
  `type=image,push=true`; `docker` builds push after building. Platform-built images keep
  per-deployment tags for rollback and are removed on service deletion when they start
  with `DP_IMAGE_PREFIX/`.

Inspect capacity and state:

```bash
curl -sS "$DP_URL/api/v1/admin/runtime-nodes" -H "X-Admin-Token: $DP_ADMIN_TOKEN"
```

Update or drain a node with `PUT /api/v1/admin/runtime-nodes/{id}` and delete unused
non-default nodes with `DELETE`. The default node cannot be deleted; set it to `DRAINING`
to stop placing new services on the control-plane host.

## Worker replicas and scheduled jobs

- `DP_WORKER_CONCURRENCY` (default `1`, Compose worker default `2`) starts that many
  deployment loops per worker process. Build concurrency remains separately capped by
  `DP_BUILD_CONCURRENCY`.
- Multiple worker processes can run safely: deployment claims are atomic in Postgres and
  periodic jobs (metrics sampling, reconcilers, trial/bandwidth enforcement, cron enqueue,
  auto-deploy polling, node health) take a Postgres advisory lock so only one replica runs
  each pass.
- `DP_SCHEDULER_THREADS` (default `4`) sizes the scheduled-task pool; `DP_DB_POOL_SIZE`
  (default `10`) sizes each process's Hikari pool.
- Optional registry push: `DP_IMAGE_PREFIX` (default `dp`) and `DP_REGISTRY_PUSH`
  (default `false`). Enable registry push for multi-node production; images are pushed by
  the build worker and pulled onto runtime nodes.
- `DP_K8S_BUILD_NAMESPACE`, `DP_K8S_BUILD_IMAGE`, `DP_K8S_GIT_IMAGE`,
  `DP_K8S_REGISTRY_SECRET` configure Kubernetes build Jobs when `DP_BUILD_MODE=kubernetes`.

## Kubernetes runtime nodes

Runtime nodes can also be `kind: "KUBERNETES"` instead of `DOCKER`:

```bash
curl -sS -X POST "$DP_URL/api/v1/admin/runtime-nodes" \
  -H "X-Admin-Token: $DP_ADMIN_TOKEN" \
  -H "Content-Type: application/json" \
  -d '{
    "name": "k8s-mumbai",
    "kind": "KUBERNETES",
    "kubeContext": "mumbai-prod",
    "cpuCapacity": 64,
    "memoryCapacityMb": 262144,
    "state": "ONLINE"
  }'
```

Kubernetes nodes use `kubectl` with `kubeContext` (blank uses the default kubeconfig) and
require `DP_REGISTRY_PUSH=true` for Git builds so images are pulled from a registry.
Configuration:

```env
DP_REGISTRY_PUSH=true
DP_IMAGE_PREFIX=ghcr.io/acme/ternzer
DP_K8S_KUBECTL=kubectl
DP_K8S_INGRESS_CLASS=nginx            # optional ingressClassName
DP_K8S_INGRESS_NAMESPACE=ingress-nginx
DP_K8S_CLUSTER_ISSUER=letsencrypt-prod # optional cert-manager ClusterIssuer
DP_K8S_IMAGE_PULL_SECRET=ghcr-pull     # optional imagePullSecret in pod namespaces
DP_K8S_STORAGE_CLASS=standard          # optional PVC storageClassName
DP_K8S_VOLUME_SIZE=1Gi
DP_K8S_NAMESPACE_CPU_QUOTA=64          # per-workspace namespace CPU quota
DP_K8S_NAMESPACE_MEMORY_QUOTA=256Gi    # per-workspace namespace memory quota
DP_K8S_NAMESPACE_POD_QUOTA=500         # per-workspace namespace pod quota
DP_K8S_RESTRICT_EGRESS=false           # true blocks egress to private ranges except workspace pods + DNS
DP_K8S_PROMETHEUS_URL=                 # e.g. http://prometheus.monitoring.svc:9090 for K8s stats/bandwidth
DP_BUILD_MODE=kubernetes               # local | buildkit | kubernetes (Kaniko build Jobs)
DP_K8S_BUILD_NAMESPACE=dp-builds
DP_K8S_BUILD_IMAGE=gcr.io/kaniko-project/executor:v1.23.2
DP_K8S_GIT_IMAGE=alpine/git:2.45.2
DP_K8S_REGISTRY_SECRET=ternzer-registry
DP_K8S_RUNTIME_NODE_SELECTOR=           # e.g. ternzer.io/pool=runtime (runtime Deployments/Jobs)
DP_K8S_RUNTIME_TOLERATIONS=             # e.g. workload=runtime:NoSchedule
DP_K8S_BUILD_NODE_SELECTOR=             # e.g. ternzer.io/pool=build (Kaniko build Jobs)
DP_K8S_BUILD_TOLERATIONS=               # e.g. workload=build:NoSchedule
DP_LOG_STORE=                           # local (default) or spaces for shared K8s logs
DP_SPACES_ENDPOINT=                     # e.g. https://blr1.digitaloceanspaces.com
DP_SPACES_REGION=                       # e.g. blr1
DP_SPACES_BUCKET=                       # e.g. ternzer-logs
DP_SPACES_ACCESS_KEY=
DP_SPACES_SECRET_KEY=
DP_SPACES_PREFIX=ternzer
DP_SPACES_PATH_STYLE=false
```

With `DP_LOG_STORE=spaces`, build and cron logs are stored in the S3-compatible bucket as
ordered chunks and API log/SSE endpoints read them directly; API/worker do not need a
shared `ReadWriteMany` `/data` volume. Local mode keeps using `DP_DATA_DIR/logs`.

Node selectors/tolerations use comma-separated compact format:
`key=value,key2=value2` and `key=value:Effect,key:Effect`. The DigitalOcean production
overlay sets `system`/`runtime`/`build` node-pool selectors; see
`deploy/k8s/overlays/digitalocean/README.md`.

For Kubernetes build Jobs (`DP_BUILD_MODE=kubernetes`), the worker needs a kubeconfig
context (mounted `KUBECONFIG`) and permission to create/delete Jobs, Secrets, ConfigMaps,
and Namespaces. Create a `kubernetes.io/dockerconfigjson` secret for registry push:

```bash
kubectl create namespace dp-builds --dry-run=client -o yaml | kubectl apply -f -
kubectl -n dp-builds create secret generic ternzer-registry \
  --type=kubernetes.io/dockerconfigjson \
  --from-file=.dockerconfigjson=$HOME/.docker/config.json
```

Each build runs an `alpine/git` init container to clone the branch, then Kaniko builds
and pushes `DP_IMAGE_PREFIX/...` to the registry. Generated Dockerfiles (package.json /
pom.xml / requirements.txt) are injected through a temporary ConfigMap; Git tokens are
stored in a temporary Secret and deleted with the Job. Build logs are fetched into the
normal build log after completion.

The Kubernetes runtime maps each workspace to `dp-team-*` namespace with an ingress
isolation NetworkPolicy and ResourceQuota, creates Deployment/Job workloads with
resource requests/limits, startup/readiness/liveness probes, Secrets for env vars, PVCs
for volumes, a stable internal Service (`dp-svc-*`) and a stable Ingress
(`Service.internalHost`) updated during cutover to the new deployment's backend Service.
Container IDs are stored as `namespace/name`.

Current Kubernetes-runtime limitations: Prometheus stats/bandwidth metering requires
`DP_K8S_PROMETHEUS_URL` and a cluster exposing standard kubelet/cAdvisor metrics (without
it, container metrics and bandwidth caps are not recorded for Kubernetes services); host
TCP port publishing is not supported (use HTTP ingress), image `EXPOSE` port auto-detection
is unavailable (set the service port or use the default 8080), and volume migration
between Docker nodes and Kubernetes PVCs is script-assisted rather than automatic.

## Current limitations

Phase 1 does not add multi-node ingress, shared workload/volume migration, or Kubernetes.
DNS/L4 load balancing across node Traefik instances is still an operator concern. See
[`docs/scale-readiness.md`](scale-readiness.md) for the remaining path to a public
10,000-customer launch.
