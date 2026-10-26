#!/usr/bin/env bash
# Health check for the seven probes of the platform. Exits 0 only if all pass. Which seven depends on COMPOSE_PROFILES (Decision 90):
#   development (the default)  db, backend, recommender, frontend (Vite), ollama, mail (Mailpit), caddy
#   the server (profile `server`)  db, backend, recommender, ollama, caddy (serving the production build), cloudflared (the tunnel is
#                              connected), and the public address answering through Cloudflare - the effect, not the container.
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

TIMEOUT="${HEALTHCHECK_TIMEOUT:-150}"
if [ "${1:-}" = "--no-wait" ]; then
  TIMEOUT=0
fi

case ",${COMPOSE_PROFILES:-}," in
  *,server,*) MODE=server ;;
  *) MODE=dev ;;
esac
PUBLIC_URL="${PUBLIC_URL:-${APP_BASE_URL:-}}"

# Probing seven services is pointless if the engine itself is down, and seven
# identical timeouts is a far worse diagnostic than one clear line.
if ! docker info >/dev/null 2>&1; then
  echo "[FAIL] Docker engine is not reachable - is Docker running?"
  echo
  echo "Passed: 0 / 7"
  exit 1
fi

pass=0
fail=0
started=$(date +%s)

# ONE deadline for the whole run, not one per service. The services start in
# parallel, so "ready" is a single event; a per-service timeout would multiply
# by seven and take a quarter of an hour to report a stopped stack.
DEADLINE=$(( started + TIMEOUT ))

# --- individual probes: each exits 0 when the service is ready ---------------

probe_db() {
  docker exec "${DB_CONTAINER:-careerguidance-db-1}" \
    pg_isready -U "${POSTGRES_USER:-careerguidance}" -d "${POSTGRES_DB:-careerguidance}"
}

probe_ollama() {
  docker exec "${OLLAMA_CONTAINER:-careerguidance-ollama-1}" ollama list
}

# The tunnel's own readiness: cloudflared answers only once it holds a connection to Cloudflare's edge.
probe_tunnel() {
  docker exec "${CLOUDFLARED_CONTAINER:-careerguidance-cloudflared-1}" cloudflared tunnel --metrics localhost:2000 ready
}

# The served page, not just a status: the production build's index.html names the app's root element.
probe_page() {
  curl -s --max-time 5 "$1" 2>/dev/null | grep -q 'id="root"'
}

probe_http() {
  local url="$1" expect="${2:-200}"
  [ "$(curl -s -o /dev/null -w '%{http_code}' --max-time 5 "$url" 2>/dev/null)" = "$expect" ]
}

# Caddy answers 200 in development. On the deployed server SITE_ADDRESS is the domain, so the plain-HTTP port answers with a
# redirect to HTTPS (308): the proxy is up and serving, which is what this check asks. Accepting only 200 made the server
# read 6 of 7 for a defect in this script, not in any service.
probe_edge() {
  case "$(curl -s -o /dev/null -w '%{http_code}' --max-time 5 "$1" 2>/dev/null)" in
    200|301|302|307|308) return 0 ;;
    *) return 1 ;;
  esac
}

# --- retry wrapper -----------------------------------------------------------

await() {
  local name="$1"
  shift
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
    [ "$(date +%s)" -ge "$DEADLINE" ] && break
    sleep 3
  done

  if [ "$TIMEOUT" -eq 0 ]; then
    printf '[FAIL] %s - not responding\n' "$name"
  else
    printf '[FAIL] %s - not ready within the %ds budget\n' "$name" "$TIMEOUT"
  fi
  fail=$(( fail + 1 ))
  return 1
}

# --- the seven probes -------------------------------------------------------

await "db (PostgreSQL + pgvector)"              probe_db
await "backend (Spring Boot, /actuator/health)" probe_http "http://localhost:${BACKEND_PORT:-8080}/actuator/health"
await "recommender (FastAPI, /health)"          probe_http "http://localhost:${RECOMMENDER_PORT:-8000}/health"
if [ "$MODE" = server ]; then
  await "ollama (embedding model, ollama list)"   probe_ollama
  await "caddy (serves the production build)"     probe_page "http://localhost:${HTTP_PORT:-80}/"
  await "cloudflared (tunnel connected)"          probe_tunnel
  if [ -n "$PUBLIC_URL" ]; then
    await "public address (through Cloudflare)"   probe_page "$PUBLIC_URL/"
  else
    printf '[FAIL] public address - APP_BASE_URL is not set, so there is nothing to probe
'
    fail=$(( fail + 1 ))
  fi
else
  await "frontend (React/Vite, /)"                probe_http "http://localhost:${FRONTEND_PORT:-5173}/"
  await "ollama (embedding model, ollama list)"   probe_ollama
  await "mail (Mailpit, web inbox)"               probe_http "http://localhost:${MAILPIT_UI_PORT:-8025}/"
  await "caddy (reverse proxy, serves frontend)"  probe_edge "http://localhost:${HTTP_PORT:-80}/"
fi

echo
echo "Passed: $pass / 7   (total $(( $(date +%s) - started ))s)"

if [ "$fail" -gt 0 ]; then
  echo
  echo "For a failing service, look at its logs:"
  echo "  docker compose logs --tail=50 <service>"
  exit 1
fi
exit 0
