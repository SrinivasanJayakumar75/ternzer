import { useState } from 'react';
import { Link } from 'react-router-dom';
import { useAuth } from '../App';
import { ConsoleLink } from '../components/ConsoleLink';
import { CustomPlanCard } from '../components/CustomPlanCard';
import { MarketingFooter, MarketingNav } from '../components/MarketingChrome';
import {
  BillingInterval,
  billedNote,
  intervalSuffix,
  OUTSIDE_INDIA_NOTE,
  priceLabel,
} from '../currency';
import '../marketing.css';

const FREE_FEATURES = [
  '3 projects and 3 services',
  '1 GB monthly bandwidth',
  '1 custom domain',
  'Push-to-deploy and live logs',
  'Health checks and rollbacks',
];

const HOBBY_FEATURES = [
  '10 projects and 7 services',
  '7 GB monthly bandwidth',
  '3 custom domains with DNS checks',
  'Push-to-deploy on every commit',
  'Zero-downtime releases and rollbacks',
  'Live logs and health checks',
];

const PRO_FEATURES = [
  '100 projects and 30 services',
  '25 GB monthly bandwidth',
  '20 custom domains with DNS checks',
  'Push-to-deploy on every commit',
  'Zero-downtime releases and rollbacks',
  'Live logs, health checks, and metrics',
  'Team members, roles, and API tokens',
  'Metrics, charts, and alert rules',
];

const COMPARE = [
  { label: 'Projects', free: '3', hobby: '10', pro: '100' },
  { label: 'Services', free: '3', hobby: '7', pro: '30' },
  { label: 'Bandwidth per month', free: '1 GB', hobby: '7 GB', pro: '25 GB' },
  { label: 'Custom domains', free: '1', hobby: '3', pro: '20' },
  { label: 'Workspace trial', free: '7 days / 3 services', hobby: '—', pro: '—' },
  { label: 'Hard caps, no overage bills', free: 'Yes', hobby: 'Yes', pro: 'Yes' },
];

const INCLUDED = [
  'GitHub deploys and private repos',
  'Docker image deploys',
  'Monorepo and root-directory builds',
  'Background workers',
  'Postgres and MySQL presets',
  'Private services and internal DNS',
  'Rootless BuildKit production builds',
  'Automatic SSL and custom domains',
  'Zero-downtime releases and rollbacks',
  'Build and runtime logs',
  'Health checks',
  'Environment variables',
  'Teams and scoped API tokens',
];

