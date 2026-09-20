#!/usr/bin/env bash
# Health check for all seven platform services. Exits 0 only if all pass.
#
# Run from the repository root:  bash scripts/health-check.sh
#
# By default each check is retried until it passes or HEALTHCHECK_TIMEOUT
# seconds elapse, because the stack is not ready the instant `docker compose
# up -d` returns - Spring Boot needs roughly 30 seconds and the Vite dev server
# 10 to 15. Checking once immediately after start reports failures that are
# only earliness, which is worse than not checking at all.
#
#   bash scripts/health-check.sh              # wait up to 120s per service
#   bash scripts/health-check.sh --no-wait    # single attempt, no retry
#   HEALTHCHECK_TIMEOUT=300 bash scripts/health-check.sh
set -u

cd "$(dirname "$0")/.."

if [ -f .env ]; then
  set -a
  # shellcheck disable=SC1091
  source .env
  set +a
fi

TIMEOUT="${HEALTHCHECK_TIMEOUT:-120}"
if [ "${1:-}" = "--no-wait" ]; then
  TIMEOUT=0
fi

pass=0
fail=0
started=$(date +%s)

# --- individual probes: each exits 0 when the service is ready ---------------

probe_db() {
  docker exec "${DB_CONTAINER:-careerguidance-db-1}" \
    pg_isready -U "${POSTGRES_USER:-careerguidance}" -d "${POSTGRES_DB:-careerguidance}"
}

probe_ollama() {
  docker exec "${OLLAMA_CONTAINER:-careerguidance-ollama-1}" ollama list
}

probe_http() {
  local url="$1" expect="${2:-200}"
  [ "$(curl -s -o /dev/null -w '%{http_code}' --max-time 5 "$url" 2>/dev/null)" = "$expect" ]
}

# --- retry wrapper -----------------------------------------------------------

await() {
  local name="$1"
  shift
  local deadline=$(( $(date +%s) + TIMEOUT ))
  local waited_from
  waited_from=$(date +%s)

  while :; do
    if "$@" >/dev/null 2>&1; then
      local waited=$(( $(date +%s) - waited_from ))
      if [ "$waited" -gt 2 ]; then
        printf '[PASS] %s (ready after %ds)\n' "$name" "$waited"
      else
        printf '[PASS] %s\n' "$name"
      fi
      pass=$(( pass + 1 ))
      return 0
    fi
    [ "$(date +%s)" -ge "$deadline" ] && break
    sleep 3
  done

  if [ "$TIMEOUT" -eq 0 ]; then
    printf '[FAIL] %s - not responding\n' "$name"
  else
    printf '[FAIL] %s - still not ready after %ds\n' "$name" "$TIMEOUT"
  fi
  fail=$(( fail + 1 ))
  return 1
}

# --- the seven services ------------------------------------------------------

await "db (PostgreSQL + pgvector)"              probe_db
await "backend (Spring Boot, /actuator/health)" probe_http "http://localhost:${BACKEND_PORT:-8080}/actuator/health"
await "recommender (FastAPI, /health)"          probe_http "http://localhost:${RECOMMENDER_PORT:-8000}/health"
await "frontend (React/Vite, /)"                probe_http "http://localhost:${FRONTEND_PORT:-5173}/"
await "ollama (model server, ollama list)"      probe_ollama
await "mail (Mailpit, web inbox)"               probe_http "http://localhost:${MAILPIT_UI_PORT:-8025}/"
await "caddy (reverse proxy, serves frontend)"  probe_http "http://localhost:${HTTP_PORT:-80}/"

echo
echo "Passed: $pass / 7   (total $(( $(date +%s) - started ))s)"

if [ "$fail" -gt 0 ]; then
  echo
  echo "For a failing service, look at its logs:"
  echo "  docker compose logs --tail=50 <service>"
  exit 1
fi
exit 0
