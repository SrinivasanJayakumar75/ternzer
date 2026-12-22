# Path to a 10,000-customer launch

This document separates what is now implemented in the codebase from the operational and
architecture work that must be completed outside this repository before a public launch at
10,000 registered customers.

## Implemented scale-ready code

- Initial Kubernetes runtime node support (`kind=KUBERNETES`) using `kubectl`: per-workspace
  namespaces with ingress-isolation NetworkPolicy and ResourceQuota, Deployments/Jobs with
  probes, Secrets, PVCs, Services, Ingress cutover, optional egress restrictions, and
  optional Prometheus-backed stats/bandwidth metering. Current limitations are documented
  in `runtime-nodes.md`.
- Kubernetes build Jobs (`DP_BUILD_MODE=kubernetes`): Kaniko Jobs in a dedicated build
  namespace with git clone init container, registry push, temporary credential secrets, and
  build log capture.
- Docker volume -> Kubernetes PVC migration helper:
  `scripts/migrate-docker-volume-to-pvc.sh` archives a Docker volume, creates/waits for a
  PVC, and imports it through a temporary pod. Snapshot/restore scripts cover Kubernetes
  volumes; fully automated live service migration remains operator-driven.
- DigitalOcean Kubernetes (DOKS) production overlay:
  `deploy/k8s/overlays/digitalocean/` with node-pool placement selectors for system/runtime/
  build pools, managed external Postgres, Spaces-backed build/cron log storage (no NFS or
  shared RWX control-plane volume), DOKS storage class for customer PVCs, nginx
  ingress/cert-manager, Prometheus, and `scripts/doks-preflight.sh`.
- CI workflow: `.github/workflows/ci.yml` runs backend tests, frontend build, kustomize
  manifest validation, and a Docker Compose smoke test.
- Backup/restore tooling for Docker volumes, Kubernetes VolumeSnapshots, database restore
  drills, smoke tests, and a k6 load-test scaffold.
- Multi-node runtime registry, capacity-aware placement, node health monitoring, per-node
  Docker endpoints, and sticky service placement (Phase 1).
- Git-built image transfer to a different runtime node when the build host and target node
  do not share a Docker daemon.
- Per-workspace Docker network isolation on each node; health probes and Traefik ingress
  run on the workspace network.
- Multi-replica services (1–20) with all-replica health gating, load-balanced Traefik
  backend pools, and replica-aware node capacity accounting.
- Multi-worker and multi-API safety: atomic deployment claims, worker concurrency,
  Postgres advisory locks for periodic jobs, and Postgres-backed auth rate limits.
- Batched per-node container stats sampling (chunked `docker stats` calls) instead of one
  Docker CLI process per container. Kubernetes stats are queried from Prometheus using
  namespace-batched PromQL queries; Kubernetes charts and bandwidth counters do not grow
  the Postgres metrics table (Docker nodes keep the 7-day Postgres sample table).
- Email invitations for workspace membership with expiring single-use links, pending
  invitation management, and an `/accept-invite` flow.

## Required before public launch (external/architecture)

1. **Harden and finish the managed Kubernetes runtime**. The Kubernetes node runtime
   adapter, probes, quotas, Prometheus stats/bandwidth queries, and Kaniko build Jobs are
   implemented, but before a 10,000-account public launch they still need: managed volume
   migration and snapshot/restore orchestration, optional egress policy validation on the
   chosen CNI, node-pool/replica autoscaling, ingress/WAF tuning, and full
   integration/chaos/load testing on the chosen cluster.
2. **HA control plane database**: managed Postgres with automated backups, PITR,
   connection pooling (PgBouncer), read replica for reporting, and tested restores.
3. **Off-host encrypted backups**: database dumps and customer volumes/images replicated
   to object storage with retention and a restore drill. Current Compose backups are local
   files plus scripts.
4. **Object/container registry**: built images should be pushed to a private registry
   (with retention/GC) rather than transferred as tarballs between hosts.
5. **Isolated build infrastructure**: `DP_BUILD_MODE=kubernetes` runs Kaniko build Jobs in
   a dedicated build namespace, or remote rootless BuildKit can run on dedicated hosts;
   never share the control-plane Docker socket with customer code across a public fleet.
   For Kubernetes build mode, create the registry push Secret in the build namespace and
   grant the worker kubeconfig RBAC for Jobs/Secrets/ConfigMaps.
   Platform-built images can now be pushed/pulled through a private registry
   (`DP_IMAGE_PREFIX`, `DP_REGISTRY_PUSH=true`) instead of tar transfer; provision registry
   credentials on the worker/buildkit host and runtime nodes, plus retention/GC.
6. **Ingress and DNS at scale**: managed load balancer/anycast ingress, wildcard TLS for
   generated hostnames, automated DNS/ACME, and per-workspace rate limits at the edge.
7. **Observability and on-call**: Prometheus/Grafana or managed equivalent, external
   uptime checks, centralized logs, tracing, alert routing, SLOs, and runbooks. The API
   and worker expose Micrometer metrics at `/actuator/prometheus` on their internal port
   (`8080`) for scraping; the built-in 7-day metrics table and webhook/email alerts are
   not a replacement for external monitoring.
8. **Billing and support operations**: live Polar checkout/webhook verification with real
   credentials, dunning/refund process, invoice support, and a customer support path.
9. **Security review and load testing**: tenant-isolation audit, penetration test, abuse
   controls (crypto-mining/egress), legal/DPA/privacy review, and a load test at target
   peak (10k registered accounts, measured active services/containers).
10. **Operational capacity model**: decide node pool sizes, autoscaling, pod resource
    limits, per-workspace quotas, and cost per active workspace. Do not infer capacity from
    the single-VPS Compose defaults.
