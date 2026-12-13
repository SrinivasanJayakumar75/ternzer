# VPS deployment runbook

This runbook deploys Ternzer on one Ubuntu or Debian host with Docker Compose, Traefik,
and Let's Encrypt.

It is written for a **trusted / invite-only first launch**. Keep
`DP_SIGNUP_ENABLED=false` until builds and customer runtimes are isolated from the host
Docker socket.

## 1. Prerequisites

- A VPS with a public IPv4 address.
- Ubuntu 22.04/24.04 or Debian 12.
- A domain, with the ability to add DNS records.
- Ports `22`, `80`, and `443` reachable. Add TCP service ports only if you intentionally
  publish databases or raw TCP services.
- Recommended minimum: 2 vCPU, 4 GB RAM, 60 GB SSD. Use 4 vCPU / 8 GB for heavier builds.
- Optional integrations:
  - Google OAuth client ID and secret
  - GitHub OAuth app
  - SMTP relay for password reset
  - Polar product IDs and webhook secret for billing

## 2. DNS records

Point these at the VPS public IPv4:

| Type | Name | Purpose |
|---|---|---|
| A | `console.example.com` | Dashboard and API proxy |
| A | `*.apps.example.com` | Generated service hostnames |
| A | `example.com` | Optional apex custom domains |

Verify before deploying:

```bash
dig +short console.example.com
dig +short test.apps.example.com
```

Both should return the VPS IPv4.

If you use Cloudflare, keep these records **DNS-only** (grey cloud) for the initial launch.
The orange-cloud proxy terminates TLS and breaks Traefik's TLS-ALPN challenge unless you
change Traefik to a DNS-01 challenge provider.

## 3. Put the code on the VPS

As root, clone or copy the project to `/srv/ternzer`:

```bash
sudo mkdir -p /srv
sudo git clone <your-repository-url> /srv/ternzer
# or copy an existing directory:
# sudo cp -a /path/to/project /srv/ternzer
```

## 4. Bootstrap the host

Run once as root:

```bash
cd /srv/ternzer
sudo bash scripts/vps-bootstrap.sh
```

This installs Docker Engine, the Compose plugin, firewall rules, fail2ban,
unattended-upgrades, Docker log rotation and live-restore, and 2 GB swap if none exists.

Then create a non-root deploy user and give it ownership of the project:

```bash
adduser deploy
usermod -aG docker deploy
chown -R deploy:deploy /srv/ternzer
```

Install your SSH public key in `/home/deploy/.ssh/authorized_keys`, log in as `deploy`, and
confirm Docker works:

```bash
cd /srv/ternzer
docker ps
docker compose version
```

After confirming key-based login, disable SSH password authentication and root password
login in `/etc/ssh/sshd_config`. Reload SSH only after opening a second working session.

If SSH is not on port 22, allow that port in `ufw` before disconnecting the first session.

The API image compiles the Spring Boot jar inside Docker. Maven is not required on the VPS.

## 5. Configure production environment

```bash
cp .env.production.example .env
chmod 600 .env
```

Generate unique secrets:

```bash
openssl rand -base64 48   # DP_SECRET_KEY
openssl rand -base64 36   # DP_API_TOKEN
openssl rand -base64 32   # DP_DB_PASSWORD
```

Fill these values in `.env`:

| Key | Value |
|---|---|
| `DP_CONSOLE_HOST` | `console.example.com`, no protocol |
| `DP_APPS_DOMAIN` | `apps.example.com` |
| `DP_INGRESS_IP` | VPS public IPv4 |
| `DP_ACME_EMAIL` | Email for Let's Encrypt |
| `DP_DASHBOARD_URL` | `https://console.example.com` |
| `DP_SECRET_KEY` | Generated secret; back this up separately |
| `DP_API_TOKEN` | Generated secret |
| `DP_DB_PASSWORD` | Generated secret |
| `DP_BOOTSTRAP_EMAIL` | First owner email |
| `DP_BOOTSTRAP_PASSWORD` | 16+ random characters for first boot |

Back up `DP_SECRET_KEY` somewhere safe. Changing it makes encrypted service environment
variables and stored GitHub tokens unreadable.

