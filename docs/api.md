# API reference

Base URL: `http://localhost:8090/api/v1` (direct) or `http://localhost:3000/api/v1` (via the
dashboard proxy).

## Authentication

Three accepted credentials:

| Credential | How | Scope |
|---|---|---|
| Session cookie `dp_session` | `POST /auth/login` / `/auth/signup` | user's selected team |
| Personal token `dpt_…` | `Authorization: Bearer dpt_…` or `X-Api-Key` | the token's team |
| `DP_API_TOKEN` (default `dev-token`) | `Authorization: Bearer dev-token` | `default` team (bootstrap/CLI) |

Team selection: send `X-Team-Id: <uuid>`. It must be a team the user belongs to (else `403`).
Without it, the user's first membership is used. A personal token ignores the header.

All resources are scoped to the active team. Reading or mutating another team's resource
returns `404` (existence is not disclosed).

Errors are JSON: `{ "error": "message", "at": "timestamp" }`.

## Auth

| Method | Path | Body | Notes |
|---|---|---|---|
| POST | `/auth/signup` | `{ "name", "email", "password", "teamName"? }` | creates unverified user + team + `my-app` project, sends verification email, sets session cookie; returns 503 without SMTP |
| POST | `/auth/login` | `{ "email", "password" }` | sets session cookie; rate-limited by email + IP |
| POST | `/auth/verify-email` | `{ "token" }` | verifies a signup email token (public; single-use, 24-hour expiry) |
| POST | `/auth/resend-verification` | | resends the verification email for the logged-in unverified user; rate-limited |
| POST | `/auth/forgot-password` | `{ "email" }` | sends a 1-hour single-use reset link when SMTP is configured; always returns `{ ok: true }` |
| POST | `/auth/reset-password` | `{ "token", "password" }` | changes the password, verifies the email, and revokes all sessions for that user |
| POST | `/auth/logout` | | deletes the session and clears the cookie |
| GET | `/auth/github/start?mode=login&returnTo=/app` | | redirects to GitHub OAuth; use `mode=connect` for repo linking (requires a session) |
| GET | `/auth/github/callback` | | OAuth callback; links/creates the user, stores the token, sets the session cookie |
| GET | `/auth/google/start?returnTo=/app` | | redirects to Google OAuth for login or signup |
| GET | `/auth/google/callback` | | OAuth callback; links/creates the user and sets the session cookie |
| GET | `/auth/me` | | `{ user: { ..., emailVerifiedAt }, teams: [{ team, role }], activeTeamId }` |
<!-- unverified sessions may only call /auth/me, /auth/verify-email, /auth/resend-verification and /auth/logout -->
| GET | `/auth/tokens` | | tokens for the active team (never the secret) |
| POST | `/auth/tokens` | `{ "name": "ci", "teamId"?: uuid }` | returns `{ token, value }` — `value` shown once |
| DELETE | `/auth/tokens/{id}` | | revoke |

Public runtime flags (no session): `GET /api/v1/public/config` returns
`{ signupEnabled, billingConfigured, passwordResetEnabled, emailVerificationRequired, githubEnabled, googleEnabled }`.
The auth pages use this to hide closed signup and social-login buttons.

## Google

Google OAuth is enabled by `DP_GOOGLE_CLIENT_ID` / `DP_GOOGLE_CLIENT_SECRET`. The flow
requests `openid email profile`; tokens are discarded after the userinfo lookup. OAuth
state is HMAC-signed and expires after 10 minutes. A verified Google email links to an
existing account, and new accounts respect `DP_SIGNUP_ENABLED`. The callback URL defaults to
`<DP_DASHBOARD_URL>/api/v1/auth/google/callback` or can be overridden with
`DP_GOOGLE_OAUTH_CALLBACK_URL`.

## GitHub

GitHub OAuth is enabled by `DP_GITHUB_CLIENT_ID` / `DP_GITHUB_CLIENT_SECRET`. Tokens are
requested with `read:user user:email repo` so private repositories can be listed and cloned.
OAuth state is HMAC-signed with `DP_SECRET_KEY` and expires after 10 minutes.

