#!/usr/bin/env sh
# Restore a Kubernetes VolumeSnapshot into a new PVC (requires snapshot CRDs/controller).
# Usage: sh scripts/k8s-volume-restore.sh <namespace> <snapshot-name> <new-pvc-name> <size> [storage-class]
set -eu

if [ $# -lt 4 ]; then
  echo "usage: $0 <namespace> <snapshot-name> <new-pvc-name> <size> [storage-class]" >&2
  exit 2
fi

ns=$1
snap=$2
pvc=$3
size=$4
class=${5:-}

kubectl get volumesnapshot "$snap" -n "$ns" >/dev/null
storage=""
if [ -n "$class" ]; then
  storage="  storageClassName: ${class}"
fi

kubectl apply -f - <<EOF
apiVersion: v1
kind: PersistentVolumeClaim
metadata:
  name: ${pvc}
  namespace: ${ns}
  labels:
    dp.managed: "true"
spec:
${storage}
  accessModes:
    - ReadWriteOnce
  resources:
    requests:
      storage: ${size}
  dataSource:
    apiGroup: snapshot.storage.k8s.io
    kind: VolumeSnapshot
    name: ${snap}
EOF

echo "pvc ${ns}/${pvc} requested from snapshot/${snap}"
