#!/usr/bin/env sh
# Smoke-test a deployed Ternzer stack. Defaults target the local Compose stack.
#   DP_URL=https://console.example.com DP_HEALTH_URL=http://127.0.0.1:8090/actuator/health \
#     sh scripts/smoke-test.sh
set -eu

BASE=${DP_URL:-http://localhost:3000}
HEALTH=${DP_HEALTH_URL:-http://127.0.0.1:8090/actuator/health}
failures=0

check() {
  name=$1
  url=$2
  body=$(mktemp)
  code=$(curl -fsS --max-time 15 -o "$body" -w '%{http_code}' "$url" 2>/dev/null || true)
  if [ "$code" = "200" ]; then
    echo "OK   $name ($url)"
  else
    echo "FAIL $name ($url) -> HTTP ${code:-error}" >&2
    failures=$((failures + 1))
  fi
  rm -f "$body"
}

check "web" "$BASE/"
check "console route" "$BASE/app"
check "public config" "$BASE/api/v1/public/config"
check "api health" "$HEALTH"

config=$(curl -fsS --max-time 15 "$BASE/api/v1/public/config" 2>/dev/null || true)
case "$config" in
  *'"signupEnabled"'*) echo "OK   public config payload" ;;
  *) echo "FAIL public config payload" >&2; failures=$((failures + 1)) ;;
esac

if [ -n "${DP_APP_URL:-}" ]; then
  check "deployed app" "$DP_APP_URL"
fi

if [ -n "${DP_METRICS_URL:-}" ]; then
  check "prometheus metrics" "$DP_METRICS_URL"
fi

if [ "$failures" -gt 0 ]; then
  echo "Smoke test failed with $failures error(s)." >&2
  exit 1
fi
echo "Smoke test passed."