Set `DP_DB_PASSWORD` before the first start. Changing it after Postgres has initialized the
volume requires updating the database role as well.

Keep these production defaults:

```env
DP_ENV=production
DP_COOKIE_SECURE=true
DP_DEMO_SEED=false
DP_SIGNUP_ENABLED=false
DP_TCP_BIND_IP=127.0.0.1
DP_STARTUP_GRACE_SECONDS=120
```

### OAuth

Google:

- Authorized JavaScript origin: `https://console.example.com`
- Authorized redirect URI: `https://console.example.com/api/v1/auth/google/callback`
- Set `DP_GOOGLE_CLIENT_ID` and `DP_GOOGLE_CLIENT_SECRET`.

GitHub:

- Homepage URL: `https://console.example.com`
- Authorization callback URL: `https://console.example.com/api/v1/auth/github/callback`
- Set `DP_GITHUB_CLIENT_ID` and `DP_GITHUB_CLIENT_SECRET`.

Leave both client ID and secret blank to hide that provider. With
`DP_SIGNUP_ENABLED=false`, OAuth login works for existing accounts but new OAuth accounts
are not created.

### SMTP

Configure `DP_SMTP_*` and `DP_MAIL_FROM` to enable password-reset email. Without SMTP,
self-service password reset stays disabled.

### Polar billing

Set:

- `DP_POLAR_ACCESS_TOKEN`
- `DP_POLAR_PRODUCT_ID` (Pro, recurring monthly)
- `DP_POLAR_HOBBY_PRODUCT_ID` (Hobby, recurring monthly)
- `DP_POLAR_YEARLY_PRODUCT_ID` (Pro, recurring yearly)
- `DP_POLAR_HOBBY_YEARLY_PRODUCT_ID` (Hobby, recurring yearly)
- `DP_POLAR_WEBHOOK_SECRET`

`scripts/polar-setup.py` creates or updates all four products and writes their IDs to
`.env`. Run it after changing prices or adding an interval, then restart `api`.

Create a Polar webhook at:

```text
https://console.example.com/api/v1/hooks/polar
```

Subscribe to `subscription.*` and `customer.state_changed`.

## 6. Preflight and deploy

```bash
bash scripts/preflight-prod.sh
bash scripts/deploy-prod.sh
```

Run these as the `deploy` user, not root, so `./backups` and generated files stay owned by
the account that runs maintenance commands.

The preflight checks required values, secret lengths, safe production defaults, OAuth
pairing, billing values, and the Compose configuration.

The deploy script builds the images, starts the stack, and waits for the API health
endpoint.

## 7. Verify the deployment

```bash
curl -I https://console.example.com
curl -fsS https://console.example.com/api/v1/public/config
docker compose -f docker-compose.yml -f docker-compose.prod.yml ps
```

Check the API security summary:

```bash
docker compose -f docker-compose.yml -f docker-compose.prod.yml logs api | grep -E 'SECURITY|production'
```

You want to see `production security checks passed`.

Then verify:

1. Sign in as the bootstrap owner.
2. Remove `DP_BOOTSTRAP_PASSWORD` from `.env` after the first successful boot.
3. Restart the API:
   ```bash
   docker compose -f docker-compose.yml -f docker-compose.prod.yml restart api
   ```
4. Deploy a sample image such as `traefik/whoami` on port `80`.
5. Confirm the generated app hostname loads over HTTPS.
6. Confirm `worker` is healthy and processes the deployment.
7. Confirm Traefik serves the app route.
8. Test rollback, stop, and restart.

## 8. Backups

The production overlay runs a daily logical dump of the control-plane Postgres database to
`./backups` and keeps 14 days. The deploy script creates `./backups` as the deploy user so
manual host-side backup and restore commands can write there.

Create an on-demand dump:

```bash
bash scripts/backup-now.sh
```

Copy backups off-host with rclone:

```bash
sudo apt-get install -y rclone
rclone config
```

Set `DP_BACKUP_REMOTE` in `.env`, for example:

```env
DP_BACKUP_REMOTE=b2:ternzer-backups/console
```

