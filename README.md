# Ternzer — a self-hosted deployment platform

Ternzer (formerly `dp`) is a multi-tenant deployment platform: sign up, create a project,
connect a Git repo or a Docker image, and get a URL. Spring Boot control plane, React
dashboard, Postgres, Traefik, and the Docker engine on one host. The marketing site at `/`
is branded Ternzer; the dashboard lives at `/app`.

```
browser ──► web (React SPA) ──► api (Spring Boot) ──► Postgres (control plane)
                                     │
                                     ▼
                              worker (same jar) ──► rootless BuildKit ──► docker load / run
                                     │
                              Traefik ◄── route files in ./data/traefik/dynamic
```

## What is in the box

### Product (SaaS layer)

| Capability | Status |
|---|---|
| Email/password accounts, signup creates a team + starter project | ✅ |
| **GitHub OAuth login** with account linking + repo scope for private repositories | ✅ |
| **Google OAuth login/signup** with verified-email account linking | ✅ |
| Sessions (HttpOnly, Secure in production, SameSite=Lax, 30 days) | ✅ |
| Email verification for every new email/password signup (24-hour single-use links) | ✅ |
| Self-service password reset over SMTP (1-hour single-use links) | ✅ |
| Teams, memberships (`OWNER` / `ADMIN` / `MEMBER`), team switcher | ✅ |
| Per-team API tokens, revocation, last-used tracking | ✅ |
| Multi-tenant isolation: every resource is scoped by team | ✅ |
| Fixed plan caps by projects, services, monthly bandwidth and domains (Trial, Hobby, Pro) | ✅ |
| Polar billing: Hobby ?385/month and Pro ?1,795/month, app-managed 7-day trial | ? |
| Modern light landing page with product preview, pricing, FAQ and trial CTA | ✅ |
| React dashboard: projects, services, deployments, variables, domains, logs | ✅ |
| Members, tokens, usage, billing pages | ✅ |

### Platform (deploy engine)

| Capability | Status |
|---|---|
| Projects → environments → services | ✅ |
| Deploy a **Docker image** | ✅ |
| Deploy from **Git** (Dockerfile, or generated for `package.json` / `pom.xml` / `requirements.txt`) | ✅ |
| **GitHub repository + branch picker** (public and private repos via OAuth token) | ✅ |
| **Monorepo builds**: repository root directory + Dockerfile path | ✅ |
| **Background workers**: long-running processes with no HTTP route | ✅ |
| **Cron jobs**: UTC schedules, run-to-completion, run history | ✅ |
| **Rootless BuildKit** with remote host and mTLS support | ✅ |
| **S3-compatible object storage connections** with encrypted credentials and env injection | ✅ |
| **Container metrics** with CPU, memory and network charts | ✅ |
| **Alert rules** for CPU, memory and deployment failures with webhook/email delivery | ✅ |
| **Postgres / MySQL / Redis database presets** with generated credentials, named volume and TCP health check | ✅ |
| **Private services** with stable internal DNS (`dp-svc-…`) and no public HTTP route | ✅ |
| Optional **host TCP exposure** for databases and raw TCP services | ✅ |
| Immutable, numbered deployments + audit trail | ✅ |
| Build logs + live streaming over SSE | ✅ |
| Container runtime logs (last 300 lines, auto-refresh) | ✅ |
| Deployment failure reasons shown inline + in the log drawer | ✅ |
| Automatic container port detection from image `EXPOSE` | ✅ |
| Editable port / health path / CPU / memory after creation | ✅ |
| Runtime CPU/memory sizing guard (not a plan/billing limit) | ✅ |
| Health-gated **zero-downtime** cutover | ✅ |
| Automatic hostnames (`*.apps.localhost` locally) | ✅ |
| Custom domains, DNS records, live DNS checks, TXT verification, apex-domain A records | ✅ |
| HTTPS + automatic Let's Encrypt certificates (production overlay) | ✅ |
| Rollback, stop, delete | ✅ |
| Env vars (create-time and editable, encrypted at rest), named volumes | ✅ |
| **Auto deploy on push**: signed GitHub webhook + polling fallback, per service | ✅ |
| Crash detection + restart budget, stale-deploy reaper | ✅ |

### Not in v1 (documented gaps)

- Multi-node workload migration, multi-node ingress/load balancing, managed database
  failover, and the managed Kubernetes runtime planned for a 10,000-customer launch.
  Docker-node scheduling, per-workspace networks, and replicas are implemented for the
  current phase.
- SAML/enterprise SSO and 2FA. Email verification, password reset, and workspace email
  invitations are implemented. Billing is Polar, not Stripe.
- GitHub App install flow and automatic webhook creation. OAuth repo selection and private
  clones work; push triggers use a repo webhook or the polling fallback (see `docs/api.md`).
