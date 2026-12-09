#!/usr/bin/env sh
# Create an on-demand logical backup in ./backups.
set -eu
mkdir -p backups
stamp=$(date +%Y%m%d-%H%M%S)
tmp="backups/ternzer-${stamp}.sql"
if ! docker compose exec -T postgres pg_dump --clean --if-exists -U dp -d dp > "$tmp"; then
  rm -f "$tmp"
  echo "backup failed" >&2
  exit 1
fi
gzip "$tmp"
echo "backup written to ${tmp}.gz"
