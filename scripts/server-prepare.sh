#!/usr/bin/env bash
# Prepares a fresh Oracle Linux 9 (aarch64) instance to run the platform (Decision 90; v2 plan item 1.12). Run ON THE SERVER, as the
# login user (opc), from anywhere:
#
#   bash server-prepare.sh                      # steps 1 to 4
#   bash server-prepare.sh --clone <git-url> [branch]   # also clones into /opt/careerguidance (after the deploy key is registered); branch defaults to v2
#
# It is safe to run again: each step checks before it changes anything. It never prints a secret, and it does not write the
# secrets into .env - the database password and the signing key are generated in place by `server-env.sh`, and the four values only
# Muiyuro holds are pasted by him (runbook, "The server's .env").
#
#   1. grow the root file system into the boot volume (gotcha T16)
#   2. install git and Docker Engine with its Compose plugin, from Docker's own repository, and let this user run it
#   3. create /opt/careerguidance and /opt/ollama (the embedding model's store)
#   4. create a read-only deploy key for the repository (printed: the PUBLIC half only) and pin it in ~/.ssh/config
set -euo pipefail

say() { printf '\n== %s\n' "$*"; }

say "1. Root file system"
df -h / | tail -1
sudo /usr/libexec/oci-growfs -y >/dev/null 2>&1 || true
df -h / | tail -1

say "2. git and Docker"
if ! command -v git >/dev/null; then
  sudo dnf install -y git
fi
if ! command -v docker >/dev/null; then
  sudo dnf install -y dnf-plugins-core
  sudo dnf config-manager --add-repo https://download.docker.com/linux/rhel/docker-ce.repo
  sudo dnf install -y docker-ce docker-ce-cli containerd.io docker-buildx-plugin docker-compose-plugin
fi
sudo systemctl enable --now docker
if ! id -nG "$USER" | grep -qw docker; then
  sudo usermod -aG docker "$USER"
  echo "Added $USER to the docker group: log out and back in before using docker without sudo."
fi
sudo docker --version
sudo docker compose version

say "3. Directories"
sudo mkdir -p /opt/careerguidance /opt/ollama
sudo chown "$USER":"$USER" /opt/careerguidance /opt/ollama

say "4. Deploy key"
KEY="$HOME/.ssh/careerguidance_deploy"
mkdir -p "$HOME/.ssh"
chmod 700 "$HOME/.ssh"
if [ ! -f "$KEY" ]; then
  ssh-keygen -t ed25519 -N "" -C "careerguidance-v2 deploy key (read-only)" -f "$KEY" >/dev/null
fi
if ! grep -q "careerguidance_deploy" "$HOME/.ssh/config" 2>/dev/null; then
  cat >> "$HOME/.ssh/config" <<EOF

Host github.com
  IdentityFile $KEY
  IdentitiesOnly yes
EOF
  chmod 600 "$HOME/.ssh/config"
fi
echo "Public key (register it on the repository as a READ-ONLY deploy key; never the private half):"
cat "$KEY.pub"

if [ "${1:-}" = "--clone" ] && [ -n "${2:-}" ]; then
  say "5. Clone"
  ssh-keyscan -t ed25519 github.com >> "$HOME/.ssh/known_hosts" 2>/dev/null
  if [ ! -d /opt/careerguidance/.git ]; then
    git clone --branch "${3:-v2}" "$2" /opt/careerguidance
  fi
  git -C /opt/careerguidance log --oneline -1
fi

say "Done"