- Separate build host for public untrusted builds. Rootless BuildKit with resource limits
  is included; point `DP_BUILDKIT_HOST` at a dedicated host and firewall it to the worker.
- Automatic off-site backup upload. The production overlay writes daily local dumps;
  copy them to object storage and test restores.

See `docs/adr/0001-scope.md` for the reasoning and upgrade paths.

## Quickstart

Prerequisites: Docker Desktop (Compose), Java 21+, Git.

```powershell
mvn -f platform/pom.xml -DskipTests package      # api/worker jar
# Local dev with Mailpit (captures verification/reset emails at http://localhost:8025)
docker compose --profile dev --env-file .env.local up -d --build
```

`DP_SMTP_HOST=mailpit`, port `1025`, no auth/TLS is already configured in `.env.local`.

| URL | What |
|---|---|
| **http://localhost:3000** | **Ternzer landing page (start here)** |
| http://localhost:3000/app | Dashboard (sign in first) |
| http://localhost:3000/domains | Custom domains, DNS records and live checks |
| http://localhost:3000/billing | Plan, trial and Polar billing portal |
| http://localhost:8090/actuator/health | API health |
| http://localhost:8081 | Traefik dashboard |
| http://localhost:8025 | Mailpit inbox (local verification/reset emails) |

No demo account is seeded. To create the first owner on an empty database, set
`DP_BOOTSTRAP_EMAIL` and a 16+ character `DP_BOOTSTRAP_PASSWORD` in `.env.local` before the
first start (or configure SMTP and create an account through signup). Signing up provisions
a new team and a `my-app` project.

The dashboard talks to the API through the `web` container's nginx proxy (`/api` → `api:8080`),
so the session cookie is same-origin. The API itself is on `8090` for CLI/CI use.

## Production deployment (single host)

The base Compose file is a local-development stack. The production overlay adds TLS,
HTTP-to-HTTPS redirects, Let's Encrypt, secure cookies, required secrets, and daily backups.

**Full VPS runbook:** [docs/vps-deployment.md](docs/vps-deployment.md). The short path is:

```bash
sudo bash scripts/vps-bootstrap.sh
cp .env.production.example .env
# fill .env; see docs/vps-deployment.md
bash scripts/preflight-prod.sh
bash scripts/deploy-prod.sh
```

The API image now compiles the Spring Boot jar inside Docker, so Maven does not need to be
installed on the VPS. Builds run in rootless BuildKit by default; for public signups,
point `DP_BUILDKIT_HOST` at a separate build host and keep `DP_SIGNUP_ENABLED=false` until
the runtime host is isolated too.

### 1. DNS and firewall

Point these records at the host's public IPv4:

| Record | Example | Purpose |
|---|---|---|
| `A` | `console.example.com` | Dashboard + API proxy |
| `A` | `*.apps.example.com` | Generated service hostnames |
| `A` | `example.com` | Optional apex custom domains |

Open **80** and **443** only. Do not publish `3000`, `8081`, or `8090`; they are bound to
loopback in Compose. TLS certificates are issued on demand through the Traefik HTTP-01 /
TLS-ALPN challenge, so port 443 must be reachable from the internet.

### 2. Configure the environment

```bash
cp .env.production.example .env
# edit .env and fill every blank
openssl rand -base64 48   # DP_SECRET_KEY
openssl rand -base64 36   # DP_API_TOKEN
openssl rand -base64 32   # DP_DB_PASSWORD
```

Set `DP_CONSOLE_HOST`, `DP_APPS_DOMAIN`, `DP_INGRESS_IP`, `DP_ACME_EMAIL`, and
`DP_DASHBOARD_URL=https://<console host>`. Keep `DP_COOKIE_SECURE=true`. Configure SMTP if
customers should reset passwords themselves.

Back up `DP_SECRET_KEY` separately from the database: without it, encrypted service
environment variables cannot be recovered. Do not rotate it without re-saving existing
variables under the new key.

On an empty database with `DP_SIGNUP_ENABLED=false`, set `DP_BOOTSTRAP_EMAIL` and a
16+ character `DP_BOOTSTRAP_PASSWORD`. The first API boot creates that owner once; you can
remove `DP_BOOTSTRAP_PASSWORD` afterwards. Otherwise, temporarily enable signup for the
first account, then disable it again.

### GitHub OAuth (login + repository picker)

Create a **GitHub OAuth App** (Settings → Developer settings → OAuth Apps), not a GitHub App:

| Field | Value |
|---|---|
| Homepage URL | `https://<console host>` |
| Authorization callback URL | `https://<console host>/api/v1/auth/github/callback` |

