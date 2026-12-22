# DigitalOcean Kubernetes (DOKS) 10k-customer deployment

This overlay targets a production DOKS cluster with:

- DigitalOcean Managed PostgreSQL (HA + PITR)
- DigitalOcean Container Registry (DOCR) or GHCR
- DigitalOcean Spaces for off-host backups
- ingress-nginx + DigitalOcean LoadBalancer
- cert-manager + Let's Encrypt
- NFS-based shared `ternzer-data` volume (`nfs-client` StorageClass)
- kube-prometheus-stack for metrics, dashboards, and alerts
- separated node pools:
  - `ternzer.io/pool=system` for control plane
  - `ternzer.io/pool=runtime` for customer workloads
  - `ternzer.io/pool=build` for Kaniko build Jobs

Do not deploy `overlays/single-vps` or the in-cluster Postgres on DOKS production.

## 1. Provision DOKS

Create a cluster in your region (e.g. `blr1`) with three node pools:

| Pool | Size | Nodes | Purpose |
|---|---|---|---|
| system | 4 vCPU / 8–16 GB | 2–3 | API, worker, web, ingress, cert-manager, monitoring |
| runtime | 4–8 vCPU / 16–32 GB | autoscale 3–20 | customer service Deployments/Jobs/PVCs |
| build | 4 vCPU / 8–16 GB | autoscale 1–6 | Kaniko build Jobs |

Label nodes so the overlay schedules correctly. Inspect node names/pools:

```bash
kubectl get nodes -L doks.digitalocean.com/node-pool
# Replace pool values below with your actual node names.
kubectl label node <system-node-1> <system-node-2> ternzer.io/pool=system
kubectl label node <runtime-node-...> ternzer.io/pool=runtime
kubectl label node <build-node-...> ternzer.io/pool=build
```

If you taint the build/runtime pools, set matching tolerations in the overlay ConfigMap, e.g.:

```env
DP_K8S_BUILD_TOLERATIONS=workload=build:NoSchedule
DP_K8S_RUNTIME_TOLERATIONS=workload=runtime:NoSchedule
```

## 2. Managed PostgreSQL

Create a DigitalOcean Managed PostgreSQL cluster:

- PostgreSQL 16
- HA standby enabled
- PITR/backups enabled
- trusted sources: DOKS cluster/VPC nodes
- database `dp`, user `dp`

Put the JDBC URL in `ternzer-env`:

```env
DP_DB_URL=jdbc:postgresql://<managed-pg-host>:25060/dp?sslmode=require
DP_DB_USER=dp
DP_DB_PASSWORD=<password>
```

## 3. Registry

Using DOCR example registry `ternzer`:

```bash
docker build -t registry.digitalocean.com/ternzer/platform:v1 platform
docker build -t registry.digitalocean.com/ternzer/web:v1 web
docker push registry.digitalocean.com/ternzer/platform:v1
docker push registry.digitalocean.com/ternzer/web:v1
```

Update `deploy/k8s/base/api.yaml`, `base/worker.yaml`, `base/web.yaml` image tags.

## 4. Ingress, TLS, DNS

Install ingress-nginx with a DigitalOcean LoadBalancer:

```bash
helm repo add ingress-nginx https://kubernetes.github.io/ingress-nginx
helm repo update
helm install ingress-nginx ingress-nginx/ingress-nginx \
  -n ingress-nginx --create-namespace \
  --set controller.service.type=LoadBalancer \
  --set controller.service.annotations."service\.beta\.kubernetes\.io/do-loadbalancer-type"=REGIONAL
```

Get the LoadBalancer IP:

```bash
kubectl -n ingress-nginx get svc ingress-nginx-controller
```

Point DNS A records at that IP:

- `console.<domain>` → LB IP
- `*.apps.<domain>` → LB IP

Install cert-manager and `letsencrypt-prod` (HTTP-01 class `nginx`):

```bash
kubectl apply -f https://github.com/cert-manager/cert-manager/releases/download/v1.15.3/cert-manager.yaml
kubectl -n cert-manager rollout status deploy/cert-manager-webhook
```

Create the ClusterIssuer with `email` and `solvers[0].http01.ingress.class: nginx`, then apply.
Update `deploy/k8s/base/ingress.yaml` console hostname to your real domain.

## 5. Object storage for build/cron logs (no NFS needed)

DOKS Block Storage is `ReadWriteOnce`, and the DOKS overlay does not use a shared
`ternzer-data` PVC. API and worker `/data` is an `emptyDir` for transient files, while
build/cron logs are stored in an S3-compatible bucket (DigitalOcean Spaces).

