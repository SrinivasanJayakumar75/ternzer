# Single-VPS K3s deployment overlay

This overlay is for **one Bluehost/VPS host running K3s** as a staging / invite-only
beta environment. It is **not** a 10k-customer public production architecture (single point
of failure, single-node local-path storage, single-replica Postgres).

It changes the base manifests for K3s:

- `ternzer-data` PVC uses `ReadWriteOnce` (K3s local-path)
- console Ingress uses `ingressClassName: traefik`
- configmap uses Traefik ingress with `DP_K8S_INGRESS_CLASS=traefik`,
  `DP_K8S_INGRESS_NAMESPACE=kube-system`, `DP_K8S_CLUSTER_ISSUER=letsencrypt-prod`,
  `DP_BUILD_MODE=kubernetes`, `DP_REGISTRY_PUSH=true`
- API and worker mount a kubeconfig secret `ternzer-kubeconfig`
- adds a single-replica Postgres StatefulSet/PVC (`postgres` service) for single-node beta

## Prerequisites on the VPS

- Ubuntu 22.04/24.04 or Debian 12, root access
- 4+ vCPU / 8 GB RAM recommended (16 GB if running customer containers/builds)
- Public IPv4; DNS `console.<domain>` and `*.apps.<domain>` pointing to it
- Ports 80/443 reachable; stop any existing Compose stack using them
- `cert-manager` installed with a `letsencrypt-prod` ClusterIssuer using class `traefik`
- A private registry (GHCR/ECR/GCR) with control-plane and customer-image push/pull creds
- `kubectl` (K3s includes it via `/etc/rancher/k3s/k3s.yaml`)

## Prepare (run on VPS as root)

```bash
# 1. Install K3s (Traefik + ServiceLB included)
curl -sfL https://get.k3s.io | sh -
mkdir -p ~/.kube
cp /etc/rancher/k3s/k3s.yaml ~/.kube/config
chmod 600 ~/.kube/config
kubectl get nodes

# 2. Install cert-manager (simplified; pin the version you validate)
kubectl apply -f https://github.com/cert-manager/cert-manager/releases/download/v1.15.3/cert-manager.yaml
# wait for cert-manager pods

# 3. Create the Let's Encrypt ClusterIssuer (save as letsencrypt.yaml)
cat > letsencrypt.yaml <<'EOF'
apiVersion: cert-manager.io/v1
kind: ClusterIssuer
metadata:
  name: letsencrypt-prod
spec:
  acme:
    server: https://acme-v02.api.letsencrypt.org/directory
    email: ops@yourdomain.com
    privateKeySecretRef:
      name: letsencrypt-prod
    solvers:
      - http01:
          ingress:
            class: traefik
EOF
kubectl apply -f letsencrypt.yaml
```

## Deploy Ternzer

```bash
# 1. Create namespaces
kubectl create namespace ternzer
kubectl create namespace dp-builds

# 2. Registry pull/push secrets
kubectl -n ternzer create secret docker-registry ternzer-registry \
  --docker-server=ghcr.io --docker-username=<user> --docker-password=<token> --docker-email=<email>
kubectl -n dp-builds create secret generic ternzer-registry \
  --type=kubernetes.io/dockerconfigjson \
  --from-file=.dockerconfigjson=$HOME/.docker/config.json

# 3. Postgres secret
kubectl -n ternzer create secret generic ternzer-postgres \
  --from-literal=POSTGRES_DB=dp \
  --from-literal=POSTGRES_USER=dp \
  --from-literal=POSTGRES_PASSWORD=<strong password>

# 4. App env secret (use the in-cluster Postgres service URL)
kubectl -n ternzer create secret generic ternzer-env \
  --from-literal=DP_DB_URL='jdbc:postgresql://postgres:5432/dp' \
  --from-literal=DP_DB_USER='dp' \
  --from-literal=DP_DB_PASSWORD='<strong password>' \
  --from-literal=DP_SECRET_KEY='<48-byte random>' \
  --from-literal=DP_API_TOKEN='<random>' \
  --from-literal=DP_ADMIN_TOKEN='<random>' \
  --from-literal=DP_PLATFORM_ADMIN_EMAILS='owner@example.com' \
  --from-literal=DP_DASHBOARD_URL='https://console.example.com' \
  --from-literal=DP_APPS_DOMAIN='apps.example.com' \
  --from-literal=DP_IMAGE_PREFIX='ghcr.io/<org>/ternzer' \
  --from-literal=DP_COOKIE_SECURE='true' \
  --from-literal=DP_SIGNUP_ENABLED='false' \
  --from-literal=DP_SMTP_HOST='smtp.hostinger.com' \
  --from-literal=DP_SMTP_PORT='587' \
  --from-literal=DP_SMTP_USERNAME='contact@ternzer.com' \
  --from-literal=DP_SMTP_PASSWORD='<mailbox password>' \
  --from-literal=DP_MAIL_FROM='contact@ternzer.com'

# 5. Kubeconfig the app uses to manage workspace namespaces/build Jobs
# Create a least-privilege service account/kubeconfig on this K3s cluster (see docs/runtime-nodes.md)
kubectl -n ternzer create secret generic ternzer-kubeconfig \
  --from-file=config=/root/ternzer-kubeconfig.yaml

# 6. Edit deploy/k8s/ingress.yaml host to your real console domain, and deploy/k8s/api.yaml,
# worker.yaml, web.yaml image tags to your registry images.
# Then apply the single-VPS overlay:
kubectl apply -k deploy/k8s/overlays/single-vps

# 7. Wait and check
kubectl -n ternzer rollout status statefulset/postgres
kubectl -n ternzer rollout status deployment/api
kubectl -n ternzer rollout status deployment/worker
kubectl -n ternzer rollout status deployment/web
curl -fsS https://console.example.com/api/v1/public/config
```

## Notes

- `ternzer-kubeconfig.yaml` must use a ServiceAccount with RBAC for namespaces,
  deployments, jobs, services, ingresses, secrets, configmaps, PVCs, networkpolicies and
  resourcequotas. The K3s admin kubeconfig works but is not least privilege.
- `DP_K8S_PROMETHEUS_URL` is blank in this overlay; Kubernetes customer metrics/bandwidth
  caps need a Prometheus/cAdvisor deployment before enabling public signup.
- For single-VPS beta, keep `DP_SIGNUP_ENABLED=false`; this is not a 10k launch setup.
