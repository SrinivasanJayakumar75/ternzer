#!/usr/bin/env bash
# Manage negotiated custom plans through the operator-only Admin API.
#
#   export DP_URL=https://console.ternzer.com
#   export DP_ADMIN_TOKEN=<DP_ADMIN_TOKEN from .env>
#
#   scripts/custom-plan.sh teams [search]
#   scripts/custom-plan.sh get <team-id>
#   scripts/custom-plan.sh set <team-id> '<json>'
#   scripts/custom-plan.sh set <team-id> @custom-plan.json
#   scripts/custom-plan.sh suspend <team-id>
#   scripts/custom-plan.sh resume <team-id>
#   scripts/custom-plan.sh remove <team-id>
set -euo pipefail

BASE="${DP_URL:-http://localhost:8090}"
BASE="${BASE%/}/api/v1/admin"
ADMIN="${DP_ADMIN_TOKEN:-}"
[[ -n "$ADMIN" ]] || { echo "set DP_ADMIN_TOKEN" >&2; exit 1; }

pretty() {
  if command -v jq >/dev/null 2>&1; then jq .; else cat; fi
}

request() {
  local method="$1" path="$2" data="${3:-}"
  local args=(-sS -X "$method" "$BASE$path" -H "X-Admin-Token: $ADMIN" -w $'\n%{http_code}')
  if [[ -n "$data" ]]; then
    args+=(-H "Content-Type: application/json" --data "$data")
  fi
  local out status body
  out=$(curl "${args[@]}")
  status="${out##*$'\n'}"
  body="${out%$'\n'*}"
  if [[ "$status" -lt 200 || "$status" -ge 300 ]]; then
    echo "API error $status: $body" >&2
    exit 1
  fi
  if [[ -n "$body" ]]; then printf '%s\n' "$body" | pretty; fi
}

cmd="${1:-}"
case "$cmd" in
  teams)
    query="${2:-}"
    args=(-sS -G "$BASE/teams" -H "X-Admin-Token: $ADMIN" -w $'\n%{http_code}')
    if [[ -n "$query" ]]; then args+=(--data-urlencode "query=$query"); fi
    out=$(curl "${args[@]}")
    status="${out##*$'\n'}"
    body="${out%$'\n'*}"
    if [[ "$status" -lt 200 || "$status" -ge 300 ]]; then
      echo "API error $status: $body" >&2
      exit 1
    fi
    printf '%s\n' "$body" | pretty
    ;;
  get)
    request GET "/teams/${2:?team-id required}/custom-plan"
    ;;
  set)
    team="${2:?team-id required}"
    payload="${3:?JSON body or @file required}"
    if [[ "$payload" == @* ]]; then payload="$(cat "${payload#@}")"; fi
    request PUT "/teams/$team/custom-plan" "$payload"
    ;;
  suspend)
    request POST "/teams/${2:?team-id required}/custom-plan/suspend"
    ;;
  resume)
    request POST "/teams/${2:?team-id required}/custom-plan/resume"
    ;;
  remove)
    request DELETE "/teams/${2:?team-id required}/custom-plan"
    ;;
  *)
    echo "usage: $0 {teams [query]|get <team-id>|set <team-id> <json|@file>|suspend <team-id>|resume <team-id>|remove <team-id>}" >&2
    exit 2
    ;;
esac
