#!/usr/bin/env bash
# ==============================================================================
# Bootstrap initial de l'instance AWS EC2 (Ubuntu 22.04/24.04 ou Amazon Linux 2023)
# Instance cible : c7i-flex.large (2 vCPU, 4 GiB RAM) - eu-north-1
# Usage : sudo bash infra/aws/ec2-bootstrap.sh
# ==============================================================================
set -euo pipefail

if [ "$(id -u)" -ne 0 ]; then
  echo "❌ Ce script doit être exécuté en tant que root (utilisez sudo)."
  exit 1
fi

DEPLOY_USER="${SUDO_USER:-ubuntu}"
if ! id "$DEPLOY_USER" >/dev/null 2>&1; then
  if id "ec2-user" >/dev/null 2>&1; then
    DEPLOY_USER="ec2-user"
  else
    DEPLOY_USER="root"
  fi
fi

# Détection de la distribution
if [ -f /etc/os-release ]; then
  . /etc/os-release
  OS_ID="${ID:-unknown}"
else
  OS_ID="unknown"
fi

echo "=================================================================="
echo "🚀 Bootstrap AWS EC2 LocaVite (OS=$OS_ID, User=$DEPLOY_USER)"
echo "=================================================================="

echo "=== [1/5] Configuration du Swap (2 Go pour sécuriser les 4 Go RAM) ==="
if [ "$(swapon --show | wc -l)" -le 1 ] && [ ! -f /swapfile ]; then
  fallocate -l 2G /swapfile || dd if=/dev/zero of=/swapfile bs=1M count=2048
  chmod 600 /swapfile
  mkswap /swapfile
  swapon /swapfile
  if ! grep -q '/swapfile' /etc/fstab; then
    echo '/swapfile none swap sw 0 0' >> /etc/fstab
  fi
  sysctl -w vm.swappiness=10 >/dev/null
  echo 'vm.swappiness=10' > /etc/sysctl.d/99-locavite-swap.conf
  echo "✅ Swap 2 Go activé."
else
  echo "ℹ️ Swap déjà configuré."
fi

echo "=== [2/5] Installation de Docker, Docker Compose v2 & outils ==="
case "$OS_ID" in
  ubuntu|debian)
    apt-get update -y
    DEBIAN_FRONTEND=noninteractive apt-get install -y \
      ca-certificates curl gnupg lsb-release git openssl ufw fail2ban

    if ! command -v docker >/dev/null 2>&1; then
      install -m 0755 -d /etc/apt/keyrings
      curl -fsSL "https://download.docker.com/linux/${OS_ID}/gpg" | gpg --dearmor -o /etc/apt/keyrings/docker.gpg
      chmod a+r /etc/apt/keyrings/docker.gpg
      echo \
        "deb [arch=$(dpkg --print-architecture) signed-by=/etc/apt/keyrings/docker.gpg] https://download.docker.com/linux/${OS_ID} \
        $(. /etc/os-release && echo "$VERSION_CODENAME") stable" \
        > /etc/apt/sources.list.d/docker.list
      apt-get update -y
      DEBIAN_FRONTEND=noninteractive apt-get install -y \
        docker-ce docker-ce-cli containerd.io docker-buildx-plugin docker-compose-plugin
    fi
    ;;

  amzn)
    dnf update -y
    dnf install -y docker git openssl
    if ! docker compose version >/dev/null 2>&1; then
      mkdir -p /usr/local/lib/docker/cli-plugins
      ARCH="$(uname -m)"
      curl -SL "https://github.com/docker/compose/releases/latest/download/docker-compose-linux-${ARCH}" \
        -o /usr/local/lib/docker/cli-plugins/docker-compose
      chmod +x /usr/local/lib/docker/cli-plugins/docker-compose
    fi
    ;;

  *)
    echo "⚠️ Distribution '$OS_ID' non reconnue automatiquement. Vérifiez que Docker & Compose v2 sont installés."
    ;;
esac

echo "=== [3/5] Configuration de la rotation des logs Docker ==="
mkdir -p /etc/docker
if [ ! -f /etc/docker/daemon.json ]; then
  cat << 'EOF' > /etc/docker/daemon.json
{
  "log-driver": "json-file",
  "log-opts": {
    "max-size": "10m",
    "max-file": "3"
  }
}
EOF
fi

systemctl enable docker
systemctl restart docker

if [ "$DEPLOY_USER" != "root" ]; then
  usermod -aG docker "$DEPLOY_USER" || true
fi

echo "=== [4/5] Pare-feu hôte (ports 22, 80, 443 uniquement) ==="
if command -v ufw >/dev/null 2>&1; then
  ufw default deny incoming
  ufw default allow outgoing
  ufw limit 22/tcp comment 'SSH'
  ufw allow 80/tcp comment 'HTTP'
  ufw allow 443/tcp comment 'HTTPS'
  ufw --force enable
  ufw status verbose
fi

if command -v systemctl >/dev/null 2>&1 && systemctl list-unit-files | grep -q fail2ban; then
  systemctl enable fail2ban
  systemctl start fail2ban
fi

echo "=== [5/5] Préparation du répertoire /opt/locavite ==="
mkdir -p /opt/locavite
chown -R "$DEPLOY_USER":"$DEPLOY_USER" /opt/locavite

echo "=================================================================="
echo "✅ Bootstrap EC2 terminé !"
echo "   Docker  : $(docker --version)"
echo "   Compose : $(docker compose version)"
echo ""
echo "Prochaines étapes :"
echo "  1. Reconnectez-vous en SSH pour activer le groupe docker sur '$DEPLOY_USER'"
echo "  2. Clonez le dépôt dans /opt/locavite (ou configurez GitHub Actions)"
echo "  3. Exécutez : bash infra/aws/deploy-ec2.sh --build"
echo "=================================================================="