Create a Spaces bucket, e.g. `ternzer-logs`, with access keys scoped to that bucket.
Update `patch-configmap.yaml` for your region/bucket/prefix:

```env
DP_LOG_STORE=spaces
DP_SPACES_ENDPOINT=https://blr1.digitaloceanspaces.com
DP_SPACES_REGION=blr1
DP_SPACES_BUCKET=ternzer-logs
DP_SPACES_PREFIX=prod
DP_SPACES_PATH_STYLE=false
```

Add the credentials to `ternzer-env`:

```env
DP_SPACES_ACCESS_KEY=<spaces-access-key>
DP_SPACES_SECRET_KEY=<spaces-secret-key>
```

The worker mirrors build logs to Spaces in chunks while building; API reads/polls those
chunks for `/logs` and SSE streaming. Cron output is appended to the same log store.
Customer volumes still use DOKS `do-block-storage` (`ReadWriteOnce`) via
`DP_K8S_STORAGE_CLASS`.

## 6. Monitoring

Install kube-prometheus-stack so the configured service URL exists:

```bash
helm repo add prometheus-community https://prometheus-community.github.io/helm-charts
helm repo update
helm install monitoring prometheus-community/kube-prometheus-stack \
  -n monitoring --create-namespace
```

If your Helm release/name differs, update `DP_K8S_PROMETHEUS_URL` in `patch-configmap.yaml`.
Configure Grafana dashboards and alerts for API/worker, Postgres, builds, nodes, PVCs, and TLS expiry.

## 7. Secrets

```bash
kubectl create namespace ternzer
kubectl create namespace dp-builds

# Control-plane image pull + Kaniko push credentials
kubectl -n ternzer create secret docker-registry ternzer-registry \
  --docker-server=registry.digitalocean.com \
  --docker-username=<token> --docker-password=<token> --docker-email=<email>
kubectl -n dp-builds create secret generic ternzer-registry \
  --type=kubernetes.io/dockerconfigjson --from-file=.dockerconfigjson=$HOME/.docker/config.json

# Application env (use real domain, managed DB URL, DP_SECRET_KEY, SMTP, Polar, etc.)
# Required:
#   DP_ENV=production
#   DP_DB_URL / DP_DB_USER / DP_DB_PASSWORD
#   DP_SECRET_KEY / DP_API_TOKEN / DP_ADMIN_TOKEN / DP_PLATFORM_ADMIN_EMAILS
#   DP_DASHBOARD_URL / DP_APPS_DOMAIN / DP_COOKIE_SECURE=true
#   DP_IMAGE_PREFIX=registry.digitalocean.com/ternzer
#   DP_SPACES_ACCESS_KEY / DP_SPACES_SECRET_KEY
#   DP_SMTP_* / DP_MAIL_FROM
#   DP_POLAR_* (live)
#   DP_SIGNUP_ENABLED=false
kubectl -n ternzer create secret generic ternzer-env --from-env-file=ternzer.env

# Pod-reachable kubeconfig for Kubernetes runtime/build Jobs (least-privilege RBAC)
kubectl -n ternzer create secret generic ternzer-kubeconfig \
  --from-file=config=ternzer-kubeconfig.yaml
```

## 8. Preflight and deploy

```bash
sh scripts/doks-preflight.sh
kubectl apply -k deploy/k8s/overlays/digitalocean
kubectl -n ternzer rollout status deployment/api
kubectl -n ternzer rollout status deployment/worker
kubectl -n ternzer rollout status deployment/web
```

Verify:

```bash
kubectl -n ternzer get pods,svc,ingress,pvc
kubectl -n ternzer logs deploy/api --tail=100
kubectl -n ternzer logs deploy/worker --tail=100
DP_URL=https://console.<domain> sh scripts/smoke-test.sh
```

Register the DOKS cluster as a runtime node with capacity matching the **runtime pool**
(not total cluster capacity):

- kind: `KUBERNETES`
- name: `doks-prod`
- kubeContext: blank/default
- capacity: e.g. autoscaling target / planned runtime pool CPU and memory
- state: `ONLINE`

## 9. Backups and operations

- Back up managed Postgres via automatic PITR + encrypted dumps to DO Spaces.
- Schedule PVC `VolumeSnapshot`s and test restore into a separate PVC.
- Run `scripts/restore-drill.sh` on a temporary Postgres database periodically.
- Configure alerting + on-call; keep the VPS as rollback until DOKS validation passes.
- Migrate existing Docker workloads with `scripts/migrate-docker-volume-to-pvc.sh` and
  drain old runtime nodes only after verification.
