#!/usr/bin/env bash
# Build and start the production stack on a VPS.
set -euo pipefail

cd "$(dirname "$0")/.."

if [ ! -f .env ]; then
  echo "ERROR: .env is missing. Copy .env.production.example first." >&2
  exit 1
fi

bash scripts/preflight-prod.sh

runtime_mode=$(grep -E '^DP_RUNTIME_MODE=' .env | tail -n1 | cut -d= -f2- | tr -d '"' || true)
COMPOSE=(docker compose -f docker-compose.yml -f docker-compose.prod.yml)
if [ "$runtime_mode" = "remote" ]; then
  COMPOSE+=(-f docker-compose.remote.yml)
fi
if [ -f data/buildkit/certs/ca.pem ]; then
  COMPOSE+=(-f docker-compose.buildkit-tls.yml)
fi

# Create this as the deploy user so host-side backup/restore scripts can write here.
mkdir -p backups

echo
echo "==> Building images"
"${COMPOSE[@]}" build --pull

echo
echo "==> Starting production stack"
"${COMPOSE[@]}" up -d --remove-orphans

echo
echo "==> Waiting for the API health endpoint"
healthy=0
for _ in $(seq 1 90); do
  if curl -fsS http://127.0.0.1:8090/actuator/health >/dev/null 2>&1; then
    healthy=1
    break
  fi
  sleep 2
done

if [ "$healthy" -ne 1 ]; then
  echo "API did not become healthy within 3 minutes." >&2
  "${COMPOSE[@]}" ps >&2
  "${COMPOSE[@]}" logs --tail=100 api >&2
  exit 1
fi

echo
echo "==> Stack status"
"${COMPOSE[@]}" ps

echo
echo "==> Recent API log"
"${COMPOSE[@]}" logs --tail=30 api

console_host=$(grep -E '^DP_CONSOLE_HOST=' .env | tail -n1 | cut -d= -f2- | sed 's/^"//;s/"$//' || true)
echo
echo "Deployment complete."
echo "Check:"
echo "  https://${console_host}"
echo "  curl -fsS https://${console_host}/api/v1/public/config"
