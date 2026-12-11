# Procédure de déploiement

## Environnements

| Environnement | Technologies | Déclencheur |
|---|---|---|
| Développement | Docker Compose / Spring Boot / Angular | manuel |
| Staging | Docker Compose sur VPS | push sur `main` |
| Production | Kubernetes/Helm ou Docker Compose | release approuvée |
| AWS EC2 | Docker Compose (`docker-compose.aws.yml`) | manuel ou tag `v*` |

## Déploiement local

```powershell
docker compose -f infra/docker/docker-compose.yml up -d
cd backend
mvn spring-boot:run
cd ../frontend
npm start
```

## Déploiement staging automatique

La branche `main` déclenche `.github/workflows/deploy-staging.yml`.

Étapes :

1. vérifier le succès des CI Backend et Frontend ;
2. déterminer le tag `staging-<sha court>` ;
3. construire les images backend et frontend ;
4. pousser les images dans GHCR ;
5. effectuer les scans Trivy ;
6. se connecter au VPS par SSH ;
7. déployer `docker-compose.staging.yml` ;
8. exécuter les health checks ;
9. conserver la version précédente pour rollback.

Exécution manuelle :

```text
GitHub Actions -> Deploy Staging -> Run workflow
```

## Images

```text
ghcr.io/amine-genin/locavite-backend:<tag>
ghcr.io/amine-genin/locavite-frontend:<tag>
```

## Déploiement staging Compose

Sur le serveur :

```bash
cd /opt/locavite/staging
docker compose -f docker-compose.staging.yml pull
docker compose -f docker-compose.staging.yml up -d --remove-orphans
docker compose -f docker-compose.staging.yml ps
curl -fsS http://127.0.0.1:8081/actuator/health
curl -fsS http://127.0.0.1/healthz
```

## Vérifications post-déploiement

- Swagger public désactivé en staging ;
- `/actuator/health` accessible aux sondes ;
- PostgreSQL migré par Flyway ;
- Redis et MinIO accessibles ;
- certificat TLS valide ;
- fronts et proxys servent la bonne image ;
- paiement CMI en mode test ;
- aucun secret dans les variables visibles ;
- logs sans PII ni tokens.

## Déploiement AWS EC2 (`eu-north-1`)

Une stack complète adaptée à une instance EC2 (`c7i-flex.large`, 2 vCPU / 4 Go RAM) est prête dans :

- Compose : [`infra/docker/docker-compose.aws.yml`](../../infra/docker/docker-compose.aws.yml) (PostgreSQL, Redis, MinIO, ML Service, Backend, Frontend, Edge Nginx)
- Variables : [`infra/docker/.env.aws.example`](../../infra/docker/.env.aws.example)
- Nginx Edge : [`infra/nginx/locavite-aws-http.conf`](../../infra/nginx/locavite-aws-http.conf) (HTTP) et [`infra/nginx/locavite-aws-tls.conf`](../../infra/nginx/locavite-aws-tls.conf) (HTTPS TLS)
- Scripts : [`infra/aws/ec2-bootstrap.sh`](../../infra/aws/ec2-bootstrap.sh), [`infra/aws/deploy-ec2.sh`](../../infra/aws/deploy-ec2.sh), [`infra/aws/setup-ssl.sh`](../../infra/aws/setup-ssl.sh)
- Workflow GitHub Actions : [`.github/workflows/deploy-aws.yml`](../../.github/workflows/deploy-aws.yml)

### Prérequis Security Group AWS

Ouvrir en entrée (`Inbound rules`) sur le Security Group de l'instance EC2 :

| Port | Protocole | Source | Usage |
|---|---|---|---|
| `22` | TCP | Votre IP | Administration SSH |
| `80` | TCP | `0.0.0.0/0` | HTTP / Frontend / API / ACME Let's Encrypt |
| `443` | TCP | `0.0.0.0/0` | HTTPS TLS 1.3 (après configuration DNS) |

### Déploiement initial sur l'EC2 (mode build local)

```bash
# 1. Bootstrap initial (Docker, Compose v2, Swap 2 Go, pare-feu, /opt/locavite)
sudo bash infra/aws/ec2-bootstrap.sh

# 2. Cloner le dépôt (ou copier dans /opt/locavite) et lancer le déploiement
git clone https://github.com/Amine-Genin/LocaVite.git /opt/locavite
cd /opt/locavite
bash infra/aws/deploy-ec2.sh --build
```

### Activation HTTPS (avec nom de domaine)

```bash
bash infra/aws/setup-ssl.sh locavite.ma admin@locavite.ma
```

### Déploiement automatique via GitHub Actions

Configurer les secrets GitHub (`Settings > Secrets and variables > Actions`) :
`AWS_EC2_HOST`, `AWS_EC2_USER`, `AWS_EC2_SSH_KEY`, et optionnellement `AWS_EC2_PORT`, puis lancer `Deploy AWS EC2` (`workflow_dispatch`) ou pousser un tag `v*`.

## Déploiement Kubernetes/Helm

Les manifests Helm sont dans `infra/helm/locavite/`.

```bash
helm upgrade --install locavite infra/helm/locavite \
  --namespace locavite \
  --create-namespace \
  --values infra/helm/locavite/values-staging.yaml

kubectl rollout status deployment/locavite-backend -n locavite
kubectl rollout status deployment/locavite-frontend -n locavite
kubectl get pods -n locavite
```

Les valeurs de production doivent être injectées par un gestionnaire externe de secrets.

## Rollback

### Docker Compose

```bash
TAG=<tag précédent>
export BACKEND_IMAGE="ghcr.io/amine-genin/locavite-backend:${TAG}"
export FRONTEND_IMAGE="ghcr.io/amine-genin/locavite-frontend:${TAG}"
docker compose -f docker-compose.staging.yml up -d
```

Le tag précédent est également conservé dans `current_tag.txt` par la workflow staging.

### Kubernetes

```bash
kubectl rollout undo deployment/locavite-backend -n locavite
kubectl rollout undo deployment/locavite-frontend -n locavite
kubectl rollout status deployment/locavite-backend -n locavite
kubectl rollout status deployment/locavite-frontend -n locavite
```

Les rollbacks d'image ne doivent pas être utilisés pour inverser une migration de base incompatible. Consulter le runbook de rollback et appliquer une procédure de restauration si nécessaire.
