# Kubernetes control-plane deployment

These manifests deploy the **control plane** (API, worker, web) into a managed Kubernetes
cluster. Customer workloads on `kind=KUBERNETES` runtime nodes run in separate
`dp-team-*` namespaces and need a private registry, ingress controller, and
Prometheus/cAdvisor metrics (see `docs/runtime-nodes.md`).

## Prerequisites

- Kubernetes 1.28+ with `kubectl` and Kustomize
- Managed Postgres (HA/PITR) reachable from the cluster
- Private registry (e.g. GHCR) for API/web images and customer images
- **ReadWriteMany** storage class for the `ternzer-data` PVC (build logs/files shared by API
  and workers)
- Ingress controller (nginx or Traefik) and cert-manager
- Prometheus with kubelet/cAdvisor metrics and `kube-state-metrics`
- For `kind=KUBERNETES` runtime nodes: a kubeconfig `Secret` mounted into API and worker at
  `/var/run/secrets/ternzer-kubeconfig/config` with `KUBECONFIG` pointing at it, and a
  ServiceAccount/RBAC allowed to create namespaces, Deployments, Jobs, Services, Ingresses,
  Secrets, PVCs, NetworkPolicies, and ResourceQuotas.

## Deploy

1. Build and push the images and set the image names in `api.yaml`, `worker.yaml`, `web.yaml`.
2. Edit `ingress.yaml` with your console hostname/cluster issuer, and `configmap.yaml` with
   your registry/realm/Prometheus/ingress settings.
3. Create the application secret from `.env.production` values. Do not commit it:

```bash
kubectl create namespace ternzer
kubectl -n ternzer create secret generic ternzer-env \
  --from-literal=DP_DB_URL='jdbc:postgresql://.../dp' \
  --from-literal=DP_DB_USER='dp' \
  --from-literal=DP_DB_PASSWORD='...' \
  --from-literal=DP_SECRET_KEY='...' \
  --from-literal=DP_API_TOKEN='...' \
  --from-literal=DP_ADMIN_TOKEN='...' \
  --from-literal=DP_PLATFORM_ADMIN_EMAILS='owner@example.com' \
  --from-literal=DP_DASHBOARD_URL='https://console.example.com' \
  --from-literal=DP_APPS_DOMAIN='apps.example.com' \
  --from-literal=DP_IMAGE_PREFIX='ghcr.io/acme/ternzer' \
  --from-literal=DP_COOKIE_SECURE='true' \
  --from-literal=DP_SMTP_HOST='...' --from-literal=DP_SMTP_PORT='587' \
  --from-literal=DP_SMTP_USERNAME='...' --from-literal=DP_SMTP_PASSWORD='...'
```

4. If `DP_K8S_*` runtime nodes need a cluster context, add a secret with a kubeconfig file
   (or use in-cluster RBAC) and mount it into `api` and `worker`.
5. Apply:

```bash
kubectl apply -k deploy/k8s
```

Flyway runs the schema migrations on API/worker startup. Verify:

```bash
kubectl -n ternzer rollout status deployment/api
kubectl -n ternzer rollout status deployment/worker
kubectl -n ternzer rollout status deployment/web
DP_URL=https://console.example.com sh scripts/smoke-test.sh
```

## Backups and restore drills

- Database: run `scripts/backup-now.sh` from a host with access to the database (or adapt
  the CronJob/backup job to your managed Postgres), upload encrypted dumps off-host, and
  run `scripts/restore-drill.sh backups/file.sql.gz` before every production release.
- Docker volumes: `scripts/volume-backup.sh` / `scripts/volume-restore.sh`.
- Kubernetes PVCs: `scripts/k8s-volume-snapshot.sh` / `scripts/k8s-volume-restore.sh`.

## Remaining production items not in these manifests

- Managed Postgres/PITR/backups are external (not bundled in-cluster).
- Kubernetes build Jobs are not implemented yet; workers currently still need a build host
  or remote BuildKit (`DP_BUILD_MODE=buildkit`, `DP_BUILDKIT_HOST=...`).
- Volume migration/snapshot automation and full cluster chaos/load tests remain launch
  gates tracked in `docs/scale-readiness.md`.
