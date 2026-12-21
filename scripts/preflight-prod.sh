#!/usr/bin/env bash
# Validate .env and the production Compose configuration before a deploy.
set -euo pipefail

cd "$(dirname "$0")/.."

if [ ! -f .env ]; then
  echo "ERROR: .env is missing. Copy .env.production.example first." >&2
  exit 1
fi

COMPOSE=(docker compose -f docker-compose.yml -f docker-compose.prod.yml)
errors=0
warnings=0

get_env() {
  grep -E "^${1}=" .env | tail -n1 | cut -d= -f2- | sed 's/^"//;s/"$//' || true
}

error() {
  echo "ERROR: $*" >&2
  errors=$((errors + 1))
}

warn() {
  echo "WARN:  $*" >&2
  warnings=$((warnings + 1))
}

require_value() {
  local key="$1" value
  value=$(get_env "$key")
  if [ -z "$value" ]; then
    error "$key is empty"
  fi
}

echo "==> Checking required values"
for key in \
  DP_CONSOLE_HOST \
  DP_APPS_DOMAIN \
  DP_INGRESS_IP \
  DP_ACME_EMAIL \
  DP_DASHBOARD_URL \
  DP_SECRET_KEY \
  DP_API_TOKEN \
  DP_DB_PASSWORD; do
  require_value "$key"
done

for key in \
  DP_CONSOLE_HOST \
  DP_APPS_DOMAIN \
  DP_INGRESS_IP \
  DP_ACME_EMAIL \
  DP_DASHBOARD_URL \
  DP_MAIL_FROM \
  DP_BOOTSTRAP_EMAIL; do
  value=$(get_env "$key")
  case "$value" in
    *example.com*|203.0.113.10)
      error "$key still contains the example value"
      ;;
  esac
done

case "$(get_env DP_CONSOLE_HOST)" in
  *://*|*/*) error "DP_CONSOLE_HOST must be a bare hostname, without https:// or a path" ;;
esac
case "$(get_env DP_APPS_DOMAIN)" in
  *://*|*/*) error "DP_APPS_DOMAIN must be a bare domain, without https:// or a path" ;;
esac

secret=$(get_env DP_SECRET_KEY)
if [ -n "$secret" ] && [ "${#secret}" -lt 32 ]; then
  error "DP_SECRET_KEY is too short; use: openssl rand -base64 48"
fi

api_token=$(get_env DP_API_TOKEN)
if [ "$api_token" = "dev-token" ]; then
  error "DP_API_TOKEN must not be the development token"
elif [ -n "$api_token" ] && [ "${#api_token}" -lt 24 ]; then
  error "DP_API_TOKEN is too short; use: openssl rand -base64 36"
fi

db_password=$(get_env DP_DB_PASSWORD)
if [ "$db_password" = "dp" ]; then
  error "DP_DB_PASSWORD must not be the development default"
elif [ -n "$db_password" ] && [ "${#db_password}" -lt 16 ]; then
  error "DP_DB_PASSWORD is too short; generate a random value"
fi

dashboard=$(get_env DP_DASHBOARD_URL)
case "$dashboard" in
  https://*) ;;
  "") ;;
  *) error "DP_DASHBOARD_URL must use https:// in production" ;;
esac

if [ "$(get_env DP_COOKIE_SECURE)" != "true" ]; then
  error "DP_COOKIE_SECURE must be true in production"
fi
if [ "$(get_env DP_SIGNUP_ENABLED)" = "true" ]; then
  warn "DP_SIGNUP_ENABLED=true enables public signups; builds are not sandboxed from the host Docker socket"
fi
if [ "$(get_env DP_TCP_BIND_IP)" = "0.0.0.0" ]; then
  warn "DP_TCP_BIND_IP=0.0.0.0 publishes database/TCP service ports; open only the required firewall ports"
fi
bootstrap_email=$(get_env DP_BOOTSTRAP_EMAIL)
bootstrap_password=$(get_env DP_BOOTSTRAP_PASSWORD)
if [ -z "$bootstrap_password" ]; then
  warn "DP_BOOTSTRAP_PASSWORD is empty; this is fine only after the first owner account exists"
else
  if [ -z "$bootstrap_email" ]; then
    error "DP_BOOTSTRAP_EMAIL is required when DP_BOOTSTRAP_PASSWORD is set"
  fi
  if [ "${#bootstrap_password}" -lt 16 ]; then
    error "DP_BOOTSTRAP_PASSWORD must be at least 16 characters"
  fi
fi

for provider in GOOGLE GITHUB; do
  id=$(get_env "DP_${provider}_CLIENT_ID")
  secret_value=$(get_env "DP_${provider}_CLIENT_SECRET")
  if { [ -n "$id" ] && [ -z "$secret_value" ]; } || { [ -z "$id" ] && [ -n "$secret_value" ]; }; then
    error "DP_${provider}_CLIENT_ID and DP_${provider}_CLIENT_SECRET must both be set or both be empty"
  fi
done

if [ -n "$(get_env DP_POLAR_ACCESS_TOKEN)" ]; then
  require_value DP_POLAR_PRODUCT_ID
  require_value DP_POLAR_HOBBY_PRODUCT_ID
  require_value DP_POLAR_WEBHOOK_SECRET
else
  warn "Polar billing is not configured; checkout and billing pages will remain unavailable"
fi

if [ -z "$(get_env DP_SMTP_HOST)" ]; then
  warn "SMTP is not configured; self-service password reset and password-reset email will be unavailable"
fi

if [ -z "$(get_env DP_BACKUP_REMOTE)" ]; then
  warn "DP_BACKUP_REMOTE is not set; backups will not be copied off-host"
fi

if [ "$(get_env DP_REGISTRY_PUSH)" = "true" ]; then
  prefix=$(get_env DP_IMAGE_PREFIX)
  if [ -z "$prefix" ] || [ "$prefix" = "dp" ]; then
    warn "DP_REGISTRY_PUSH=true but DP_IMAGE_PREFIX is not set to your private registry repository (e.g. ghcr.io/acme/ternzer)"
  fi
  if ! docker info >/dev/null 2>&1; then
    warn "Docker is not reachable on this host; ensure the worker/buildkit and runtime nodes are logged in to DP_IMAGE_PREFIX before deploying"
  fi
else
  warn "DP_REGISTRY_PUSH is false; platform-built images transfer as tar archives between build host and runtime nodes (enable a private registry for multi-node scale)"
fi

for key in DP_WORKER_CONCURRENCY DP_DB_POOL_SIZE DP_SCHEDULER_THREADS; do
  value=$(get_env "$key")
  if [ -n "$value" ] && ! [[ "$value" =~ ^[0-9]+$ ]]; then
    error "$key must be a positive integer"
  fi
done

echo "==> Validating Docker Compose"
if ! "${COMPOSE[@]}" config -q; then
  error "docker compose config failed; fix missing or invalid production variables"
fi

if [ "$errors" -gt 0 ]; then
  echo
  echo "Preflight failed with $errors error(s) and $warnings warning(s)." >&2
  exit 1
fi

echo
if [ "$warnings" -gt 0 ]; then
  echo "Preflight passed with $warnings warning(s). Review warnings before launch."
else
  echo "Preflight passed."
fi
