#!/usr/bin/env sh
# Restore a backup into an isolated temporary Postgres container and verify it.
# Does not touch the production database.
# Usage: sh scripts/restore-drill.sh backups/ternzer-YYYYMMDD-HHMMSS.sql.gz
set -eu

if [ $# -ne 1 ]; then
  echo "usage: $0 <backup.sql.gz>" >&2
  exit 2
fi

backup=$1
[ -f "$backup" ] || { echo "backup not found: $backup" >&2; exit 1; }

container="ternzer-restore-drill-$$"
cleanup() {
  docker rm -f "$container" >/dev/null 2>&1 || true
}
trap cleanup EXIT

echo "==> Starting temporary Postgres (${container})"
docker run -d --name "$container" \
  -e POSTGRES_USER=dp \
  -e POSTGRES_PASSWORD=drill \
  -e POSTGRES_DB=dp \
  postgres:16-alpine >/dev/null

ready=0
for _ in $(seq 1 60); do
  if docker exec "$container" pg_isready -U dp -d dp >/dev/null 2>&1; then
    ready=1
    break
  fi
  sleep 1
done
if [ "$ready" -ne 1 ]; then
  echo "temporary Postgres did not become ready" >&2
  exit 1
fi

echo "==> Restoring ${backup}"
gunzip -c "$backup" | docker exec -i "$container" psql -v ON_ERROR_STOP=1 -U dp -d dp >/dev/null

tables=$(docker exec "$container" psql -U dp -d dp -tAc \
  "select count(*) from information_schema.tables where table_schema='public'")
migrations=$(docker exec "$container" psql -U dp -d dp -tAc \
  "select count(*) from flyway_schema_history where success")
if [ "${tables:-0}" -lt 10 ] || [ "${migrations:-0}" -lt 1 ]; then
  echo "restore verification failed (tables=${tables:-0}, migrations=${migrations:-0})" >&2
  exit 1
fi

echo "Restore drill passed: ${tables} tables, ${migrations} successful migrations."
