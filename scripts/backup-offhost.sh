#!/usr/bin/env bash
# Create a control-plane dump and copy all backups to an rclone remote.
# Requires: rclone configured, for example `rclone config` -> remote `b2`.
# Set DP_BACKUP_REMOTE in .env, e.g. b2:ternzer-backups/console
set -euo pipefail

cd "$(dirname "$0")/.."

if [ ! -f .env ]; then
  echo "ERROR: .env is missing." >&2
  exit 1
fi

remote=$(grep -E '^DP_BACKUP_REMOTE=' .env | tail -n1 | cut -d= -f2- | sed 's/^"//;s/"$//' || true)
if [ -z "$remote" ]; then
  echo "ERROR: DP_BACKUP_REMOTE is not set in .env." >&2
  exit 2
fi
if ! command -v rclone >/dev/null 2>&1; then
  echo "ERROR: rclone is not installed. Install it and configure the remote first." >&2
  exit 2
fi

bash scripts/backup-now.sh
rclone copy backups "$remote" --include "ternzer-*.sql.gz" --stats-one-line

echo "Backups copied to $remote"
