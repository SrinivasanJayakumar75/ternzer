# ADR 0001 — v1 scope and deviations from the original plan

Status: accepted (v1)

## Context

The plan called for jOOQ, Spring Modulith, a Next.js dashboard, a Go build agent,
a Go router, and the Traefik Docker provider. The goal for v1 was a working
`deploy → healthy → URL` loop that survives restarts and is honest to operate.

## Decisions

### Data access: `JdbcClient` instead of jOOQ

jOOQ's value is compile-time SQL checking via codegen against a live schema, which
adds a build-time database (or a checked-in generated source tree) to every CI run.
For ~10 tables of straightforward SQL, `JdbcClient` keeps the build hermetic and the
queries readable. Every statement is explicit and parameterised. Migrate to jOOQ
when the query surface grows or you want generated types.

### Packages instead of Spring Modulith

Modules are real (`projects`, `services`, `deployments`, `builds`, `runtime`,
`networking`, `common`) and dependencies point one way, but the Modulith verifier
adds ceremony without changing behaviour at this size. Add `spring-modulith-starter-jdbc`
and the `ApplicationModules` test when a second team joins.

### Dashboard: React SPA in `web/`, not static HTML, not Next.js

The first cut was a dependency-free static page served by the API. That was honest for a
deploy engine but not a product: there were no accounts, teams or real navigation. The
dashboard is now a React + TypeScript + Vite SPA built to static assets and served by nginx,
which also proxies `/api` (same origin, so the session cookie is first-party and EventSource
works without token juggling).

Next.js was rejected: the UI has no SSR/SEO requirement, and a Node server in the request
path is one more thing that can take the dashboard down. nginx serving immutable assets is
boring and fast.

### SaaS tenancy: one team per resource, enforced in one place

Every project carries a `team_id`; environments, services, deployments and domains reach it
through joins. `Tenancy` asserts ownership before controllers touch a resource and returns
**404** rather than 403 so ids from another tenant cannot be enumerated. List endpoints are
filtered by the active team. Team selection is an `X-Team-Id` header validated against
memberships; a personal API token is pinned to its own team.

### Auth: sessions for humans, hashed personal tokens for machines

- Passwords: PBKDF2-HMAC-SHA256 (210k iterations, random salt), implemented on the JDK so no
  dependency is added.
- Browser sessions: random 256-bit token in an HttpOnly, SameSite=Lax cookie; only its
  SHA-256 hash is stored; 30-day expiry.
- Personal API tokens: `dpt_…`, shown once, SHA-256 at rest, team-scoped, revocable.
- `DP_API_TOKEN` remains as a break-glass/bootstrap credential for the local CLI and smoke
  tests. It acts in the `default` team.

GitHub OAuth was added for login and repository selection: signed 10-minute state bound to
an HttpOnly cookie, encrypted user tokens, and a `repo` scope for private repository
listing/cloning. Enterprise SSO is still deliberately out of scope until a customer asks.
Invitations require the invitee to sign up first; email verification and broader identity
provider support remain follow-ups.

### Plans and quotas: built in, Polar billing

`teams.plan` plus server-side checks make the SaaS boundary real instead of decorative.
The launch catalogue is flat: Free (3 projects, 5 services, 0.5 vCPU / 1 GB), Hobby
(₹385/month, 10/10, 1 vCPU / 2 GB), and Pro (₹1,795/month, 100/40, 4 vCPU / 8 GB). New
workspaces get a one-time 7-day trial with 1 project, 2 services, 0.5 vCPU / 1 GB, and 1 domain.
When the trial ends, services stop until a paid subscription is active. Per-service caps prevent
one service from consuming the whole workspace, and workspace CPU/RAM is checked when services
are created or resized.
Polar is the merchant of record; verified subscription webhooks are the entitlement source.
Metered usage and overage invoices remain deferred until the platform has global admission
control and build/runtime isolation.

### TLS/ACME: enabled in production