| Method | Path | Notes |
|---|---|---|
| GET | `/github/status` | `{ configured, connected, repoAccess, login, avatarUrl }` |
| GET | `/github/repos` | up to 100 repos sorted by recent push, including private repos |
| GET | `/github/repos/{owner}/{repo}/branches` | branch names, commit SHAs and protection flags |
| DELETE | `/github/connection` | unlinks the current user's GitHub token |

Creating a GIT service with a `github.com` URL automatically attaches the current user's
clone token, so private builds work without exposing the token in the service response.
A teammate who can see the service but has not connected GitHub cannot use their own token
to replace it; create a new service from your own connection instead.

Passwords: PBKDF2-HMAC-SHA256, 210k iterations, per-password salt. Sessions/tokens are stored
as SHA-256 hashes only.

## Teams

| Method | Path | Body | Notes |
|---|---|---|---|
| GET | `/teams/{id}` | | `{ team, members[], usage, role }` |
| PATCH | `/teams/{id}` | `{ "name": "Acme" }` | `OWNER`/`ADMIN` |
| GET | `/teams/{id}/members` | | |
| POST | `/teams/{id}/members` | `{ "email", "role" }` | user must already have an account |
| DELETE | `/teams/{id}/members/{userId}` | | cannot remove yourself |
| GET | `/teams/{id}/usage` | | `{ plan, planName, projects, services, deployments, projectLimit, serviceLimit, bandwidthUsedBytes, bandwidthLimitBytes, bandwidthResetAt, bandwidthBlocked, domainLimit, customPlan }` |

## Projects

| Method | Path | Body | Notes |
|---|---|---|---|
| GET | `/projects` | | each item is `{ project, environments[] }` |
| POST | `/projects` | `{ "name": "my-app" }` | creates a `production` environment; quota-checked |
| GET | `/projects/{id}` | | |
| GET | `/projects/{id}/overview` | | dashboard payload: project, environments, service cards (domains + latest deployment), usage |
| DELETE | `/projects/{id}` | | cascades to services and deployments |
| GET | `/projects/{id}/environments` | | |
| POST | `/projects/{id}/environments` | `{ "name": "staging", "kind": "PREVIEW" }` | |

## Metrics and alerts

| Method | Path | Body | Notes |
|---|---|---|---|
| GET | `/services/{id}/metrics?range=1h\|24h\|7d` | | CPU, memory and network series |
| GET | `/services/{id}/alerts` | | rules plus recent alert events |
| POST | `/services/{id}/alerts` | `{ metric, threshold, webhookUrl, email, cooldownMinutes }` | metric is `CPU`, `MEMORY` or `DEPLOYMENT_FAILED` |
| DELETE | `/services/{id}/alerts/{ruleId}` | | |

Metrics are sampled every 60 seconds by the worker and retained for 7 days. Alert webhooks
receive a JSON POST with `type`, `metric`, `serviceId`, `message`, `value`, `threshold` and
`timestamp`. Email alerts use the configured SMTP server.

## Object storage

| Method | Path | Body | Notes |
|---|---|---|---|
| GET | `/storage` | | connections for the active team, including linked service |
| POST | `/storage` | `{ environmentId, name, provider, endpoint, region, bucket, accessKey, secretKey, pathStyle }` | credentials are encrypted; secret is never returned |
| DELETE | `/storage/{id}` | | deletes the connection, not the bucket |
| POST | `/storage/{id}/link/{serviceId}` | | links one service in the same environment |
| DELETE | `/storage/{id}/link/{serviceId}` | | unlinks the service |

A linked service receives `S3_ENDPOINT`, `S3_REGION`, `S3_BUCKET`, `S3_ACCESS_KEY_ID`,
`S3_SECRET_ACCESS_KEY`, `S3_FORCE_PATH_STYLE`, and matching `AWS_*` variables on its next
deployment. Redeploy the service after linking.

