#!/usr/bin/env bash
# Writes the server's .env (Decision 90; v2 plan item 1.12). Run ON THE SERVER, from /opt/careerguidance, once:
#
#   bash scripts/server-env.sh
#
# It writes every value that is not secret, and generates the database password and the signing key in place, without displaying
# them. It leaves four lines empty for Muiyuro to paste (runbook, "The server's .env"): APP_LLM_API_KEY, CLOUDFLARE_TUNNEL_TOKEN,
# SMTP_PASSWORD and ADMIN_INITIAL_PASSWORD. It refuses to overwrite an existing .env.
set -euo pipefail

cd "$(dirname "$0")/.."
if [ -e .env ]; then
  echo ".env already exists: not overwriting it. Edit it by hand (nano .env)." >&2
  exit 1
fi

umask 077
{
  cat <<'EOF'
# The server's .env (Decision 90). Written by scripts/server-env.sh. Git-ignored: it lives only on this machine.
COMPOSE_PROFILES=server
FRONTEND_MODE=static

POSTGRES_DB=careerguidance
POSTGRES_USER=careerguidance
POSTGRES_PORT=5432
BACKEND_PORT=8080
RECOMMENDER_PORT=8000
FRONTEND_PORT=5173
OLLAMA_PORT=11434
OLLAMA_MODELS_HOST_PATH=/opt/ollama

# Caddy behind the Cloudflare tunnel: plain HTTP on loopback only (v2 plan 6.2).
SITE_ADDRESS=:80
HTTP_PORT=80
HTTPS_PORT=443
CADDY_BIND=127.0.0.1

APP_BASE_URL=https://careers.stream.sarl
REGISTRATION_EMAIL_DOMAINS=strathmore.edu
ADMIN_EMAIL=admin@stream.sarl

# Resend (task 5.11). Port 587, never 465 (gotcha T32).
SMTP_HOST=smtp.resend.com
SMTP_PORT=587
SMTP_USERNAME=resend
MAIL_FROM=no-reply@send.stream.sarl

# Mailpit does not run on the server; its ports are only read by the development profile.
MAILPIT_SMTP_PORT=1025
MAILPIT_UI_PORT=8025

EOF
  echo "POSTGRES_PASSWORD=$(openssl rand -hex 24)"
  echo "JWT_SIGNING_KEY=$(openssl rand -base64 32)"
  cat <<'EOF'

# Muiyuro pastes these four, straight after the = (runbook, "The server's .env"). Nothing starts without the first two.
APP_LLM_API_KEY=
CLOUDFLARE_TUNNEL_TOKEN=
SMTP_PASSWORD=
ADMIN_INITIAL_PASSWORD=
# Sprint 2 (web search): leave empty until then.
APP_WEBSEARCH_API_KEY=
EOF
} > .env
chmod 600 .env
echo "Wrote .env with its generated secrets (not shown). Four lines are empty: see the runbook."
grep -c . .env | sed 's/^/lines: /'
