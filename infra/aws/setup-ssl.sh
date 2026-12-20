#!/usr/bin/env bash
# ==============================================================================
# Activation HTTPS Let's Encrypt (TLS 1.3) pour LocaVite sur AWS EC2
# Prérequis : un nom de domaine pointant (enregistrement DNS A) vers l'IP EC2
# Usage : bash infra/aws/setup-ssl.sh <domaine> <email>
# Exemple : bash infra/aws/setup-ssl.sh locavite.ma admin@locavite.ma
# ==============================================================================
set -euo pipefail

if [ "$#" -lt 2 ]; then
  echo "Usage : $0 <domaine> <email>"
  echo "Exemple : $0 locavite.ma admin@locavite.ma"
  exit 1
fi

DOMAIN="$1"
EMAIL="$2"

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "$SCRIPT_DIR/../.." && pwd)"
COMPOSE_FILE="$REPO_ROOT/infra/docker/docker-compose.aws.yml"
ENV_FILE="$REPO_ROOT/infra/docker/.env.aws"

if [ ! -f "$ENV_FILE" ]; then
  echo "❌ $ENV_FILE introuvable. Déployez d'abord avec infra/aws/deploy-ec2.sh"
  exit 1
fi

echo "=== [1/4] Vérification du stack HTTP (requis pour challenge ACME port 80) ==="
docker compose --env-file "$ENV_FILE" -f "$COMPOSE_FILE" up -d edge-nginx

echo "=== [2/4] Obtention du certificat Let's Encrypt (Webroot) pour $DOMAIN ==="
docker compose --env-file "$ENV_FILE" -f "$COMPOSE_FILE" run --rm --no-deps --entrypoint certbot certbot \
  certonly --webroot \
  -w /var/www/certbot \
  --cert-name locavite \
  --non-interactive --agree-tos --email "$EMAIL" \
  -d "$DOMAIN"

echo "=== [3/4] Mise à jour de .env.aws pour HTTPS ==="
update_env() {
  local key="$1"
  local val="$2"
  if grep -q "^${key}=" "$ENV_FILE"; then
    sed -i "s|^${key}=.*|${key}=${val}|g" "$ENV_FILE"
  else
    echo "${key}=${val}" >> "$ENV_FILE"
  fi
}

update_env "PUBLIC_BASE_URL" "https://${DOMAIN}"
update_env "MINIO_PUBLIC_ENDPOINT" "https://${DOMAIN}"
update_env "SECURITY_CORS_ALLOWED_ORIGINS" "https://${DOMAIN},http://${DOMAIN}"
update_env "NGINX_CONF_PATH" "../nginx/locavite-aws-tls.conf"
update_env "SECURITY_REQUIRE_HTTPS" "true"
update_env "CMI_WEBHOOK_REQUIRE_HTTPS" "true"

echo "=== [4/4] Redémarrage de backend, edge-nginx et certbot en mode TLS ==="
docker compose --env-file "$ENV_FILE" -f "$COMPOSE_FILE" up -d --force-recreate backend edge-nginx certbot

# Rechargement Nginx quotidien pour appliquer les certificats renouvelés par le conteneur certbot
RELOAD_CRON="15 3 * * * docker exec locavite-aws-edge nginx -s reload >/dev/null 2>&1 || true"
if ! crontab -l 2>/dev/null | grep -q "locavite-aws-edge nginx -s reload"; then
  (crontab -l 2>/dev/null || true; echo "$RELOAD_CRON") | crontab -
  echo "✅ Rechargement automatique Nginx ajouté au crontab (03:15 chaque jour)."
fi

echo "=================================================================="
echo "✅ HTTPS activé sur https://${DOMAIN} !"
echo "=================================================================="