export default function Pricing() {
  const { me } = useAuth();
  const [interval, setSelectedInterval] = useState<BillingInterval>('month');
  const active = me?.teams.find((t) => t.team.id === me.activeTeamId)?.team;
  const isPaid = active?.plan === 'hobby' || active?.plan === 'pro';
  const paidCta = (plan: 'hobby' | 'pro') => {
    if (me) return isPaid ? 'Manage in billing' : 'Subscribe';
    return 'Start 7-day free trial';
  };

  return (
    <div className="mk-page">
      <MarketingNav />

      <main>
        <section className="mk-page-hero">
          <span className="mk-eyebrow">
            <span className="mk-eyebrow-dot" />
            Pricing
          </span>
          <h1>
            Simple pricing.
            <span>No surprises.</span>
          </h1>
          <p>
            Fixed monthly or yearly plans with clear resource caps. Start small, move up when you
            need more room, and cancel whenever you like.
          </p>
          <div className="mk-page-hero-actions">
            <ConsoleLink className="mk-btn mk-btn-primary mk-btn-lg" to={me ? '/app' : '/register'}>
              {me ? 'Open console' : 'Start for free'}
            </ConsoleLink>
            <a className="mk-btn mk-btn-secondary mk-btn-lg" href="#compare">
              Compare plans
            </a>
          </div>
          <div className="mk-price-note-row">
            <span>7-day trial with 3 services</span>
            <span>Monthly bandwidth included</span>
            <span>Hard caps, no overages</span>
          </div>
        </section>

        <section className="mk-section mk-pricing-page">
          <div className="mk-billing-toggle" role="group" aria-label="Billing interval">
            <button
              type="button"
              className={interval === 'month' ? 'is-active' : ''}
              onClick={() => setSelectedInterval('month')}
            >
              Monthly
            </button>
            <button
              type="button"
              className={interval === 'year' ? 'is-active' : ''}
              onClick={() => setSelectedInterval('year')}
            >
              Yearly
            </button>
          </div>
          <div className="mk-pricing-grid mk-pricing-grid-four">
            <article className="mk-plan mk-plan-free">
              <div className="mk-plan-head">
                <span className="mk-plan-name">Free</span>
                <span className="mk-plan-badge">Always free</span>
              </div>
              <div className="mk-plan-price">
                ₹0 <span>/ forever</span>
              </div>
              <p>For experiments and tiny projects that need a real home.</p>
              <ul className="mk-plan-list">
                {FREE_FEATURES.map((feature) => (
                  <li key={feature}>{feature}</li>
                ))}
              </ul>
              <ConsoleLink className="mk-btn mk-btn-secondary mk-btn-block" to={me ? '/app' : '/register'}>
                {me ? 'Go to console' : 'Start for free'}
              </ConsoleLink>
              <div className="mk-plan-note">No card required. Upgrade any time.</div>
            </article>

            <article className="mk-plan">
              <div className="mk-plan-head">
                <span className="mk-plan-name">Hobby</span>
                <span className="mk-plan-badge">
                  {interval === 'year' ? 'Yearly' : 'Monthly'}
                </span>
              </div>
              <div className="mk-plan-price">
                {priceLabel('hobby', interval)} <span>{intervalSuffix(interval)}</span>
              </div>
              <p>For side projects and small apps that still need real deploys.</p>
              <ul className="mk-plan-list">
                {HOBBY_FEATURES.map((feature) => (
                  <li key={feature}>{feature}</li>
                ))}
              </ul>
              <ConsoleLink
                className="mk-btn mk-btn-secondary mk-btn-block"
                to={me ? `/billing?interval=${interval}` : `/register?plan=hobby&interval=${interval}`}
              >
                {paidCta('hobby')}
              </ConsoleLink>
              <div className="mk-plan-note">{billedNote(interval)}</div>
            </article>

            <article className="mk-plan mk-plan-pro">
              <div className="mk-plan-glow" />
              <div className="mk-plan-head">
                <span className="mk-plan-name">Pro</span>
                <span className="mk-plan-badge">Most popular</span>
              </div>
              <div className="mk-plan-price">
                {priceLabel('pro', interval)} <span>{intervalSuffix(interval)}</span>
              </div>
              <p>For teams shipping production apps, databases, and services every day.</p>
              <ul className="mk-plan-list">
                {PRO_FEATURES.map((feature) => (
                  <li key={feature}>{feature}</li>
                ))}
              </ul>
              <ConsoleLink
                className="mk-btn mk-btn-primary mk-btn-block"
                to={me ? `/billing?interval=${interval}` : `/register?plan=pro&interval=${interval}`}
              >
                {paidCta('pro')}
              </ConsoleLink>
              <div className="mk-plan-note">{billedNote(interval)}</div>
            </article>

            <CustomPlanCard />
          </div>
          <p className="mk-currency-note">{OUTSIDE_INDIA_NOTE}</p>
        </section>

        <section className="mk-section mk-compare-section" id="compare">
          <div className="mk-section-head mk-section-head-center">
            <span className="mk-kicker">Side by side</span>
            <h2>Every plan, every limit.</h2>
            <p>
              These are hard caps, not soft warnings. Run up to your plan&apos;s services and monthly
              bandwidth allowance without surprise metered overage bills.
            </p>
          </div>

          <div className="mk-compare-wrap">
            <table className="mk-compare">
              <thead>
                <tr>
                  <th>Capacity</th>
                  <th>Free</th>
                  <th>Hobby</th>
                  <th className="is-pro">Pro</th>
                </tr>
              </thead>
              <tbody>
                {COMPARE.map((row) => (
                  <tr key={row.label}>
                    <td>{row.label}</td>
                    <td>{row.free}</td>
                    <td>{row.hobby}</td>
                    <td className="is-pro">{row.pro}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
          <div className="mk-pricing-more">
            <a href="mailto:monotron@monotron.in?subject=Ternzer%20Custom%20plan">
              Need more than Pro? Talk to us about a custom plan <span>→</span>
            </a>
          </div>
        </section>

        <section className="mk-section mk-included-section">
          <div className="mk-included">
            <div className="mk-included-copy">
              <span className="mk-kicker">Included everywhere</span>
              <h2>The whole platform, on every plan.</h2>
              <p>
                Plans change how much you can run, not what the product can do. Every workspace gets
                the same deploy engine, logs, SSL, and rollback tools.
              </p>
            </div>
            <div className="mk-included-grid">
              {INCLUDED.map((item) => (
                <span key={item}>
                  <i>✓</i>
                  {item}
                </span>
              ))}
            </div>
          </div>
        </section>

        <section className="mk-section mk-faq-section">
          <div className="mk-section-head mk-section-head-center">
            <span className="mk-kicker">Billing questions</span>
            <h2>Good to know.</h2>
          </div>
          <div className="mk-faq">
            <details open>
              <summary>How does the 7-day trial work?</summary>
              <p>
                New workspaces get a 7-day trial with up to 3 services and 1 GB of monthly bandwidth.
                When the trial ends, the services stop until you subscribe. Subscribing charges the
                selected plan immediately, then renews monthly or yearly depending on the interval
                you choose. There is no second trial.
              </p>
            </details>
            <details>
              <summary>What happens when I hit a plan limit?</summary>
              <p>
                Ternzer blocks the action that would exceed a project or service cap and shows the
                current usage. If monthly bandwidth runs out, services pause until the next monthly
                reset or a plan upgrade. There are no metered overage bills.
              </p>
            </details>
            <details>
              <summary>Can I change plans later?</summary>
              <p>
                Yes. If you already have a subscription, use the billing page to open the Polar portal
                and switch plans. Downgrades may require bringing usage under the smaller plan's caps
                first.
              </p>
            </details>
            <details>
              <summary>Do you charge per team member?</summary>
              <p>
                No. Pricing is based on the workspace plan and its resource caps, not on the number of
                teammates. Team roles and scoped API tokens are included.
              </p>
            </details>
            <details>
              <summary>Which payment methods are supported?</summary>
              <p>
                Payments, taxes, and invoices are handled by Polar. Available payment methods depend on
                your region and are shown during checkout.
              </p>
            </details>
            <details>
              <summary>Is there a free plan?</summary>
              <p>
                Yes. The Free plan is always available with 3 projects, 3 services, 1 GB monthly
                bandwidth, and 1 custom domain.
              </p>
            </details>
            <details>
              <summary>How does monthly bandwidth work?</summary>
              <p>
                Free and trial workspaces include 1 GB, Hobby includes 7 GB, and Pro includes 25 GB of
                outbound bandwidth per calendar month (UTC). Allowances reset on the 1st. When a
                workspace reaches its cap, services pause until the reset or a plan upgrade.
              </p>
            </details>
            <details>
              <summary>How is my workspace isolated?</summary>
              <p>
                Projects, services, environment variables, domains, API tokens, and audit events are
                scoped to your team and enforced by the API. Databases, workers, and private services
                get no public route and use internal DNS. Production builds run in rootless BuildKit
                on a separate build network. The shared single-host runtime still shares the host
                Docker runtime; a separate runtime host is supported for stronger infrastructure
                isolation.
              </p>
            </details>
          </div>
        </section>

        <section className="mk-cta-section">
          <div className="mk-cta">
            <div className="mk-cta-dots" />
            <div>
              <span className="mk-kicker mk-kicker-dark">Pick a plan, keep your evenings</span>
              <h2>Start with a trial. Grow when you need to.</h2>
              <p>
                New workspaces get 7 days and up to 3 services. Subscriptions are monthly or yearly.
              </p>
            </div>
            <ConsoleLink className="mk-btn mk-btn-warm mk-btn-lg" to={me ? '/billing' : '/register?plan=hobby'}>
              {me ? (isPaid ? 'Manage billing' : 'Subscribe') : 'Start free trial'}
              <span aria-hidden="true">→</span>
            </ConsoleLink>
          </div>
        </section>
      </main>

      <MarketingFooter />
    </div>
  );
}
