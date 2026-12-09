#!/usr/bin/env bash
# Bootstrap an Ubuntu/Debian host for a single-host Ternzer deployment.
# Copy the project to the VPS first, then run as root:
#   sudo bash scripts/vps-bootstrap.sh
set -euo pipefail

if [ "$(id -u)" -ne 0 ]; then
  echo "run this script as root" >&2
  exit 1
fi

. /etc/os-release
case "${ID:-}" in
  ubuntu|debian) ;;
  *)
    echo "unsupported OS: ${ID:-unknown}; use Ubuntu 22.04/24.04 or Debian 12" >&2
    exit 1
    ;;
esac

export DEBIAN_FRONTEND=noninteractive

echo "==> Installing host packages"
apt-get update
apt-get install -y --no-install-recommends \
  ca-certificates curl gnupg lsb-release ufw fail2ban unattended-upgrades

echo "==> Installing Docker Engine"
install -m 0755 -d /etc/apt/keyrings
curl -fsSL "https://download.docker.com/linux/${ID}/gpg" | gpg --dearmor -o /etc/apt/keyrings/docker.gpg
chmod a+r /etc/apt/keyrings/docker.gpg
echo "deb [arch=$(dpkg --print-architecture) signed-by=/etc/apt/keyrings/docker.gpg] https://download.docker.com/linux/${ID} ${VERSION_CODENAME} stable" \
  > /etc/apt/sources.list.d/docker.list
apt-get update
apt-get install -y --no-install-recommends \
  docker-ce docker-ce-cli containerd.io docker-buildx-plugin docker-compose-plugin

echo "==> Enabling services"
systemctl enable --now docker
systemctl enable --now fail2ban
systemctl enable --now unattended-upgrades

echo "==> Configuring Docker log rotation"
if [ ! -f /etc/docker/daemon.json ]; then
  cat > /etc/docker/daemon.json <<'EOF'
{
  "log-driver": "json-file",
  "log-opts": {
    "max-size": "10m",
    "max-file": "5"
  },
  "live-restore": true
}
EOF
  systemctl restart docker
else
  echo "  /etc/docker/daemon.json already exists; leaving it unchanged"
fi

echo "==> Adding swap if none is active"
if ! swapon --show | grep -q .; then
  if [ ! -f /swapfile ]; then
    if ! fallocate -l 2G /swapfile 2>/dev/null; then
      dd if=/dev/zero of=/swapfile bs=1M count=2048 status=none
    fi
    chmod 600 /swapfile
    mkswap /swapfile
    swapon /swapfile
    grep -q '^/swapfile ' /etc/fstab || echo '/swapfile none swap sw 0 0' >> /etc/fstab
  else
    swapon /swapfile
    grep -q '^/swapfile ' /etc/fstab || echo '/swapfile none swap sw 0 0' >> /etc/fstab
  fi
else
  echo "  swap already active"
fi

echo "==> Configuring firewall"
ufw allow OpenSSH || ufw allow 22/tcp
if [ -n "${SSH_CONNECTION:-}" ]; then
  ssh_port=$(printf '%s\n' "$SSH_CONNECTION" | awk '{print $4}')
  [ -n "$ssh_port" ] && ufw allow "${ssh_port}/tcp"
fi
ufw allow 80/tcp
ufw allow 443/tcp
ufw --force enable

echo
echo "Docker: $(docker --version)"
echo "Compose: $(docker compose version)"
echo
echo "Next steps:"
echo "  1. Create a non-root deploy user and install its SSH key."
echo "  2. Disable SSH password authentication after confirming key login works."
echo "  3. Add DNS A records for the console host and wildcard apps domain."
echo "  4. Clone the app, copy .env.production.example to .env, and run:"
echo "       bash scripts/preflight-prod.sh"
echo "       bash scripts/deploy-prod.sh"
echo
echo "If SSH is not on port 22, allow that port in ufw before closing this session."