## Services

| Method | Path | Body | Notes |
|---|---|---|---|
| GET | `/services?projectId=…` | | or `?environmentId=…`; no filter returns the team's services |
| POST | `/services` | see below | quota-checked |
| GET | `/services/{id}` | | includes domains, volumes, env |
| PATCH | `/services/{id}` | any mutable field | `null` means "keep"; `port: 0` resets to auto-detect |
| DELETE | `/services/{id}` | | stops containers first |
| GET | `/services/{id}/env` | | `{ "KEY": "value" }` |
| PUT | `/services/{id}/env` | `{ "KEY": "value" }` | replaces the whole set |
| POST | `/services/{id}/env` | `{ "key": "K", "value": "V" }` | upsert; `value: null` deletes |
| GET | `/services/{id}/volumes` | | |
| POST | `/services/{id}/volumes` | `{ "name": "pgdata", "mountPath": "/var/lib/postgresql/data" }` | |
| DELETE | `/services/{id}/volumes/{volumeId}` | | removes the record, not the data |

Create-service body:

```json
{
  "environmentId": "uuid (required)",
  "name": "api",
  "kind": "APP | WORKER | CRON | DATABASE",
  "source": "IMAGE | GIT",
  "imageRef": "traefik/whoami",
  "repoUrl": "https://github.com/user/repo",
  "branch": "main",
  "dockerfilePath": "docker/Dockerfile",
  "rootDirectory": "apps/api",
  "port": 3000,
  "healthcheckPath": "/health",
  "replicas": 1,
  "cpuLimit": 1.0,
  "memoryMb": 512,
  "startCommand": null,
  "autoDeploy": false,
  "privateService": false,
  "exposeTcp": false,
  "env": { "DATABASE_URL": "postgres://…", "API_KEY": "…" }
}
```

- `source: IMAGE` requires `imageRef`. `source: GIT` requires `repoUrl`.
- Omit `source` and the platform infers it from `imageRef` vs `repoUrl`.
- Omit `port` to read `EXPOSE` from the image, falling back to `8080`.
- The resolved port is used consistently for the container, the health check and the Traefik route.
- `privateService: true` gives the service a stable internal hostname but no public HTTP route.
- `kind: WORKER` runs a long-lived process with no port, route, health-check path, or domain.
- `kind: CRON` runs on `cronExpression` (UTC five-field expression), executes to completion,
  and stores its runtime output in the deployment log.
  It is always private; success means the container is still running after startup.
- `rootDirectory` selects the Docker build context for monorepos. `dockerfilePath` is relative
  to that root; when blank, `Dockerfile` or a generated file is used.
- `env` is applied after creation. `PUT /services/{id}/env` replaces the full set later.
  Variable names must match `[A-Za-z_][A-Za-z0-9_]*`; values are encrypted at rest.
- `exposeTcp: true` reserves an auto-assigned host port (or send `publicPort` to choose one).
  Networking changes take effect on the next deployment; API clients should call
  `POST /services/{id}/deployments` after PATCHing private/TCP settings.
  Only TCP is published. `PATCH` with `{ "exposeTcp": false }` releases it.

Database preset body:

```json
{
  "environmentId": "uuid",
  "name": "db",
  "databaseEngine": "POSTGRES",
  "databaseName": "app",
  "databaseUser": "ternzer",
  "exposeTcp": false
}
```

`databaseEngine` is `POSTGRES`, `MYSQL` or `REDIS`. The service is created as a private
`DATABASE` with the correct image/port, generated `POSTGRES_*` or `MYSQL_*` environment
variables, a TCP health check, and a named `data` volume. The generated password is
returned by `GET /services/{id}/env`. Database services cannot be made public.

### Auto deploy

Toggle with `PATCH /services/{id}` and `{ "autoDeploy": true }`. The first time it is enabled
for a Git service the platform generates a `webhookSecret` (returned on the service). The
worker also polls the branch head with `git ls-remote` every
`DP_AUTO_DEPLOY_POLL_SECONDS` (default 60) so localhost works without an inbound webhook.

