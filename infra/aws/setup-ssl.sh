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

echo "=== [2/4] Obtention du certificat Let's Encrypt pour $DOMAIN ==="
docker run --rm \
  -v locavite_aws_certbot_www:/var/www/certbot \
  -v locavite_aws_letsencrypt_conf:/etc/letsencrypt \
  certbot/certbot certonly --webroot \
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
update_env "SECURITY_CORS_ALLOWED_ORIGINS" "https://${DOMAIN},https://www.${DOMAIN}"
update_env "NGINX_CONF_PATH" "../nginx/locavite-aws-tls.conf"
update_env "SECURITY_REQUIRE_HTTPS" "true"
update_env "CMI_WEBHOOK_REQUIRE_HTTPS" "true"

echo "=== [4/4] Redémarrage de backend et edge-nginx en mode TLS ==="
docker compose --env-file "$ENV_FILE" -f "$COMPOSE_FILE" up -d --force-recreate backend edge-nginx

# Planification du renouvellement automatique via cron (si absent)
CRON_CMD="0 3 * * * docker run --rm -v locavite_aws_certbot_www:/var/www/certbot -v locavite_aws_letsencrypt_conf:/etc/letsencrypt certbot/certbot renew --quiet && docker exec locavite-aws-edge nginx -s reload"
if ! crontab -l 2>/dev/null | grep -q "certbot/certbot renew"; then
  (crontab -l 2>/dev/null || true; echo "$CRON_CMD") | crontab -
  echo "✅ Renouvellement automatique Certbot ajouté au crontab."
fi

echo "=================================================================="
echo "✅ HTTPS activé sur https://${DOMAIN} !"
echo "=================================================================="
