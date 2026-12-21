#!/usr/bin/env sh
# Back up a Docker named volume into a compressed tar on the host.
# Usage: sh scripts/volume-backup.sh <volume-name> <output.tar.gz>
# Optional: DOCKER_HOST selects a remote Docker endpoint.
set -eu

if [ $# -ne 2 ]; then
  echo "usage: $0 <volume-name> <output.tar.gz>" >&2
  exit 2
fi

volume=$1
output=$2
outdir=$(cd "$(dirname "$output")" && pwd)
file=$(basename "$output")
mkdir -p "$outdir"

docker volume inspect "$volume" >/dev/null 2>&1 || {
  echo "docker volume not found: $volume" >&2
  exit 1
}

docker run --rm \
  -v "${volume}:/data:ro" \
  -v "${outdir}:/backup" \
  alpine:3.20 sh -euc "tar czf '/backup/${file}' -C /data ."

echo "volume ${volume} backed up to ${outdir}/${file}"