Set `DP_GITHUB_CLIENT_ID` and `DP_GITHUB_CLIENT_SECRET`. The app requests
`read:user user:email repo`, so connected users can list and clone private repositories.
`DP_GITHUB_OAUTH_CALLBACK_URL` is optional and defaults to
`<DP_DASHBOARD_URL>/api/v1/auth/github/callback`.

When the values are blank, password auth still works and the dashboard hides the GitHub
button. OAuth state is HMAC-signed with `DP_SECRET_KEY` and expires after 10 minutes.
Connection tokens are encrypted in `user_github`; repo clone credentials are stored per
service and never returned by the API.

### Google OAuth (login + signup)

Create a **Google OAuth 2.0 Web application** in Google Cloud Console:

| Field | Value |
|---|---|
| Authorized JavaScript origin | `https://<console host>` |
| Authorized redirect URI | `https://<console host>/api/v1/auth/google/callback` |

Set `DP_GOOGLE_CLIENT_ID` and `DP_GOOGLE_CLIENT_SECRET`. The app requests only
`openid email profile`. Google access tokens are used once for the userinfo call and are
not stored. OAuth state is HMAC-signed and expires after 10 minutes. A verified Google
email links to an existing password account automatically; new accounts are created only
when `DP_SIGNUP_ENABLED=true`.
`DP_GOOGLE_OAUTH_CALLBACK_URL` is optional and defaults to
`<DP_DASHBOARD_URL>/api/v1/auth/google/callback`.

When the values are blank, password auth still works and the dashboard hides the Google
button.

### 3. Build and start

```bash
bash scripts/preflight-prod.sh
bash scripts/deploy-prod.sh
```

The API image compiles the Spring Boot jar inside Docker, so Maven does not need to be
installed on the VPS. The deploy script builds images, starts the stack, and waits for the
API health endpoint.

The API startup check prints `production security checks passed` when it sees a real
`DP_SECRET_KEY`, non-default DB/API credentials, secure cookies, no demo seed, and TLS
routing. Fix any `SECURITY:` errors before inviting customers.

### 4. Verify

```bash
curl -I https://console.example.com
curl -fsS https://console.example.com/api/v1/public/config
# deployed app + custom domain
curl -I https://my-service.apps.example.com
```

Redeploy existing services after switching the production overlay on: route files are
generated on deploy and must move from the `web` entrypoint to `websecure` with a
`certResolver`. Deploy once more from the dashboard after the first production boot.

### 5. Backups

The `backup` service writes a compressed logical dump to `./backups` every 24 hours and
keeps 14 days. Copy those files to object storage on a schedule, and test a restore:

```bash
bash scripts/backup-now.sh
bash scripts/backup-offhost.sh          # requires rclone + DP_BACKUP_REMOTE
bash scripts/restore.sh backups/ternzer-20260101-030000.sql.gz
```

The restore script stops the API and worker, replaces the public schema, restores the dump,
and starts them again. On Windows, `scripts/backup-now.ps1` creates the same dump.

The control-plane dump does not include customer-created database volumes (`dp-vol-*`).
Back those up separately.

### Remaining launch gates

TLS, secure cookies, encrypted secrets, brute-force limits, status checks, rootless
BuildKit, and local backups are handled. Before opening public signups, move BuildKit to a
separate host, isolate the runtime host, move backups off-host, add external
uptime/metrics/alerting, and verify Polar checkout + webhook events with live credentials.

## Auth model

Three ways in, all resolved by `AuthFilter`:

1. **Session cookie** `dp_session` — browser. Set by `/auth/login`, `/auth/signup`, and
   the GitHub/Google OAuth callbacks. HttpOnly, SameSite=Lax, 30-day expiry, and `Secure` when
   `DP_COOKIE_SECURE=true`. Login/signup/reset attempts are rate-limited in memory by email
   and client IP.
2. **Personal API token** `dpt_…` — created in *API tokens*. Only a SHA-256 hash is stored.
   The token belongs to a team, so it cannot cross tenants.
3. **`DP_API_TOKEN`** (default `dev-token`) — legacy bootstrap token used by the local CLI
   and smoke tests; it acts inside the `default` team. Treat it as a break-glass credential.

Team context comes from the `X-Team-Id` header (the dashboard sets it from the team
switcher). If omitted, the user's first membership is used. A token always acts within its
own team. Anything outside the active team returns **404**, not 403, so ids cannot be probed.

Sample:

```powershell
# create a token in the UI, then:
$h = @{ Authorization = "Bearer dpt_…"; "Content-Type" = "application/json" }
Invoke-RestMethod http://localhost:8090/api/v1/projects -Headers $h
```

## Deploy your first service (API)

