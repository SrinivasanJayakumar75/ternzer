#!/usr/bin/env sh
# Create a Kubernetes VolumeSnapshot for a workspace PVC (requires snapshot CRDs/controller).
# Usage: sh scripts/k8s-volume-snapshot.sh <namespace> <pvc-name> <snapshot-name> [snapshot-class]
set -eu

if [ $# -lt 3 ]; then
  echo "usage: $0 <namespace> <pvc-name> <snapshot-name> [snapshot-class]" >&2
  exit 2
fi

ns=$1
pvc=$2
name=$3
class=${4:-}

kubectl get pvc "$pvc" -n "$ns" >/dev/null
if [ -n "$class" ]; then
  kubectl apply -f - <<EOF
apiVersion: snapshot.storage.k8s.io/v1
kind: VolumeSnapshot
metadata:
  name: ${name}
  namespace: ${ns}
  labels:
    dp.managed: "true"
spec:
  volumeSnapshotClassName: ${class}
  source:
    persistentVolumeClaimName: ${pvc}
EOF
else
  kubectl apply -f - <<EOF
apiVersion: snapshot.storage.k8s.io/v1
kind: VolumeSnapshot
metadata:
  name: ${name}
  namespace: ${ns}
  labels:
    dp.managed: "true"
spec:
  source:
    persistentVolumeClaimName: ${pvc}
EOF
fi

echo "snapshot ${ns}/${name} requested from pvc/${pvc}"
