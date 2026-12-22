#!/usr/bin/env sh
# Read-only preflight for DigitalOcean Kubernetes (DOKS) deployment.
# Usage: sh scripts/doks-preflight.sh
set -eu

failures=0
warn() { echo "WARN: $*" >&2; }
fail() { echo "FAIL: $*" >&2; failures=$((failures + 1)); }
ok() { echo "OK:   $*"; }

command -v kubectl >/dev/null 2>&1 || { echo "kubectl is required" >&2; exit 1; }
kubectl get nodes >/dev/null 2>&1 || { echo "cannot reach Kubernetes cluster" >&2; exit 1; }
ok "kubectl connected to cluster"

kubectl get ingressclass nginx >/dev/null 2>&1 && ok "ingressclass nginx exists" || fail "ingressclass nginx missing (install ingress-nginx)"
kubectl get storageclass do-block-storage >/dev/null 2>&1 && ok "do-block-storage exists" || fail "do-block-storage storageclass missing"
kubectl get storageclass nfs-client >/dev/null 2>&1 && ok "nfs-client exists" || fail "nfs-client storageclass missing (needed for ternzer-data)"
kubectl get clusterissuer letsencrypt-prod >/dev/null 2>&1 && ok "ClusterIssuer letsencrypt-prod exists" || fail "ClusterIssuer letsencrypt-prod missing"

for ns in ternzer dp-builds; do
  kubectl get namespace "$ns" >/dev/null 2>&1 && ok "namespace $ns exists" || fail "namespace $ns missing"
done

for secret in ternzer-env ternzer-registry ternzer-kubeconfig; do
  kubectl -n ternzer get secret "$secret" >/dev/null 2>&1 && ok "secret ternzer/$secret exists" || fail "secret ternzer/$secret missing"
done
kubectl -n dp-builds get secret ternzer-registry >/dev/null 2>&1 && ok "secret dp-builds/ternzer-registry exists" || fail "secret dp-builds/ternzer-registry missing"

for pool in system runtime build; do
  count=$(kubectl get nodes -l "ternzer.io/pool=$pool" --no-headers 2>/dev/null | wc -l | tr -d ' ')
  if [ "${count:-0}" -gt 0 ]; then
    ok "node pool label ternzer.io/pool=$pool (${count} node(s))"
  else
    warn "no nodes labeled ternzer.io/pool=$pool; check node pool sizing or label nodes"
  fi
done

kubectl -n monitoring get svc monitoring-kube-prometheus-prometheus >/dev/null 2>&1 \
  && ok "monitoring Prometheus service exists" \
  || warn "monitoring-kube-prometheus-prometheus service not found; update DP_K8S_PROMETHEUS_URL"

if [ "$failures" -gt 0 ]; then
  echo "DOKS preflight failed with $failures error(s)." >&2
  exit 1
fi
echo "DOKS preflight passed."