Then:

```bash
bash scripts/backup-offhost.sh
```

Add a daily cron entry:

```cron
17 3 * * * cd /srv/ternzer && bash scripts/backup-offhost.sh >> backups/backup.log 2>&1
```

Test a restore on a non-production database first:

```bash
bash scripts/restore.sh backups/ternzer-YYYYMMDD-HHMMSS.sql.gz
```

Important: the control-plane dump covers Ternzer's Postgres database. It does **not** back
up customer-created database volumes (`dp-vol-*`). Back those up separately.

Never run `docker compose down -v`; it deletes named volumes.

## 9. Updates

```bash
cd /srv/ternzer
git pull
bash scripts/preflight-prod.sh
bash scripts/deploy-prod.sh
```

Migrations run automatically on API startup.

## 10. Monitoring and maintenance

Add external uptime checks for:

- `https://console.example.com`
- `https://console.example.com/api/v1/public/config`
- One known deployed app hostname

Add alerts for:

- HTTP failure or TLS expiry
- Disk above 80%
- API/worker container unhealthy
- Repeated deployment failures

Useful checks:

```bash
df -h
docker system df
docker compose -f docker-compose.yml -f docker-compose.prod.yml ps
docker compose -f docker-compose.yml -f docker-compose.prod.yml logs --tail=100 api worker
```

Safe cleanup:

```bash
docker image prune -f
docker builder prune -f
```

Do not prune volumes unless you have verified off-host backups.

## 11. Public signup gates

Do not enable `DP_SIGNUP_ENABLED=true` until all of these are true:

- Customer builds are isolated from the host Docker socket.
- Every existing service has been redeployed onto its `dp-team-*` network, so no
  pre-upgrade containers remain on `dp-apps`/`dp-probe`.
- Password signups have email verification.
- Backups are copied off-host and restores are tested.
- External uptime, disk, and error alerting is active.
- Polar checkout and webhooks are tested with live credentials.
- Privacy Policy and Terms of Service have legal review.

## 12. Tenant networks and permanent deletion

Each workspace gets a deterministic Docker network named `dp-team-<id>`. Customer
containers join only that network. The API and worker stay on `control` and never join a
tenant network; only Traefik is attached dynamically so it can route public hostnames.

Health checks run in a disposable `curlimages/curl` or `busybox` container on the tenant
network. Pre-pull both helpers so the first deployment does not wait on a registry:

```bash
docker pull curlimages/curl:8.12.1
docker pull busybox:1.36
```

Deploying this change does not migrate containers that are already running. Containers
created before the upgrade stay on `dp-apps`/`dp-probe` until they are redeployed. Redeploy
every existing service once (Dashboard → service → Deploy) to move it onto its team network.
After the API/worker are recreated, old containers also lose their path to the control
plane, but they can still reach each other until they are redeployed.

Deleting a service now removes its containers, Traefik routes, Docker volumes, platform-built
images and build logs. Deleting a project performs the same cleanup for every service before
the project row is removed. Custom domains pointing at the service must be removed at the
customer's DNS provider; their database rows are deleted with the service.

If Traefik is recreated without restarting the API, it loses its tenant-network attachments.
Each new deployment reattaches it, and restarting `api` reattaches all known tenant networks.

## Troubleshooting

**TLS certificate fails**  
Confirm DNS points at the VPS and ports 80/443 are open. Check Traefik logs and the ACME
storage directory.

**API is unhealthy**  
Check `docker compose ... logs api`. Common causes: missing secret, database password
mismatch, or migration failure.

**Deployments stay queued**  
The separate `worker` service must be running, and it needs the Docker socket. Check
`docker compose ... ps` and worker logs.

**App hostname returns 502**  
The container may not be listening on the configured port, the health path may be wrong,
or the startup grace period may be too short for a slow app.

**OAuth callback fails**  
The redirect URI in Google/GitHub must exactly match
`https://<DP_CONSOLE_HOST>/api/v1/auth/<provider>/callback`.

**Password reset is unavailable**  
Configure SMTP. Without it, reset endpoints stay disabled.