```powershell
$h = @{ Authorization = "Bearer dev-token"; "Content-Type" = "application/json" }
$projects = Invoke-RestMethod http://localhost:8090/api/v1/projects -Headers $h
$envId = $projects[0].environments[0].id

$svc = Invoke-RestMethod -Method Post -Uri http://localhost:8090/api/v1/services -Headers $h -Body (@{
  environmentId = $envId; name = "whoami"; source = "IMAGE"; imageRef = "traefik/whoami"; port = 80
} | ConvertTo-Json)

$dep = Invoke-RestMethod -Method Post -Uri "http://localhost:8090/api/v1/services/$($svc.service.id)/deployments" `
        -Headers $h -Body '{"reason":"first deploy"}'
```

Poll `/api/v1/deployments/{id}` until `ACTIVE`, then:

```powershell
$domain = (Invoke-RestMethod "http://localhost:8090/api/v1/services/$($svc.service.id)/domains" -Headers $h)[0].hostname
curl.exe -H "Host: $domain" http://localhost/
```

`*.localhost` resolves to 127.0.0.1 in Chrome/Firefox, so the generated URL also works
directly in a browser.

## CLI

```powershell
$env:DP_URL = 'http://localhost:8090'; $env:DP_TOKEN = 'dev-token'   # or a dpt_ token

./cli/dp.ps1 projects
./cli/dp.ps1 create default -Name api -Image nginx:alpine -Port 80
./cli/dp.ps1 deploy <serviceId> -Watch
./cli/dp.ps1 status <deploymentId>
./cli/dp.ps1 logs <deploymentId>
./cli/dp.ps1 env <serviceId> -Set DATABASE_URL=postgres://…
./cli/dp.ps1 domains <serviceId>
./cli/dp.ps1 rollback <deploymentId> -Watch
```

## Architecture

- **`web/`** — React 18 + TypeScript + Vite SPA. Built to static assets, served by nginx,
  which also proxies `/api` (buffering disabled for SSE).
- **`api`** — Spring Boot 3.3 / Java 21, virtual threads, `JdbcClient`, Flyway. Stateless;
  session/token lookups are DB-backed. Never runs builds (`DP_WORKER_ENABLED=false`).
- **`worker`** - the same jar with `DP_WORKER_ENABLED=true` and optional
  `DP_WORKER_CONCURRENCY`. Claims `QUEUED` deployments atomically in Postgres, shells out
  to `docker` (build/pull/run) against the service's runtime node, health-probes on the
  workspace network, and publishes routes across replicas. Periodic jobs use Postgres
  advisory locks so multiple worker replicas are safe.
- **Runtime nodes** - `RuntimeNodeService` resolves the assigned Docker node per service;
  each workspace has its own Docker network. See `docs/runtime-nodes.md` for multi-node
  setup and `docs/scale-readiness.md` for the path to a 10,000-customer Kubernetes launch.
- **Traefik** — file provider. `RouteConfig` writes one YAML per deployment, so routing is
  atomic data, not a proxy reload. Upstreams are container names (Docker DNS), so daemon
  restarts never leave stale IPs.

**Deployment state machine**

```
QUEUED → CLAIMED → BUILDING → BUILT → DEPLOYING → STARTING → HEALTHY → ACTIVE
                 ↘ BUILD FAILED                              ↘ FAILED / CRASHED
