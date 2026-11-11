#!/usr/bin/env bash
# Sets one secret in the server's .env from a hidden prompt, so it is never typed into a chat or left in shell history
# (Decision 90; v2 plan item 1.12). Run ON THE SERVER, in /opt/careerguidance, in a terminal (it needs a keyboard):
#
#   ssh -t -i <key> opc@132.145.67.147 'cd /opt/careerguidance && bash scripts/server-secret.sh CLOUDFLARE_TUNNEL_TOKEN'
#
# Only the four names the runbook lists are accepted. The value is not echoed and not printed; only its length is.
set -euo pipefail

cd "$(dirname "$0")/.."
name="${1:-}"
case "$name" in
  APP_LLM_API_KEY | CLOUDFLARE_TUNNEL_TOKEN | SMTP_PASSWORD | ADMIN_INITIAL_PASSWORD | APP_WEBSEARCH_API_KEY | GOOGLE_CLIENT_ID | GOOGLE_CLIENT_SECRET) ;;
  *) echo "usage: bash scripts/server-secret.sh APP_LLM_API_KEY|CLOUDFLARE_TUNNEL_TOKEN|SMTP_PASSWORD|ADMIN_INITIAL_PASSWORD|APP_WEBSEARCH_API_KEY|GOOGLE_CLIENT_ID|GOOGLE_CLIENT_SECRET" >&2; exit 2 ;;
esac
[ -f .env ] || { echo ".env not found: run scripts/server-env.sh first." >&2; exit 1; }

read -r -s -p "Paste the value for $name, then press Enter: " value
echo
value="$(printf '%s' "$value" | tr -d '[:space:]')"
[ -n "$value" ] || { echo "Nothing entered: .env unchanged." >&2; exit 1; }

NAME="$name" VALUE="$value" python3 - <<'PY'
import os, re, pathlib
name, value = os.environ["NAME"], os.environ["VALUE"]
p = pathlib.Path(".env")
s = p.read_text()
line = f"{name}={value}"
if re.search(rf"(?m)^{name}=", s):
    s = re.sub(rf"(?m)^{name}=.*$", lambda m: line, s)
else:
    s = s.rstrip("\n") + "\n" + line + "\n"
p.write_text(s)
PY
chmod 600 .env
echo "$name set (${#value} characters)."
