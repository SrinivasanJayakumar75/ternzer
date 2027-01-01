import { Link } from 'react-router-dom';
import { useAuth } from '../App';
import { ConsoleLink } from '../components/ConsoleLink';
import { CustomPlanCard } from '../components/CustomPlanCard';
import { Icon } from '../components/Icon';
import { MarketingFooter, MarketingNav } from '../components/MarketingChrome';
import { billedNote, OUTSIDE_INDIA_NOTE, priceLabel } from '../currency';
import '../marketing.css';

const HOBBY_FEATURES = [
  '10 projects and 7 services',
  '7 GB monthly bandwidth',
  'Unlimited custom domains with DNS checks',
  'Push-to-deploy on every commit',
  'Zero-downtime releases and rollbacks',
  'Live logs and health checks',
];

const PRO_FEATURES = [
  '100 projects and 30 services',
  '25 GB monthly bandwidth',
  'Unlimited custom domains with DNS checks',
  'Push-to-deploy on every commit',
  'Zero-downtime releases and rollbacks',
  'Live logs, health checks, and metrics',
  'Team members, roles, and API tokens',
  'Metrics, charts, and alert rules',
];

export default function Landing() {
  const { me } = useAuth();
  const active = me?.teams.find((t) => t.team.id === me.activeTeamId)?.team;
  const isPaid = active?.plan === 'hobby' || active?.plan === 'pro';
  const primaryTo = me ? '/billing' : '/register?plan=hobby';
  const primaryLabel = me ? (isPaid ? 'Manage billing' : 'Subscribe') : 'Start 7-day free trial';

  return (
    <div className="mk-page">
      <MarketingNav />

      <main>
        <section className="mk-hero mk-hero-mono">
          <div className="mk-hero-grid" aria-hidden="true" />
          <div className="mk-hero-vignette" aria-hidden="true" />
          <div className="mk-hero-inner mk-hero-centered">
            <span className="mk-eyebrow mk-eyebrow-mono">
              <span className="mk-eyebrow-dot" />
              Managed deployment platform
            </span>
            <h1>
              Deploy <em>anything.</em>
              <span>Keep it simple.</span>
            </h1>
            <p className="mk-hero-sub">
              Ternzer is the deployment platform for apps, databases, and background workers.
              Push code, get a live URL, and manage the whole stack from one calm console.
            </p>
            <div className="mk-hero-actions">
              <ConsoleLink className="mk-btn mk-btn-primary mk-btn-lg" to={primaryTo}>
                {me ? primaryLabel : 'Start free trial'}
              </ConsoleLink>
              {me ? (
                <ConsoleLink className="mk-btn mk-btn-secondary mk-btn-lg" to="/app">
                  Open dashboard
                </ConsoleLink>
              ) : (
                <a className="mk-btn mk-btn-secondary mk-btn-lg" href="#how">
                  See how it works
                </a>
              )}
            </div>
            <div className="mk-hero-proof">
              <span>7 days free</span>
              <span>Cancel anytime</span>
              <span>Private services</span>
            </div>

            <div className="mk-hero-board" aria-hidden="true">
              <div className="mk-hero-board-head">
                <span className="mk-hero-board-dots">
                  <i />
                  <i />
                  <i />
                </span>
                <span className="mk-hero-board-title">ternzer / production</span>
                <span className="mk-hero-board-status">
                  <i /> healthy
                </span>
              </div>
              <div className="mk-hero-board-body">
                <div className="mk-hero-log">
                  <span>01</span>
                  <code>git push origin main</code>
                  <em>main@8c045fd</em>
                </div>
                <div className="mk-hero-log">
                  <span>02</span>
                  <code>build --cache-from storefront</code>
                  <em>21s</em>
                </div>
                <div className="mk-hero-log">
                  <span>03</span>
                  <code>health-check /storefront</code>
                  <em>200 OK</em>
                </div>
                <div className="mk-hero-log">
                  <span>04</span>
                  <code>traffic switch production</code>
                  <em>0 downtime</em>
                </div>
              </div>
              <div className="mk-hero-board-foot">
                <span>
                  RELEASE <b>v42</b>
                </span>
                <span>
                  UPTIME <b>99.99%</b>
                </span>
                <span>
                  STATUS <b>LIVE</b>
                </span>
              </div>
            </div>
          </div>
        </section>

        <section className="mk-logos" aria-label="Deploy anything">
          <span className="mk-logos-label">Deploy what you build</span>
          <div className="mk-logo-row">
            <span className="mk-logo-pill">Frontend frameworks</span>
            <span className="mk-logo-pill">Backend frameworks</span>
            <span className="mk-logo-pill">Databases</span>
            <span className="mk-logo-pill">Docker images</span>
            <span className="mk-logo-pill">AI apps</span>
            <span className="mk-logo-pill">And much more</span>
          </div>
        </section>

        <section className="mk-section" id="product">
          <div className="mk-section-head mk-section-head-center">
            <span className="mk-kicker">One calm control plane</span>
            <h2>Everything between commit and customer.</h2>
            <p>
              The primitives you expect from a modern deploy platform, without the cluster
              babysitting or mystery YAML.
            </p>
          </div>

          <div className="mk-bento">
            <article className="mk-card mk-card-wide mk-card-peach">
              <div className="mk-card-copy">
                <span className="mk-icon-tile">
                  <Icon name="rocket" size={19} />
                </span>
                <h3>Push. Build. Live.</h3>
                <p>
                  Pick a repo and branch. Every push builds an immutable image, checks health, and
                  swaps traffic with zero downtime.
                </p>
              </div>
              <div className="mk-pipeline">
                <div className="mk-pipeline-row">
                  <span className="mk-pipeline-node done">✓</span>
                  <div>
                    <b>main@8c045fd</b>
                    <span>webhook received</span>
                  </div>
                  <em>0s</em>
                </div>
                <div className="mk-pipeline-row">
                  <span className="mk-pipeline-node done">✓</span>
                  <div>
                    <b>Image built</b>
                    <span>cached layers</span>
                  </div>
                  <em>21s</em>
                </div>
                <div className="mk-pipeline-row">
                  <span className="mk-pipeline-node live" />
                  <div>
                    <b>Live in production</b>
                    <span>traffic switched</span>
                  </div>
                  <em>0 downtime</em>
                </div>
              </div>
            </article>

            <article className="mk-card mk-card-sage">
              <span className="mk-icon-tile">
                <Icon name="globe" size={19} />
              </span>
              <h3>Domains that just work</h3>
              <p>Generate the right records, verify ownership, and watch DNS propagation.</p>
              <div className="mk-dns-list">
                <div>
                  <span>CNAME</span>
                  <code>app.example.com</code>
                  <b>Verified</b>
                </div>
                <div>
                  <span>TXT</span>
                  <code>_dp-verify…</code>
                  <b>Verified</b>
                </div>
              </div>
            </article>

            <article className="mk-card">
              <span className="mk-icon-tile">
                <Icon name="arrowUp" size={19} />
              </span>
              <h3>Undo without panic</h3>
              <p>Every release is numbered. Go back to a healthy deploy in one click.</p>
              <div className="mk-release-list">
                <div>
                  <span className="mk-release-dot live" />
                  <b>v42</b>
                  <span>Live · main@8c045fd</span>
                </div>
                <div>
                  <span className="mk-release-dot" />
                  <b>v41</b>
                  <span>previous release</span>
                </div>
                <div>
                  <span className="mk-release-dot" />
                  <b>v40</b>
                  <span>previous release</span>
                </div>
              </div>
            </article>

            <article className="mk-card">
              <span className="mk-icon-tile">
                <Icon name="box" size={19} />
              </span>
              <h3>More than web apps</h3>
              <p>Run monorepos, background workers, and databases beside your app.</p>
              <div className="mk-chip-row">
                <span>Monorepo</span>
                <span>Workers</span>
                <span>Postgres</span>
                <span>Env vars</span>
                <span>Volumes</span>
                <span>SSL</span>
              </div>
            </article>

            <article className="mk-card mk-card-wide mk-card-dark">
              <div className="mk-card-copy">
                <span className="mk-icon-tile mk-icon-tile-light">
                  <Icon name="users" size={19} />
                </span>
                <h3>Workspace isolation, built in.</h3>
                <p>
                  Projects, services, environment variables, domains, API tokens, and audit events
                  are scoped to your workspace and enforced by the API. Invite the people who ship
                  with owner, admin, and member roles.
                </p>
              </div>
              <div className="mk-team-panel">
                <div className="mk-avatar-row">
                  <span>SK</span>
                  <span>AJ</span>
                  <span>MR</span>
                  <span className="mk-avatar-more">+2</span>
                </div>
                <div className="mk-team-meta">
                  <b>5 teammates</b>
                  <span>Owners, admins, and members</span>
                </div>
                <div className="mk-team-token">
                  <span className="mk-token-dot" />
                  API token · dp_live_•••7f2
                </div>
              </div>
            </article>
          </div>
        </section>

        <section className="mk-section mk-split-section" id="solutions">
          <div className="mk-split">
            <div className="mk-split-copy">
              <span className="mk-kicker">Quietly dependable</span>
              <h2>A deploy platform that feels calm.</h2>
              <p>
                Ternzer handles the runbook so your team can focus on the product. No cluster to
                babysit, no mystery YAML, no 2 a.m. surprises.
              </p>
              <ul className="mk-check-list">
                <li>Every release is health-checked before traffic moves.</li>
                <li>Automatic SSL, DNS verification, and domain routing.</li>
                <li>Logs, rollbacks, env vars, and usage in one place.</li>
                <li>Databases, workers, and private services get no public route.</li>
                <li>Production builds run in rootless BuildKit on a separate build network.</li>
              </ul>
              <ConsoleLink className="mk-text-link" to={me ? '/app' : '/register'}>
                {me ? 'Open your workspace' : 'Create your workspace'} <span>→</span>
              </ConsoleLink>
            </div>

            <div className="mk-split-visual" aria-hidden="true">
              <div className="mk-status-card">
                <div className="mk-status-head">
                  <div>
                    <b>Production</b>
                    <span>api · main</span>
                  </div>
                  <span className="mk-live">
                    <i /> Healthy
                  </span>
                </div>
                <div className="mk-status-grid">
                  <div>
                    <span>Uptime</span>
                    <b>99.99%</b>
                  </div>
                  <div>
                    <span>CPU</span>
                    <b>0.42 vCPU</b>
                  </div>
                  <div>
                    <span>Memory</span>
                    <b>684 MB</b>
                  </div>
                </div>
                <div className="mk-chart">
                  {[38, 58, 42, 66, 52, 76, 62, 88, 70, 94, 78, 86].map((height, index) => (
                    <span key={index} style={{ height: `${height}%` }} />
                  ))}
                </div>
                <div className="mk-status-foot">
                  <span>Last deployment 2 min ago</span>
                  <span className="mk-status-ok">All checks passing</span>
                </div>
              </div>
              <div className="mk-status-note">
                <span>★</span>
                <div>
                  <b>Boring in the best way.</b>
                  <p>That is the point.</p>
                </div>
              </div>
            </div>
          </div>
        </section>

        <section className="mk-section mk-quote-section">
          <div className="mk-quote">
            <div className="mk-quote-mark">“</div>
            <blockquote>
              Good infrastructure should feel quiet. The exciting part should be your product, not
              your deploy process.
            </blockquote>
            <div className="mk-quote-by">
              <span className="mk-quote-avatar">T</span>
              <div>
                <b>The Ternzer team</b>
                <span>Product principles</span>
              </div>
            </div>
          </div>
        </section>

        <section className="mk-section" id="how">
          <div className="mk-section-head mk-section-head-center">
            <span className="mk-kicker">Three friendly steps</span>
            <h2>From repo to live URL, without a runbook.</h2>
            <p>
              Create a workspace, connect a source, and let Ternzer handle the build, health check,
              route, and rollback.
            </p>
          </div>
          <div className="mk-steps">
            <div className="mk-step-card">
              <span className="mk-step-number">01</span>
              <h3>Create a project</h3>
              <p>Name it, pick an environment, and your workspace is ready instantly.</p>
            </div>
            <div className="mk-step-card">
              <span className="mk-step-number">02</span>
              <h3>Connect a source</h3>
              <p>Point at a Git repo, Docker image, or database. Ports and health checks auto-detect.</p>
            </div>
            <div className="mk-step-card">
              <span className="mk-step-number">03</span>
              <h3>Push to deploy</h3>
              <p>Every push ships with logs, a live URL, and a one-click rollback. No SSH required.</p>
            </div>
          </div>
        </section>

        <section className="mk-section mk-pricing-preview" id="pricing">
          <div className="mk-section-head mk-section-head-center">
            <span className="mk-kicker">Simple pricing</span>
            <h2>Start with a trial. Then pick a plan.</h2>
            <p>
              New workspaces get 7 days and up to 3 services with 1 GB bandwidth. After that, choose
              Hobby, Pro, or a custom plan with higher limits and invoice billing. Monthly and yearly
              billing are available.
            </p>
          </div>

          <div className="mk-pricing-grid mk-pricing-grid-three">
            <article className="mk-plan">
              <div className="mk-plan-head">
                <span className="mk-plan-name">Hobby</span>
                <span className="mk-plan-badge">Monthly</span>
              </div>
              <div className="mk-plan-price">
                {priceLabel('hobby')} <span>/ month</span>
              </div>
              <p>For side projects and small apps that still need real deploys.</p>
              <ul className="mk-plan-list">
                {HOBBY_FEATURES.map((feature) => (
                  <li key={feature}>{feature}</li>
                ))}
              </ul>
              <ConsoleLink
                className="mk-btn mk-btn-secondary mk-btn-block"
                to={me ? '/billing' : '/register?plan=hobby'}
              >
                {me ? 'Choose Hobby in billing' : 'Start 7-day free trial'}
              </ConsoleLink>
              <div className="mk-plan-note">{billedNote()}</div>
            </article>

            <article className="mk-plan mk-plan-pro">
              <div className="mk-plan-glow" />
              <div className="mk-plan-head">
                <span className="mk-plan-name">Pro</span>
                <span className="mk-plan-badge">Most popular</span>
              </div>
              <div className="mk-plan-price">
                {priceLabel('pro')} <span>/ month</span>
              </div>
              <p>For teams shipping production apps, databases, and services every day.</p>
              <ul className="mk-plan-list">
                {PRO_FEATURES.map((feature) => (
                  <li key={feature}>{feature}</li>
                ))}
              </ul>
              <ConsoleLink
                className="mk-btn mk-btn-primary mk-btn-block"
                to={me ? '/billing' : '/register?plan=pro'}
              >
                {isPaid ? 'Manage subscription' : 'Start 7-day free trial'}
              </ConsoleLink>
              <div className="mk-plan-note">{billedNote()}</div>
            </article>

            <CustomPlanCard />
          </div>
          <p className="mk-currency-note">{OUTSIDE_INDIA_NOTE}</p>
          <div className="mk-pricing-more">
            <Link to="/pricing">Compare every plan and limit <span>→</span></Link>
          </div>
        </section>

        <section className="mk-section" id="faq">
          <div className="mk-section-head mk-section-head-center">
            <span className="mk-kicker">Questions, answered</span>
            <h2>Before you ship.</h2>
          </div>
          <div className="mk-faq">
            <details open>
              <summary>What happens after the trial?</summary>
              <p>
                After 7 days, the trial services stop. Subscribe to Hobby at{' '}
                {priceLabel('hobby')}/month or {priceLabel('hobby', 'year')}/year, or Pro at{' '}
                {priceLabel('pro')}/month or {priceLabel('pro', 'year')}/year, billed through Polar.
                Subscriptions renew monthly or yearly and can be cancelled from the customer portal.
              </p>
            </details>
            <details>
              <summary>Can I bring my own domain?</summary>
              <p>
                Yes. Ternzer generates the CNAME or apex A record, verifies ownership with a TXT
                record, and checks propagation before routing traffic.
              </p>
            </details>
            <details>
              <summary>Does it support rollbacks and zero downtime?</summary>
              <p>
                Every deployment is immutable and numbered. Ternzer health-checks the new container
                before switching traffic, and keeps previous releases ready to roll back.
              </p>
            </details>
            <details>
              <summary>How does monthly bandwidth work?</summary>
              <p>
                Hobby includes 7 GB and Pro includes 25 GB of outbound bandwidth each calendar month
                (UTC), resetting on the 1st. Trial workspaces include 1 GB. If a workspace reaches its
                cap, services pause until the next monthly reset or a plan upgrade. There are no
                metered overage charges.
              </p>
            </details>
            <details>
              <summary>How is my workspace isolated?</summary>
              <p>
                Ternzer isolates workspaces at the application layer: projects, services,
                deployments, environment variables, domains, API tokens, and audit events are scoped
                to your team and enforced by the API. Databases, workers, and private services do not
                receive public routes and communicate over internal DNS. Production builds run in
                rootless BuildKit on a separate build network with CPU and memory limits. On the
                shared single-host runtime, customer containers still share the host Docker runtime;
                a separate runtime host is supported for deployments that require stronger
                infrastructure isolation.
              </p>
            </details>
            <details>
              <summary>Where can I read the privacy policy and terms?</summary>
              <p>
                They are published separately: <Link to="/privacy">Privacy Policy</Link> and{' '}
                <Link to="/terms">Terms of Service</Link>.
              </p>
            </details>
          </div>
        </section>

        <section className="mk-cta-section">
          <div className="mk-cta">
            <div className="mk-cta-dots" />
            <div>
              <span className="mk-kicker mk-kicker-dark">Ready when you are</span>
              <h2>Your next deploy is one push away.</h2>
              <p>Create a workspace, connect a repo, and watch it go live.</p>
            </div>
            <ConsoleLink className="mk-btn mk-btn-warm mk-btn-lg" to={primaryTo}>
              {me ? primaryLabel : 'Start free for 7 days'}
              <span aria-hidden="true">→</span>
            </ConsoleLink>
          </div>
        </section>
      </main>

      <MarketingFooter />
    </div>
  );
}
