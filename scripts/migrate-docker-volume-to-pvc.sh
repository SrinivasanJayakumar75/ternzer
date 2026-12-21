#!/usr/bin/env sh
# Migrate a Docker named volume into a Kubernetes PersistentVolumeClaim.
# The source volume is read-only; the target PVC is created if missing. The import pod
# is removed afterwards. Stop the source service before running.
# Usage: sh scripts/migrate-docker-volume-to-pvc.sh <docker-volume> <namespace> <pvc> <size> [storage-class]
set -eu

if [ $# -lt 4 ]; then
  echo "usage: $0 <docker-volume> <namespace> <pvc> <size> [storage-class]" >&2
  exit 2
fi

volume=$1
ns=$2
pvc=$3
size=$4
class=${5:-}

docker volume inspect "$volume" >/dev/null 2>&1 || {
  echo "docker volume not found: $volume" >&2
  exit 1
}

tmpdir=$(mktemp -d)
tarfile="${tmpdir}/volume.tar.gz"
pod="dp-volume-import-$$"

cleanup() {
  kubectl delete pod "$pod" -n "$ns" --ignore-not-found=true >/dev/null 2>&1 || true
  rm -rf "$tmpdir"
}
trap cleanup EXIT

echo "==> Archiving Docker volume ${volume}"
docker run --rm \
  -v "${volume}:/data:ro" \
  -v "${tmpdir}:/backup" \
  alpine:3.20 sh -euc "tar czf /backup/volume.tar.gz -C /data ."

storage=""
if [ -n "$class" ]; then
  storage="  storageClassName: ${class}"
fi
if ! kubectl get pvc "$pvc" -n "$ns" >/dev/null 2>&1; then
  echo "==> Creating PVC ${ns}/${pvc} (${size})"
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
EOF
fi

bound=0
for _ in $(seq 1 150); do
  phase=$(kubectl get pvc "$pvc" -n "$ns" -o jsonpath='{.status.phase}' 2>/dev/null || true)
  if [ "$phase" = "Bound" ]; then
    bound=1
    break
  fi
  sleep 2
done
if [ "$bound" -ne 1 ]; then
  echo "PVC ${ns}/${pvc} did not become Bound" >&2
  exit 1
fi

echo "==> Starting import pod ${pod}"
kubectl apply -f - <<EOF
apiVersion: v1
kind: Pod
metadata:
  name: ${pod}
  namespace: ${ns}
  labels:
    dp.managed: "true"
spec:
  restartPolicy: Never
  containers:
    - name: import
      image: alpine:3.20
      command: ["sh", "-c", "sleep 3600"]
      volumeMounts:
        - name: data
          mountPath: /data
  volumes:
    - name: data
      persistentVolumeClaim:
        claimName: ${pvc}
EOF

kubectl wait --for=condition=Ready "pod/${pod}" -n "$ns" --timeout=120s >/dev/null
echo "==> Copying archive into PVC"
kubectl cp "$tarfile" "${ns}/${pod}:/tmp/volume.tar.gz" -c import
kubectl exec -n "$ns" "$pod" -c import -- sh -euc \
  "tar xzf /tmp/volume.tar.gz -C /data && rm -f /tmp/volume.tar.gz"

echo "Docker volume ${volume} migrated into pvc ${ns}/${pvc}."
echo "Next: create a new deployment/service using this PVC or restore via backup workflow."
