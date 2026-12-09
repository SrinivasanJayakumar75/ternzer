#!/usr/bin/env sh
# Restore a logical backup. This replaces the current control-plane database.
# Usage: ./scripts/restore.sh backups/ternzer-20260101-030000.sql.gz
set -eu

cd "$(dirname "$0")/.."

if [ $# -ne 1 ]; then
  echo "usage: $0 <backup.sql.gz>" >&2
  exit 2
fi

backup=$1
if [ ! -f "$backup" ]; then
  echo "backup not found: $backup" >&2
  exit 1
fi

printf 'This will overwrite the Ternzer database. Type "restore" to continue: '
read -r confirm
if [ "$confirm" != "restore" ]; then
  echo "cancelled"
  exit 1
fi

echo "==> Stopping API, worker, and backup"
docker compose stop api worker >/dev/null
docker compose stop backup >/dev/null 2>&1 || true

echo "==> Replacing the public schema"
if ! docker compose exec -T postgres psql -v ON_ERROR_STOP=1 -U dp -d dp \
  -c "drop schema public cascade; create schema public;"; then
  echo "could not reset the database schema; starting API and worker again" >&2
  docker compose start api worker >/dev/null
  exit 1
fi

echo "==> Restoring $backup"
failed=0
if ! gunzip -c "$backup" | docker compose exec -T postgres psql -v ON_ERROR_STOP=1 -U dp -d dp; then
  failed=1
fi

echo "==> Starting API, worker, and backup"
docker compose start api worker >/dev/null
docker compose start backup >/dev/null 2>&1 || true

if [ "$failed" -ne 0 ]; then
  echo "restore failed; API and worker were started so you can inspect the database" >&2
  exit 1
fi

echo "restore complete"