The local stack keeps Traefik on `:80` for `*.localhost`. `docker-compose.prod.yml` adds a
`websecure` entrypoint on `:443`, an ACME TLS-ALPN resolver, an HTTP-to-HTTPS redirect, and
a certificate resolver on every generated route. `DP_COOKIE_SECURE=true` makes the session
cookie HTTPS-only. The dashboard itself is published through Traefik with Docker-provider
labels; customer apps still use the file provider.


### Router: Traefik **file provider**, not the Docker provider

Two reasons. First, the Docker provider could not talk to Docker Engine 29 on this
machine (`API returned a 400`), and a platform should not depend on router↔daemon
compatibility. Second, file-based routing is the better design: the worker publishes
one YAML document per deployment, so routing is versioned data written atomically
next to the app it describes. A side benefit: customer app routing never needs
`docker.sock`.

The production overlay opts into the Docker provider only for the console container,
so Traefik can discover the dashboard with labels. That read-only socket mount is
separate from the worker's build/runtime socket, which remains the larger risk.
`DockerRuntime` still labels customer containers with `traefik.*` for debugging; those
labels are informational because app routes come from files.

### Build agent: no separate Go binary

Builds shell out to `docker build` from the worker. A Go agent would shave startup
milliseconds the platform does not need yet, and it would duplicate log plumbing.

### Queue: Postgres polling with atomic claims, not an in-memory queue

The first implementation used an in-process queue, which silently broke the moment
the API and worker were different processes — a real bug caught by the smoke test.
`UPDATE … WHERE status='QUEUED'` gives exactly-one-worker semantics for free and
survives restarts. Replace with SQS/Redis when Postgres becomes the bottleneck.

### Secrets: AES-GCM at rest

Service environment variables are encrypted per value with AES-256-GCM (`enc:v1:`
prefix), using `DP_SECRET_KEY` from the environment. Existing plaintext values remain
readable and are encrypted on their next write. The key lives outside Postgres, so a
database dump alone does not expose customer variables. Rotation requires re-saving
values under the new key; a dedicated KMS/envelope-encryption flow is still future work.
Worker `webhook_secret` values are not yet in this envelope.

## Known gaps (in priority order)

1. **Build/runtime isolation.** Rootless BuildKit with CPU/memory/PID limits and no host
   Docker socket is included. For untrusted public signups, run BuildKit on a separate
   host and isolate the runtime Docker host from the control plane. The production example
   keeps signup closed until both hosts are separated.
2. **Replicas and autoscaling.** `replicas` is stored but the scheduler runs one
   container. Implement `n` instances per deployment, each on its own route entry, and
   health-gate them together before flipping traffic.
3. **Off-host backups and managed databases.** The production overlay writes daily
   `pg_dump` files with 14-day retention and ships a restore script, but copying them to
   object storage, encrypting them, and testing restores is operator work. Database
   templates/failover remain future work.
4. **Preview environments.** One environment per PR: clone the production service
   definitions, suffix hostnames, and use a separate database/schema.
5. **Multi-node and HA.** Make `Runtime` schedulable across hosts (labels, placement,
   drain), then move to ECS/Cloud Run/k8s via the same interface. One host is a single
   point of failure.
6. **Observability.** Health/readiness probes, Docker healthchecks, log rotation and
   audit events exist. Add external uptime checks, metrics scraping, alerting and
   centralized logs before a public launch.
7. **Account lifecycle.** Password reset over SMTP and GitHub OAuth are implemented.
   Email verification, enterprise SSO, email invitations and 2FA still need work; members
   must already have an account.
8. **RBAC depth.** Roles gate member management today; add per-environment permissions and
   deploy approvals when teams grow.
9. **API abuse controls.** Login/signup/reset are rate-limited in memory per API
   process. Add edge/rate-limit middleware and per-team API quotas for multi-instance
   deployments.

---

_Update (scale-ready code phase):_ multi-node scheduling with per-workspace Docker networks,
multi-replica services, Postgres-backed auth rate limits, worker-replica locks/concurrency,
batched metrics sampling, and email workspace invitations are now implemented. The remaining
gaps for a 10,000-customer public launch are tracked in `docs/scale-readiness.md`, primarily
managed Kubernetes migration, HA/off-host data services, isolated build infrastructure,
observability, and external operational/security gates.