Push webhook (public, no session — authenticated by the HMAC signature):

| Method | Path | Notes |
|---|---|---|
| POST | `/api/v1/hooks/github/{serviceId}` | GitHub `push` event; header `X-Hub-Signature-256` = `sha256=` + HMAC-SHA256(secret, raw body) |

Configure it in GitHub under repo → Settings → Webhooks: content type `application/json`,
event `push`, secret from the dashboard. The handler checks the branch, the repository URL and
dedupes on commit SHA; a failed deploy can be retried by redelivery. `ping` events return 200.
Services store the last observed/deployed SHA in `lastCommitSha`, and each deployment records
`commitSha`.

## Billing

Hobby is ₹385/month or ₹4,620/year and Pro is ₹1,795/month or ₹21,540/year, billed by Polar. New workspaces
get a separate app-managed 7-day trial with 1 project, 3 services, 1 GB monthly bandwidth,
and unlimited custom domains. When it expires, services stop until a subscription is active. Billing state
is per team (the team is the billing account). `teams.plan` is the entitlement source of
truth: `trial`, `hobby`, or `pro` while active; `expired` when trial/payment expires
(blocked until subscribing). There is no public Free plan. Fixed caps are enforced
server-side:

| Plan | Projects | Services | Bandwidth/month | Custom domains |
|---|---|---|---|---|
| `trial` | 1 | 3 | 1 GB | Unlimited |
| `hobby` | 10 | 7 | 7 GB | Unlimited |
| `pro` | 100 | 30 | 25 GB | Unlimited |

Bandwidth is outbound container traffic measured by the worker from Docker network TX
counters and resets on the 1st of each calendar month (UTC). Reaching the cap sets
`teams.bandwidth_blocked_at` and stops services until reset or a plan upgrade. CPU/RAM are
platform runtime controls, not billing-plan limits; scheduled/created services default to
`DP_SERVICE_CPU_LIMIT` and `DP_SERVICE_MEMORY_MB`, with total allocations bounded by the
global host budget.

| Method | Path | Body | Notes |
|---|---|---|---|
| GET | `/billing` | | `{ plan, planName, status, configured, priceMinor, usdPriceMinor, interval, currency, trialDays, currentPeriodEnd, trialEnd, accountTrialEndsAt, cancelAtPeriodEnd, suspended, bandwidthBlocked, hasSubscription, provider, plans[], customPlan }` |
| POST | `/billing/checkout?plan=hobby\|pro&interval=month\|year` | | creates a Polar checkout session and returns `{ "url" }`; `OWNER`/`ADMIN` only |
| POST | `/billing/portal` | | creates a Polar customer portal session and returns `{ "url" }`; `OWNER`/`ADMIN` only |
| POST | `/api/v1/hooks/polar` | raw Polar event | public; authenticated by `webhook-signature` |

Checkout sends `external_customer_id = <team id>`, `metadata.team_id`, `metadata.plan`, the
account email, and `customer_ip_address`. Polar has no trial configured here; the first month
is charged immediately. It uses the prices configured on the Polar product catalogue rather
than an ad-hoc price override. Both Polar products are recurring monthly and carry INR plus a
USD fallback. Polar uses the forwarded customer IP to choose INR for Indian customers and USD
for other countries, falling back to the organization default currency. The selected product
ID is stored by Polar, and the webhook falls back to it when metadata is missing.

Webhook verification follows Standard Webhooks: sign
`<webhook-id>.<webhook-timestamp>.<raw body>` with HMAC-SHA256 and compare the base64 digest
in the space-separated `webhook-signature` header. Both `whsec_` (base64 payload) and legacy
literal `polar_whs_` secrets verify. Timestamps older than 5 minutes are rejected, and
`webhook-id` is stored in `billing_events` so retries are idempotent.

