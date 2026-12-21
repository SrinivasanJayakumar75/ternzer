#!/usr/bin/env sh
# Restore a compressed tar produced by volume-backup.sh into a Docker named volume.
# This overwrites the current contents of the volume. Stop the service first.
# Usage: sh scripts/volume-restore.sh <volume-name> <input.tar.gz>
set -eu

if [ $# -ne 2 ]; then
  echo "usage: $0 <volume-name> <input.tar.gz>" >&2
  exit 2
fi

volume=$1
input=$2
[ -f "$input" ] || { echo "backup not found: $input" >&2; exit 1; }
indir=$(cd "$(dirname "$input")" && pwd)
file=$(basename "$input")

docker volume create "$volume" >/dev/null
docker run --rm \
  -v "${volume}:/data" \
  -v "${indir}:/backup:ro" \
  alpine:3.20 sh -euc "find /data -mindepth 1 -maxdepth 1 -exec rm -rf {} + && tar xzf '/backup/${file}' -C /data"

echo "volume ${volume} restored from ${indir}/${file}"
