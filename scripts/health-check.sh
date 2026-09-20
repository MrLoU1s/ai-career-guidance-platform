#!/usr/bin/env bash
# Health check for all seven platform services. Exits 0 only if all pass.
# Run from the repository root: bash scripts/health-check.sh
set -u

cd "$(dirname "$0")/.."

if [ -f .env ]; then
  set -a
  # shellcheck disable=SC1091
  source .env
  set +a
fi

pass=0
fail=0

check() {
  local name="$1"
  local result="$2"
  if [ "$result" = "ok" ]; then
    echo "[PASS] $name"
    pass=$((pass + 1))
  else
    echo "[FAIL] $name - $result"
    fail=$((fail + 1))
  fi
}

if docker exec careerguidance-db-1 pg_isready -U "${POSTGRES_USER:-careerguidance}" -d "${POSTGRES_DB:-careerguidance}" >/dev/null 2>&1; then
  check "db (PostgreSQL + pgvector)" "ok"
else
  check "db (PostgreSQL + pgvector)" "pg_isready failed"
fi

backend_code=$(curl -s -o /dev/null -w "%{http_code}" "http://localhost:${BACKEND_PORT:-8080}/actuator/health" 2>/dev/null)
if [ "$backend_code" = "200" ]; then
  check "backend (Spring Boot, /actuator/health)" "ok"
else
  check "backend (Spring Boot, /actuator/health)" "HTTP $backend_code"
fi

recommender_code=$(curl -s -o /dev/null -w "%{http_code}" "http://localhost:${RECOMMENDER_PORT:-8000}/health" 2>/dev/null)
if [ "$recommender_code" = "200" ]; then
  check "recommender (FastAPI, /health)" "ok"
else
  check "recommender (FastAPI, /health)" "HTTP $recommender_code"
fi

frontend_code=$(curl -s -o /dev/null -w "%{http_code}" "http://localhost:${FRONTEND_PORT:-5173}/" 2>/dev/null)
if [ "$frontend_code" = "200" ]; then
  check "frontend (React/Vite, /)" "ok"
else
  check "frontend (React/Vite, /)" "HTTP $frontend_code"
fi

if docker exec careerguidance-ollama-1 ollama list >/dev/null 2>&1; then
  check "ollama (model server, ollama list)" "ok"
else
  check "ollama (model server, ollama list)" "ollama list failed"
fi

mail_code=$(curl -s -o /dev/null -w "%{http_code}" "http://localhost:${MAILPIT_UI_PORT:-8025}/" 2>/dev/null)
if [ "$mail_code" = "200" ]; then
  check "mail (Mailpit, web inbox)" "ok"
else
  check "mail (Mailpit, web inbox)" "HTTP $mail_code"
fi

# Caddy is the only public surface; it should serve the frontend on its own port.
caddy_code=$(curl -s -o /dev/null -w "%{http_code}" "http://localhost:${HTTP_PORT:-80}/" 2>/dev/null)
if [ "$caddy_code" = "200" ]; then
  check "caddy (reverse proxy, serves frontend)" "ok"
else
  check "caddy (reverse proxy, serves frontend)" "HTTP $caddy_code"
fi

echo
echo "Passed: $pass / 7"

if [ "$fail" -gt 0 ]; then
  exit 1
fi
exit 0
