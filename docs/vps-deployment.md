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
- Runtime sizing guard defaults: `DP_SERVICE_CPU_LIMIT=0.5`, `DP_SERVICE_MEMORY_MB=512`, `DP_HOST_CPU_BUDGET=8.0`, `DP_HOST_MEMORY_BUDGET_MB=8192`. These are platform safety limits, not billing-plan limits; set the host budgets to match your VPS capacity.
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
| `DP_ADMIN_TOKEN` | Optional generated secret for operator-only custom-plan API (`openssl rand -base64 36`) |
| `DP_PLATFORM_ADMIN_EMAILS` | Optional comma-separated account emails allowed to open `/admin` in the console |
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

Email verification and password reset require SMTP. Set these in `.env` and redeploy `api` and `worker` (both receive them from `docker-compose.yml`):

```env
DP_SMTP_HOST=smtp.your-provider.com
DP_SMTP_PORT=587
DP_SMTP_USERNAME=your-smtp-username
DP_SMTP_PASSWORD=your-smtp-password
DP_SMTP_AUTH=true
DP_SMTP_STARTTLS=true
DP_MAIL_FROM=no-reply@your-verified-domain.com
```

Use a provider that lets you verify the sending domain (Resend, Brevo, SES, Postmark, etc.). After redeploying, `/api/v1/public/config` should report `"passwordResetEnabled":true`; then test signup → verification email → verify → forgot password.


Configure `DP_SMTP_*` and `DP_MAIL_FROM` to enable signup verification email and
password-reset email. Without SMTP, email/password signup returns 503, self-service
password reset stays disabled, and email alerts are event-only. Google/GitHub accounts are
verified by the provider and do not require the email link.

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
- Customer runtimes are isolated from each other and the control plane.
- Password signups have email verification.
- Backups are copied off-host and restores are tested.
- External uptime, disk, and error alerting is active.
- Polar checkout and webhooks are tested with live credentials.
- Privacy Policy and Terms of Service have legal review.

## Build isolation with rootless BuildKit

The Compose stack includes a rootless BuildKit service on the private `dp-build`
network. It has no host Docker socket, no control-plane network, and fixed CPU/memory/PID
limits. The worker sends the build context over gRPC, receives a Docker image archive, and
imports it into the local runtime.

Requirements:

- `/dev/fuse` available on the host
- `DP_BUILD_MODE=buildkit`
- `DP_BUILDKIT_HOST=tcp://buildkit:1234` for the bundled service

For stronger isolation, run BuildKit on a separate host:

```env
DP_BUILD_MODE=buildkit
DP_BUILDKIT_HOST=tcp://10.0.0.20:1234
```

Firewall port `1234` so only the worker can reach it. BuildKit's TCP endpoint has no
authentication; never expose it to the public internet. The worker still imports the
resulting image into the runtime Docker daemon, but customer Dockerfile steps never run
on that daemon.

### Optional split runtime host

For stronger isolation, run customer containers and Traefik on a separate VPS. The control
plane keeps Postgres, API, worker and the console.

1. Provision the runtime VPS and install Docker.
2. Generate Docker TLS certificates on the control plane:

```bash
RUNTIME_DNS=runtime.example.com RUNTIME_IP=203.0.113.20 \
  bash scripts/runtime-certs.sh
```

3. Copy `data/runtime/certs/ca.pem`, `server-cert.pem` and `server-key.pem` to
   `/etc/docker/certs/` on the runtime host. Configure `/etc/docker/daemon.json`:

```json
{
  "hosts": ["unix:///var/run/docker.sock", "tcp://0.0.0.0:2376"],
  "tlsverify": true,
  "tlscacert": "/etc/docker/certs/ca.pem",
  "tlscert": "/etc/docker/certs/server-cert.pem",
  "tlskey": "/etc/docker/certs/server-key.pem"
}
```

Restart Docker, then allow port `2376` only from the control-plane IP.

4. Copy `docker-compose.runtime.yml` to the runtime host and start it:

```bash
DP_ACME_EMAIL=ops@example.com docker compose -f docker-compose.runtime.yml up -d
```

5. On the control plane, keep `data/runtime/certs/ca.pem`, `cert.pem` and `key.pem`,
   then set:

