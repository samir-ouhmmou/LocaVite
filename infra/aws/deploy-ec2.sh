#!/usr/bin/env bash
# ==============================================================================
# Script de déploiement LocaVite sur AWS EC2 (Docker Compose)
# Usage :
#   bash infra/aws/deploy-ec2.sh --build   (compile et démarre depuis les sources)
#   bash infra/aws/deploy-ec2.sh --pull    (télécharge les images GHCR et démarre)
# ==============================================================================
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "$SCRIPT_DIR/../.." && pwd)"
COMPOSE_FILE="$REPO_ROOT/infra/docker/docker-compose.aws.yml"
ENV_FILE="$REPO_ROOT/infra/docker/.env.aws"
ENV_EXAMPLE="$REPO_ROOT/infra/docker/.env.aws.example"

MODE="${1:---build}"

cd "$REPO_ROOT"

echo "=================================================================="
echo "🚀 Déploiement AWS EC2 - LocaVite (mode: $MODE)"
echo "=================================================================="

# 1. Génération automatique de .env.aws au premier déploiement
if [ ! -f "$ENV_FILE" ]; then
  echo "⚙️ Fichier $ENV_FILE absent : création avec génération de secrets aléatoires..."
  cp "$ENV_EXAMPLE" "$ENV_FILE"

  gen_hex() { openssl rand -hex "$1"; }

  POSTGRES_PWD="$(gen_hex 20)"
  REDIS_PWD="$(gen_hex 20)"
  MINIO_PWD="$(gen_hex 20)"
  JWT_SEC="$(gen_hex 32)"
  CMI_SEC="$(gen_hex 24)"
  CMI_STORE="$(gen_hex 24)"

  # Détection IP publique EC2 via IMDSv2 si disponible
  EC2_PUBLIC_IP=""
  IMDS_TOKEN="$(curl -sS -m 2 -X PUT "http://169.254.169.254/latest/api/token" -H "X-aws-ec2-metadata-token-ttl-seconds: 60" || true)"
  if [ -n "$IMDS_TOKEN" ]; then
    EC2_PUBLIC_IP="$(curl -sS -m 2 -H "X-aws-ec2-metadata-token: $IMDS_TOKEN" "http://169.254.169.254/latest/meta-data/public-ipv4" || true)"
  fi

  sed -i "s|CHANGE_ME_STRONG_POSTGRES_PASSWORD|${POSTGRES_PWD}|g" "$ENV_FILE"
  sed -i "s|CHANGE_ME_STRONG_REDIS_PASSWORD|${REDIS_PWD}|g" "$ENV_FILE"
  sed -i "s|CHANGE_ME_STRONG_MINIO_PASSWORD|${MINIO_PWD}|g" "$ENV_FILE"
  sed -i "s|CHANGE_ME_64_CHARS_HEX_JWT_SECRET|${JWT_SEC}|g" "$ENV_FILE"
  sed -i "s|CHANGE_ME_CMI_SECRET_KEY|${CMI_SEC}|g" "$ENV_FILE"
  sed -i "s|CHANGE_ME_CMI_STORE_KEY|${CMI_STORE}|g" "$ENV_FILE"

  if [ -n "$EC2_PUBLIC_IP" ]; then
    sed -i "s|http://16.192.93.0|http://${EC2_PUBLIC_IP}|g" "$ENV_FILE"
    echo "ℹ️ IP publique EC2 détectée : $EC2_PUBLIC_IP"
  fi

  chmod 600 "$ENV_FILE"
  echo "✅ Fichier $ENV_FILE initialisé avec des secrets générés."
fi

# 2. Vérifier qu'aucun placeholder CHANGE_ME ne subsiste
if grep -q "CHANGE_ME" "$ENV_FILE"; then
  echo "❌ ERREUR : Des valeurs CHANGE_ME subsistent dans $ENV_FILE. Remplacez-les avant de déployer."
  exit 1
fi

# 2b. Si TLS est configuré mais que le certificat Let's Encrypt n'existe pas encore, basculer temporairement en HTTP
if grep -q "NGINX_CONF_PATH=.*locavite-aws-tls.conf" "$ENV_FILE"; then
  if ! docker run --rm -v locavite_aws_letsencrypt_conf:/etc/letsencrypt alpine test -f /etc/letsencrypt/live/locavite/fullchain.pem >/dev/null 2>&1; then
    echo "⚠️ Certificat SSL absent dans locavite_aws_letsencrypt_conf : démarrage temporaire en HTTP."
    echo "   Lancez ensuite : bash infra/aws/setup-ssl.sh locavite.duckdns.org votre@email.com"
    export NGINX_CONF_PATH="../nginx/locavite-aws-http.conf"
    export SECURITY_REQUIRE_HTTPS="false"
    export CMI_WEBHOOK_REQUIRE_HTTPS="false"
  fi
fi

# 3. Build ou Pull selon le mode
if [ "$MODE" = "--pull" ]; then
  echo "=== [1/3] Téléchargement des images Docker ==="
  docker compose --env-file "$ENV_FILE" -f "$COMPOSE_FILE" pull
  echo "=== [2/3] Démarrage de la stack ==="
  docker compose --env-file "$ENV_FILE" -f "$COMPOSE_FILE" up -d --remove-orphans
elif [ "$MODE" = "--build" ]; then
  echo "=== [1/3] Construction des images Docker (backend, frontend, ml-service) ==="
  docker compose --env-file "$ENV_FILE" -f "$COMPOSE_FILE" build
  echo "=== [2/3] Démarrage de la stack ==="
  docker compose --env-file "$ENV_FILE" -f "$COMPOSE_FILE" up -d --remove-orphans
else
  echo "❌ Option inconnue : $MODE (utilisez --build ou --pull)"
  exit 1
fi

# 4. Vérification des Health Checks
echo "=== [3/3] Vérification des Health Checks ==="
BACKEND_OK=false
EDGE_OK=false

for attempt in $(seq 1 24); do
  STATUS="$(curl -s -o /dev/null -w "%{http_code}" http://127.0.0.1:8081/actuator/health || true)"
  echo "  Backend /actuator/health (essai $attempt/24) : HTTP $STATUS"
  if [ "$STATUS" = "200" ]; then
    BACKEND_OK=true
    break
  fi
  sleep 5
done

for attempt in $(seq 1 10); do
  STATUS="$(curl -s -o /dev/null -w "%{http_code}" http://127.0.0.1/healthz || true)"
  echo "  Edge Nginx /healthz (essai $attempt/10) : HTTP $STATUS"
  if [ "$STATUS" = "200" ]; then
    EDGE_OK=true
    break
  fi
  sleep 3
done

if [ "$BACKEND_OK" != "true" ] || [ "$EDGE_OK" != "true" ]; then
  echo "❌ Échec des health checks (Backend=$BACKEND_OK, Edge=$EDGE_OK)."
  docker compose --env-file "$ENV_FILE" -f "$COMPOSE_FILE" ps
  docker compose --env-file "$ENV_FILE" -f "$COMPOSE_FILE" logs --tail=50 backend edge-nginx
  exit 1
fi

set -a
. "$ENV_FILE"
set +a

echo "=================================================================="
echo "✅ LocaVite est déployé et opérationnel !"
echo "   URL publique : ${PUBLIC_BASE_URL}"
echo "   État des conteneurs :"
docker compose --env-file "$ENV_FILE" -f "$COMPOSE_FILE" ps
echo "=================================================================="
