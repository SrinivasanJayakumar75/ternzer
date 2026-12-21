# 4 GB / 2 vCPU beta overlay

This overlay is **only for the temporary small VPS beta**. It layers on top of
`../single-vps` and does not modify `deploy/k8s/base` or the production/10k manifests.

What it changes:

- API, worker, web: 1 replica each
- Lower CPU/memory requests and limits for 4 GB RAM
- Removes HorizontalPodAutoscalers and PodDisruptionBudgets
- Postgres: smaller resources, 15Gi PVC, `shared_buffers=128MB`, `max_connections=40`
- ConfigMap: `DP_WORKER_CONCURRENCY=1`, `DP_DB_POOL_SIZE=4`, `DP_SCHEDULER_THREADS=2`,
  `DP_BUILD_CONCURRENCY=1`, `DP_BUILD_MEMORY_MB=768`, `DP_BUILD_CPU_LIMIT=0.5`,
  `DP_K8S_PROMETHEUS_URL=""`

## Deploy on 4 GB beta VPS

```bash
# after K3s + cert-manager + namespaces/secrets are ready
kubectl apply -k deploy/k8s/overlays/beta-4gb
kubectl -n ternzer get pods -w
```

Set the runtime node capacity lower than the host to leave headroom for K3s and Postgres:

- `kind: KUBERNETES`
- CPU capacity: `1.0`
- Memory capacity MB: `1024`
- state: `ONLINE`

Keep `DP_SIGNUP_ENABLED=false`. This is a beta/staging target, not a 10k-customer target.

## Moving to a larger VPS later

When moving to the 96 GB VPS, use the existing production/`single-vps` configuration
instead of this overlay. Nothing in the base/10k manifests needs to be reverted.