```env
DP_RUNTIME_MODE=remote
DOCKER_HOST=tcp://203.0.113.20:2376
DOCKER_TLS_VERIFY=1
DP_INGRESS_IP=203.0.113.20
```

6. Deploy with the remote overlay:

```bash
docker compose -f docker-compose.yml -f docker-compose.prod.yml \
  -f docker-compose.remote.yml up -d --build
```

DNS:

- `console.example.com` → control-plane IP
- `*.apps.example.com` and customer custom domains → runtime IP

The control-plane Traefik only serves the console. The runtime Traefik discovers customer
containers through the Docker provider and terminates their TLS.

For additional runtime nodes and the capacity-aware scheduler, see
[`docs/runtime-nodes.md`](runtime-nodes.md). The split-host compose above keeps one
runtime node; registering more nodes uses the same Docker TLS endpoint pattern.

### BuildKit mTLS and cache limits

For a remote BuildKit host, generate certificates:

```bash
BUILDKIT_DNS=build.example.com BUILDKIT_IP=203.0.113.30 \
  bash scripts/buildkit-certs.sh
```

Copy the server cert/key and CA to the BuildKit host. Keep the client cert/key and CA on
the control plane. Deploy with:

```bash
docker compose -f docker-compose.yml -f docker-compose.prod.yml \
  -f docker-compose.buildkit-tls.yml up -d --build
```

BuildKit cache is garbage-collected below `DP_BUILD_CACHE_MB` (default 10240 MB).
Never expose port `1234` publicly; restrict it to the worker IP.

## Object storage connections

Ternzer can connect a service to an S3-compatible bucket. This works on a single VPS
because the bucket lives outside the host.

Cloudflare R2 setup:

1. Create an R2 bucket.
2. Create an R2 API token scoped to that bucket with object read/write access.
3. In the console, open **Object storage → New connection**.
4. Use:

```text
Endpoint: https://<account-id>.r2.cloudflarestorage.com
Region:   auto
Bucket:   <bucket-name>
Path-style: on
```

5. Link the bucket to a service in the same environment.
6. Redeploy the service.

The linked service receives `S3_*` and `AWS_*` variables at deploy time. The secret is
encrypted with `DP_SECRET_KEY` and is never returned by the API. The bucket is not deleted
when the connection is deleted.

For browser uploads, configure the R2 bucket CORS policy to allow your application origin.
For server-side uploads, no CORS policy is needed.

## Service deletion and orphan cleanup

Deleting a service removes its containers, Traefik routes, Docker volumes, platform-built
images and build logs before deleting the database rows. Deleting a project performs the
same cleanup for every service. A worker job also removes containers whose owning service
no longer exists, including containers left behind by an interrupted rollout.

Custom DNS records are not managed by Ternzer and must be removed at the customer's DNS
provider. Volumes are deleted permanently.

## Custom plans (invoice customers)

Custom plans are configured in the same API/database deployment - no separate admin service.
Set `DP_PLATFORM_ADMIN_EMAILS=you@example.com` in `.env`, then recreate `api` and `web` (if
updating from an older release). Sign in at the console with that account and open `/admin`
from the **Platform / Admin** sidebar link. For CLI/automation also set `DP_ADMIN_TOKEN` (24+
random characters):

```bash
docker compose -f docker-compose.yml -f docker-compose.prod.yml up -d --build api worker web
export DP_URL=https://console.ternzer.com
export DP_ADMIN_TOKEN=<value from .env>
scripts/custom-plan.sh teams customer@example.com
```

From `/admin`, search for a workspace, choose **Manage**, enter the negotiated plan details
and save. The same page can suspend, resume, or remove the custom plan. The script below is
useful for automation and does the same thing.

Use `scripts/custom-plan.sh set <team-id> '<json>'` with the negotiated name, `priceMinor`,
`currency` (`inr`/`usd`), `billingInterval` (`month`/`year`), project/service limits,
`bandwidthLimitBytes`, contract dates, `nextInvoiceAt`, and `invoiceNote`. The API validates
limits, stores the plan, assigns
`teams.plan='custom'`, resumes a suspended workspace, and writes an audit event. `suspend`,
`resume`, and `remove` are in the same script. See README "Custom plans (invoice customers)"
for a full JSON example and current enforcement scope (projects, services, monthly outbound
bandwidth; custom domains are unlimited; object storage quotas and managed database backup storage are not yet
enforced).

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