Handled events: every `subscription.*` event and `customer.state_changed`. Subscription
metadata/customer `external_id` maps the event to a team. A verified active/trialing event
sets the plan to `metadata.plan`, falling back to the product ID and then `pro`;
revocation/cancellation sets it to `expired` and stops services. `past_due` keeps paid access while Polar
retries the payment, and the Billing page directs the owner to the portal.
When Polar is unconfigured, `/billing` reports `configured: false`, checkout/portal return
`503`, and the dashboard explains which environment variables are missing.

## Deployments

| Method | Path | Body | Notes |
|---|---|---|---|
| GET | `/services/{id}/deployments?limit=50` | | newest first |
| POST | `/services/{id}/deployments` | `{ "reason": "…", "imageRef": "optional override" }` | returns immediately with `QUEUED` |
| GET | `/deployments/{id}` | | |
| GET | `/deployments/{id}/logs` | | plain text build log |
| GET | `/deployments/{id}/logs/stream` | | SSE: `log` events, then `status` |
| GET | `/deployments/{id}/container-logs` | | `{ container, state, logs }` — last 300 lines of container output |
| POST | `/deployments/{id}/rollback` | | deploys that deployment's image again |
| POST | `/deployments/{id}/stop` | | stops the container, marks `STOPPED` |

Status values: `QUEUED, CLAIMED, BUILDING, BUILT, DEPLOYING, STARTING, HEALTHY, ACTIVE,
SUPERSEDED, FAILED, CRASHED, STOPPED`.

SSE from the browser uses the session cookie automatically (same-origin through `/api`). For
non-browser clients EventSource may also pass `?token=<dpt_ token>`.

```js
const es = new EventSource(`/api/v1/deployments/${id}/logs/stream`);
es.addEventListener('log', e => console.log(e.data));
es.addEventListener('status', e => { console.log('done:', e.data); es.close(); });
```

## Domains

| Method | Path | Body | Notes |
|---|---|---|---|
| GET | `/domains` | | all team domains, attachable services, `appsDomain`, `ingressIp` |
| GET | `/services/{id}/domains` | | default domain is created automatically |
| POST | `/services/{id}/domains` | `{ "hostname": "app.example.com" }` | |
| GET | `/domains/{id}/dns` | | TXT + CNAME/A records to create |
| POST | `/domains/{id}/check` | | live TXT/CNAME/A/AAAA lookup and diagnostics |
| POST | `/domains/{id}/verify` | | checks `_dp-verify.<host>` TXT |
| DELETE | `/domains/{id}` | | |

To attach a real domain:

1. `POST /services/{id}/domains` with your hostname.
2. Create the TXT record from `GET /domains/{id}/dns` or `/domains/{id}/check`.
3. For a subdomain, point a CNAME at `DP_APPS_DOMAIN`. For an apex/root domain, point an A
   record at `DP_INGRESS_IP`; CNAMEs are not valid at the zone apex.
4. `POST /domains/{id}/check` until ownership and routing are both ready.
5. `POST /domains/{id}/verify`.
6. Redeploy the service so Traefik publishes the hostname. Unverified custom hostnames are not routed.
7. Terminate TLS in front (see `docs/adr/0001-scope.md`) — plain HTTP works today.

`/domains/{id}/check` returns `status` (`platform`, `pending_verification`, `pending_dns`,
or `active`), the expected `records`, the values currently observed in DNS, and a list of
`issues`. DNS verification uses the API container's resolver; propagation delays are normal.
Ternzer is not an authoritative DNS host — your existing provider remains the source of truth.

## Observability

| Method | Path | Notes |
|---|---|---|
| GET | `/events?limit=50` | audit trail for the active team, newest first |
| GET | `/events/summary` | team counts of projects/services/deployments/active |
| GET | `/config` | apps domain, grace period, restart budget, worker flag |
| GET | `/actuator/health` | liveness/readiness (unauthenticated) |
| GET | `/actuator/metrics` | Micrometer metrics; requires a session or API token (loopback-only in the local stack) |