ACTIVE → SUPERSEDED (a newer deployment took traffic)
```

**Zero-downtime cutover:** create the new replica container(s) on the workspace network,
wait for every health check, publish the route across all replicas, then drain (`SIGTERM`)
and remove the old deployment's containers. Two versions never share traffic, and nothing
is restarted in place.

## Configuration

Environment variables (defaults in `platform/src/main/resources/application.yml`).

| Variable | Default | Meaning |
|---|---|---|
| `DP_API_TOKEN` | `dev-token` | Legacy bootstrap bearer token (`default` team) |
| `DP_ADMIN_TOKEN` | - | Operator-only token for `/api/v1/admin/**` (custom plan management); never exposed to customer sessions |
| `DP_PLATFORM_ADMIN_EMAILS` | - | Comma-separated account emails allowed to open the in-console `/admin` page |
| `DP_DASHBOARD_URL` | `http://localhost:3000` | Where `:8090/` redirects humans |
| `DP_APPS_DOMAIN` | `apps.localhost` | Suffix for generated hostnames |
| `DP_INGRESS_IP` | — | Public IPv4 for apex/root domain A records |
| `DP_DOCKER_NETWORK` | `dp-apps` | Console/Traefik network; customer containers use per-workspace `dp-team-*` networks |
| `DP_PROBE_NETWORK` | `dp-probe` | Legacy probe network; new health probes run on the workspace network |
| `DP_WORKER_CONCURRENCY` | `1` | Concurrent deployment loops per worker process (Compose worker defaults to 2) |
| `DP_DB_POOL_SIZE` | `10` | Hikari connection pool size per API/worker process |
| `DP_SCHEDULER_THREADS` | `4` | Scheduled-task pool size per process |
| `DP_TCP_PORT_RANGE_START` / `DP_TCP_PORT_RANGE_END` | `30000` / `30999` | Host port range auto-assigned to TCP-exposed services |
| `DP_TCP_BIND_IP` | `0.0.0.0` | Host interface for published TCP ports; use `127.0.0.1` to keep them local |
| `DP_DATA_DIR` | `/data` | Build dirs, logs, Traefik route files |
| `DP_STARTUP_GRACE_SECONDS` | `120` | Health-check window for a new container; raise it for slow JVM apps on tight CPU limits |
| `DP_DRAIN_SECONDS` | `5` | Grace period before killing the old container |
| `DP_MAX_RESTARTS` | `5` | Restart budget before marking a service `CRASHED` |
| `DP_BUILD_TIMEOUT_MINUTES` | `20` | Max build duration |
| `DP_BUILD_MODE` | `local` | `buildkit` runs Dockerfiles in rootless BuildKit; `local` uses the host daemon |
| `DP_BUILDKIT_HOST` | — | BuildKit gRPC endpoint, e.g. `tcp://buildkit:1234` or a separate build host |
| `DP_BUILDKIT_CA` / `CERT` / `KEY` | — | Client mTLS files for a remote BuildKit host |
| `DP_BUILD_MEMORY_MB` / `DP_BUILD_CPU_LIMIT` | `2048` / `2.0` | BuildKit container resource limits |
| `DP_BUILD_CONCURRENCY` | `1` | Maximum simultaneous builds |
| `DP_BUILD_CACHE_MB` | `10240` | BuildKit cache garbage-collection target |
| `DP_RUNTIME_MODE` | `local` | `remote` uses a separate Docker host over TLS |
| `DP_SERVICE_CPU_LIMIT` / `DP_SERVICE_MEMORY_MB` | `0.5` / `512` | Default runtime sizing for a new service (not a plan limit) |
| `DP_HOST_CPU_BUDGET` / `DP_HOST_MEMORY_BUDGET_MB` | `8.0` / `8192` | Host-wide runtime guard across all services; requests exceeding it are rejected |
| `DOCKER_HOST` / `DOCKER_TLS_VERIFY` | — | Remote Docker endpoint for `DP_RUNTIME_MODE=remote` |
| `DP_WORKER_ENABLED` | `true` | `false` on API-only instances |
| `DP_ENV` | `development` | Set to `production` for startup security checks |
| `DP_COOKIE_SECURE` | `false` | Set `true` when the dashboard is HTTPS |
| `DP_SIGNUP_ENABLED` | `true` | `false` makes account creation invite-only |
| `DP_BOOTSTRAP_EMAIL` / `DP_BOOTSTRAP_PASSWORD` | — | One-time first owner created once on an empty database |
| `DP_SECRET_KEY` | — | Encrypts service env vars with AES-256-GCM at rest |
| `DP_AUTH_MAX_ATTEMPTS` / `DP_AUTH_WINDOW_MINUTES` | `10` / `15` | Login/signup/reset brute-force window |
| `DP_GITHUB_CLIENT_ID` / `DP_GITHUB_CLIENT_SECRET` | — | Enables GitHub login and the repository picker |
| `DP_GOOGLE_CLIENT_ID` / `DP_GOOGLE_CLIENT_SECRET` | — | Enables Google login and signup |
| `DP_TRAEFIK_ENTRYPOINT` / `DP_TRAEFIK_TLS` | `web` / `false` | Route entrypoint and TLS block; production overlay sets `websecure` / `true` |
| `DP_TRAEFIK_CERT_RESOLVER` | `le` | Traefik certificate resolver name |
| `DP_ACME_EMAIL` | — | Let's Encrypt account email (production overlay) |
| `DP_SMTP_HOST` / `DP_SMTP_PORT` | — / `587` | Outbound mail; password reset is disabled while host is blank |
| `DP_SMTP_USERNAME` / `DP_SMTP_PASSWORD` | — | SMTP credentials |
| `DP_SMTP_AUTH` / `DP_SMTP_STARTTLS` | `true` / `true` | SMTP transport security |
| `DP_MAIL_FROM` | `no-reply@ternzer.com` | From address for verification/reset email; contact email is `contact@ternzer.com` |
| `DP_POLAR_ACCESS_TOKEN` | — | Polar organization access token |
| `DP_POLAR_PRODUCT_ID` | — | ID of the recurring monthly Pro product (₹1,795) |
| `DP_POLAR_HOBBY_PRODUCT_ID` | — | ID of the recurring monthly Hobby product (₹385) |
| `DP_POLAR_YEARLY_PRODUCT_ID` | — | ID of the recurring yearly Pro product (₹21,540) |
| `DP_POLAR_HOBBY_YEARLY_PRODUCT_ID` | — | ID of the recurring yearly Hobby product (₹4,620) |
| `DP_POLAR_WEBHOOK_SECRET` | — | Signing secret for `/api/v1/hooks/polar` |
| `DP_POLAR_SERVER` | `https://api.polar.sh` | Use `https://sandbox-api.polar.sh` to test |
| `DP_POLAR_SUCCESS_URL` | `http://localhost:3000/billing?checkout_id={CHECKOUT_ID}` | Checkout return URL |
| `DP_POLAR_PORTAL_RETURN_URL` | `http://localhost:3000/billing` | Back link in the Polar portal |
| `DP_POLAR_TRIAL_DAYS` | `7` | App-managed trial length shown in the UI; Polar trial is disabled |
| `DP_POLAR_PRICE_MINOR` | `179500` | Pro INR reference price; checkout uses the Polar product catalogue |
| `DP_POLAR_HOBBY_PRICE_MINOR` | `38500` | Hobby INR reference price; checkout uses the Polar product catalogue |
| `DP_POLAR_YEARLY_PRICE_MINOR` | `2154000` | Pro yearly INR reference price |
| `DP_POLAR_HOBBY_YEARLY_PRICE_MINOR` | `462000` | Hobby yearly INR reference price |
| `DP_POLAR_USD_PRICE_MINOR` | `1899` | Pro USD fallback price used by the Polar setup script |
| `DP_POLAR_HOBBY_USD_PRICE_MINOR` | `399` | Hobby USD fallback price used by the Polar setup script |
| `DP_POLAR_YEARLY_USD_PRICE_MINOR` | `22788` | Pro yearly USD fallback price |
| `DP_POLAR_HOBBY_YEARLY_USD_PRICE_MINOR` | `4788` | Hobby yearly USD fallback price |
| `DP_POLAR_CURRENCY` | `inr` | Default/display currency; checkout localizes from the customer IP |

## Plans and billing (Polar)

The launch pricing is deliberately flat so a single VPS cannot be oversold by one team:

| Plan | Price | Projects | Services | Bandwidth/month | Custom domains |
|---|---|---|---|---|---|
| Free trial | ₹0 for 7 days | 1 | 3 | 1 GB | Unlimited |
| Hobby | ₹385/month or ₹4,620/year | 10 | 7 | 7 GB | Unlimited |
| Pro | ₹1,795/month or ₹21,540/year | 100 | 30 | 25 GB | Unlimited |

New workspaces get a **7-day trial** with **1 project, 3 services, 1 GB bandwidth/month, and unlimited custom domains**. When the trial ends, services stop until the workspace subscribes. Paid plans are billed monthly or yearly from the day of subscription; there is no second trial.

Bandwidth is outbound traffic from running service containers, measured from Docker network TX counters on the worker. It resets at 00:00 UTC on the 1st of each calendar month and applies to both monthly and yearly subscriptions. There are no metered overage charges: reaching the cap blocks the workspace (`teams.bandwidth_blocked_at`), stops its services, and automatically resumes them after the reset or a plan upgrade with more bandwidth. Usage is approximate platform-level accounting, not proxy/CDN-grade billing.

CPU and RAM are **not plan limits**. Plans differ only by projects, services, and bandwidth. Custom domains are unlimited on every plan. Runtime sizing is protected on the host: new services default to `0.5 vCPU / 512 MB`, and total allocations across all services must fit `DP_HOST_CPU_BUDGET` / `DP_HOST_MEMORY_BUDGET_MB` so a workspace cannot exhaust the VPS.

Polar is the merchant of record. Indian customers are charged INR; other countries fall back to the product's USD price, selected by Polar from the customer IP. Custom plans for higher limits and invoice billing are handled by contact, not self-serve checkout.

1. Create an organization access token in Polar with product and webhook write scopes.
2. Put it in `.env` as `DP_POLAR_ACCESS_TOKEN`, then run:
   ```bash
   python3 scripts/polar-setup.py
   ```
   The script creates or updates the Hobby (₹385) and Pro (₹1,795) recurring products,
   creates or updates the webhook at `https://<DP_CONSOLE_HOST>/api/v1/hooks/polar`, and
   writes the product IDs and webhook secret back into `.env`. Checkout uses the product
   catalogue prices so Polar can include its required default-currency fallback.
3. Restart `api` and `worker` so they pick up the new values:
   ```bash
   docker compose -f docker-compose.yml -f docker-compose.prod.yml restart api worker
   ```

Manual setup is the same: create two recurring monthly products, add a webhook for
`subscription.*` and `customer.state_changed` at API version `2026-10`, and set
`DP_POLAR_PRODUCT_ID`, `DP_POLAR_HOBBY_PRODUCT_ID`, and `DP_POLAR_WEBHOOK_SECRET`.

The backend creates checkout sessions with `external_customer_id = team id`, copies
`team_id` and the chosen `plan` into subscription metadata, and verifies Standard Webhooks
signatures. A verified `subscription.active`/`trialing` event flips `teams.plan` to `hobby`
or `pro`; `revoked` moves the team to the internal `expired` state (`suspended_at` set,
services stopped). Webhook ids are stored for idempotency. Plan changes and cancellation use
the Polar customer portal.

There is no Free plan. Trial expiry, revocation and past-due suspension move workspaces to
`teams.plan = 'expired'`; data is preserved and subscribing resumes deployments.

Billing is optional: when the Polar variables are unset, the landing page and pricing still
work and the Billing page explains that the instance is not configured.

### Custom plans (invoice customers)

For negotiated flat-rate customers, set `DP_PLATFORM_ADMIN_EMAILS` to your console account
email(s) (comma-separated) in `.env`, then restart/recreate `api`. Platform admins get a
**Platform / Admin** link in the console sidebar leading to `/admin`, where you can search
workspaces, assign or update a custom plan, change invoice status, suspend/resume, and remove
the plan. Customer sessions and team roles never grant platform admin access; the server checks
the session email against the allowlist on every `/api/v1/admin/**` call.

For CLI/automation, also set `DP_ADMIN_TOKEN` (24+ random characters). All changes are written
to the team audit log. You can also use the script against the same operator-only API:

Find the team id, then create or replace its custom plan:

```bash
export DP_URL=https://console.ternzer.com
export DP_ADMIN_TOKEN=<operator secret>

scripts/custom-plan.sh teams customer@example.com
scripts/custom-plan.sh set <team-id> '{
  "name": "Growth",
  "priceMinor": 5000000,
  "currency": "inr",
  "billingInterval": "month",
  "projectLimit": 50,
  "serviceLimit": 50,
  "bandwidthLimitBytes": 107374182400,
  "contractStart": "2026-12-16",
  "contractEnd": "2027-03-31",
  "nextInvoiceAt": "2027-01-01T00:00:00Z",
  "invoiceNote": "Invoice #001 / NET-15"
}'
```

- `priceMinor` is in the smallest currency unit (paise for INR, cents for USD).
- `currency` is `inr` or `usd`; `billingInterval` is `month` or `year`.
- `bandwidthLimitBytes` is the monthly outbound bandwidth cap in bytes (default 25 GiB when omitted).
  For example, `107374182400` = 100 GiB and `26843545600` = 25 GiB.
- `status` is optional: `active` (default), `past_due`, or `canceled`.
- `scripts/custom-plan.sh suspend <team-id>` stops the workspace while keeping its plan;
  `resume <team-id>` restarts it. `remove <team-id>` deletes the custom plan, stops services,
  and leaves the workspace in the internal `expired` state until it subscribes. Lowering
  limits does not resize existing services; creating a service
  beyond the service or project cap is rejected.

The customer's Billing page shows the custom plan price, billing interval, contract dates,
invoice details and hard caps instead of Polar checkout. The Usage page shows projects,
services, and monthly bandwidth usage against the custom limits, marked as flat-rate (usage
does not alter the invoice). Polar checkout, portal and webhooks are ignored for custom-plan
teams. Projects, services, and monthly bandwidth are enforced (custom domains are unlimited); object-storage
quotas, build-minute caps and managed database backup storage quotas are not yet implemented,
so do not promise them in a custom contract.

## Domains and DNS

Every service gets a platform hostname automatically. The **Domains** page (`/domains`)
manages custom hostnames across the whole workspace:

1. Add a hostname and choose the target service.
2. Copy the generated records into your DNS provider:
   - `TXT _dp-verify.<host>` proves ownership.
   - `CNAME <host> -> DP_APPS_DOMAIN` routes subdomains.
   - `A <host> -> DP_INGRESS_IP` routes apex/root domains, because a CNAME at the zone
     apex is not valid DNS.
3. Click **Recheck DNS** to see the live TXT, CNAME, A, and AAAA values.
4. Click **Verify ownership**, then deploy or redeploy the service so Traefik publishes the
   new hostname. Unverified custom hostnames are intentionally not routed.

Ternzer is not an authoritative DNS host: it generates the correct records and verifies
them, while your existing DNS provider remains the source of truth. Live checks use the
container's resolver, so give changes a few minutes to propagate. On a local install,
`DP_APPS_DOMAIN` defaults to `apps.localhost`; set it to a publicly resolvable hostname
before using a real custom domain. In production, Traefik issues and renews certificates
for both platform and verified custom hostnames; unverified domains are not routed.

## Private services and databases

Create a service and choose **Database** to provision PostgreSQL 16 or MySQL 8.4. Ternzer
generates the database/user/password environment variables and a named volume for data.
The service is private by default: it gets no public HTTP route, but it has a stable
hostname on the shared `dp-apps` network.

- Internal address: `dp-svc-<12 hex chars>:<container port>` (shown on the service card
  and in Settings → Networking). Use it from another service's environment, for example
  `DATABASE_URL=postgres://ternzer:<password>@dp-svc-123456789abc:5432/app`.
- The alias depends only on the service id, so it survives renames and redeploys.
- Database readiness is checked over TCP, not HTTP, with a first-boot grace of up to 180s.
- Networking changes (private/public, TCP exposure) take effect on the next deployment.
  The dashboard redeploys automatically when you save those changes; API clients should
  call `POST /services/{id}/deployments`.
- **Expose a host TCP port** reserves a port from `DP_TCP_PORT_RANGE_*` and publishes it
  on `DP_TCP_BIND_IP`. This is deliberately opt-in: exposing a database to the internet is
  risky. Prefer the internal hostname for app-to-database traffic and restrict the public
  port in your firewall if external clients need it.
- TCP-exposed services cannot overlap old and new containers on the same host port, so
  their redeploy stops the old container before starting the new one (brief downtime).
- Database data lives in Docker named volumes (`dp-vol-*`). The control-plane backup job
  does **not** back these up: snapshot or dump them separately and copy the backups
  off-host before relying on them.
- Private services share the host's Docker network. They are not routable from the
  internet through Traefik, but they are not a substitute for per-tenant network isolation.
  Do not run untrusted customer workloads until build/runtime isolation is added.

## Project layout

```
platform/                     Spring Boot control plane + worker
  src/main/java/dev/dp/platform/
    identity/                 users, teams, memberships, sessions, API tokens, bootstrap
    projects/                 projects, environments, project overview endpoint
    services/                 services, env vars, volumes
    deployments/              state machine, DB queue, orchestrator, reconciler, SSE
    builds/                   git clone + docker build + framework detection
    runtime/                  DockerRuntime, health probe, Traefik route files
    networking/               domains + DNS verification
    billing/                  Polar checkout, portal, signed webhooks, entitlements
    common/                   tenancy guards, auth thread-context, errors, audit log, secret cipher
  src/main/resources/db/migration/    V1 schema … V6 password reset
  src/test/java/…             routing + webhook unit tests
web/                          React + Vite dashboard and landing page
  src/pages/                  Landing, auth, Projects, Project, Billing, Domains, Members, Tokens, Usage
  src/components/             AppShell, Modal, Status, LogDrawer, Icon
  Dockerfile, nginx.conf      static build + /api reverse proxy + security headers
docker-compose.yml            local stack: postgres, traefik, api, worker, web
docker-compose.prod.yml       TLS overlay: ACME, HTTPS redirect, backups, required secrets
scripts/                      backup/restore helpers
cli/dp.ps1                    PowerShell CLI
docs/                         API reference + decision records
```

## Tests

```powershell
mvn -f platform/pom.xml test     # backend unit tests
npm --prefix web run build       # type-check + production bundle
```

The integration path (signup → tenant isolation → deploy image → domain → rollback) is
exercised manually against the running stack; see the smoke commands in this README.

## Troubleshooting

- **Dashboard shows "not authenticated"** — sign in at `/login`. The session cookie is
  HttpOnly; clearing site data logs you out.
- **`401` from the API** — use a `dpt_` token from the UI or the legacy `DP_API_TOKEN`.
- **`403 you are not a member of that team`** — the `X-Team-Id` header points at a team the
  caller does not belong to.
- **`404` on a resource you can see in the DB** — tenancy is doing its job: the resource
  belongs to another team.
- **Deployment stuck in `QUEUED`** — worker not running, or `DP_WORKER_ENABLED=false`
  everywhere. Check `docker compose logs worker`.
- **`FAILED` with "health check did not pass"** - wrong `port` or `healthcheckPath`, or the app is still starting. Slow JVM apps on low CPU limits may need a larger `DP_STARTUP_GRACE_SECONDS` (default `120`).
- **404 from Traefik but deployment is `ACTIVE`** — inspect `data/traefik/dynamic/` and
  `docker compose logs traefik`.
- **Rebuild loop / `image already exists`** — never add `build:` to the worker service; it
  shares the `dp/platform:dev` image built by `api`.
