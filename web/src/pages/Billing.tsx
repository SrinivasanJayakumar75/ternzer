import { useCallback, useEffect, useState } from 'react';
import { Link, useLocation, useSearchParams } from 'react-router-dom';
import { useAuth } from '../App';
import { api, Billing as BillingType, Plan, errMsg, toast } from '../api';
import { Icon } from '../components/Icon';
import { formatBandwidth } from '../bandwidth';
import { BillingInterval, intervalSuffix, OUTSIDE_INDIA_NOTE } from '../currency';

type CustomInfo = NonNullable<BillingType['customPlan']>;

const CONTACT_EMAIL = 'monotron@monotron.in';

function money(amountMinor: number, currency: string) {
  try {
    const code = currency.toUpperCase();
    return new Intl.NumberFormat(code === 'INR' ? 'en-IN' : 'en-US', {
      style: 'currency',
      currency: code,
      maximumFractionDigits: code === 'INR' ? 0 : 2,
    }).format(amountMinor / 100);
  } catch {
    return `₹${Math.round(amountMinor / 100)}`;
  }
}

function when(value?: string | null) {
  if (!value) return null;
  return new Intl.DateTimeFormat(undefined, {
    day: 'numeric',
    month: 'short',
    year: 'numeric',
  }).format(new Date(value));
}

function statusLabel(status: string) {
  switch (status) {
    case 'active':
      return 'Active';
    case 'trialing':
      return 'Free trial';
    case 'past_due':
      return 'Payment past due';
    case 'paused':
      return 'Paused';
    case 'canceled':
    case 'revoked':
      return 'Canceled';
    default:
      return 'No subscription';
  }
}

function planBlurb(id: string) {
  switch (id) {
    case 'hobby':
      return 'For side projects, prototypes, and small apps that still need real deploys.';
    case 'pro':
      return 'For production teams shipping apps, databases, and services every day.';
    default:
      return 'Start small and upgrade when your workspace grows.';
  }
}

function planPrice(plan: Plan, interval: BillingInterval) {
  return interval === 'year' ? plan.yearlyPriceMinor : plan.priceMinor;
}

function planAvailable(plan: Plan, interval: BillingInterval) {
  return interval === 'year' ? plan.yearlyAvailable : plan.available;
}

function planLimits(plan: Plan) {
  return (
    <>
      <li>{plan.projectLimit} projects</li>
      <li>{plan.serviceLimit} services</li>
      <li>{formatBandwidth(plan.bandwidthLimitBytes)} bandwidth / month</li>
      <li>{plan.domainLimit} custom domains</li>
      <li>Auto deploy, logs, health checks, rollbacks</li>
    </>
  );
}

function customLimits(plan: CustomInfo) {
  return (
    <>
      <li>{plan.projectLimit} projects</li>
      <li>{plan.serviceLimit} services</li>
      <li>{formatBandwidth(plan.bandwidthLimitBytes)} bandwidth / month</li>
      <li>{plan.domainLimit} custom domains</li>
      <li>Auto deploy, logs, health checks, rollbacks</li>
    </>
  );
}

export default function Billing() {
  const { me, teamId } = useAuth();
  const [search] = useSearchParams();
  const location = useLocation();
  const checkoutError = (location.state as { checkoutError?: string } | null)?.checkoutError;
  const checkoutId = search.get('checkout_id');
  const [billing, setBilling] = useState<BillingType | null>(null);
  const [loaded, setLoaded] = useState(false);
  const [busy, setBusy] = useState<string | null>(null);
  const [error, setError] = useState('');
  const [selectedInterval, setSelectedInterval] = useState<BillingInterval>(
    search.get('interval') === 'year' ? 'year' : 'month',
  );

  const membership = me?.teams.find((t) => t.team.id === teamId);
  const canManage = membership?.role === 'OWNER' || membership?.role === 'ADMIN';

  const load = useCallback(async () => {
    if (!teamId) return;
    try {
      setBilling(await api.billing());
    } catch (e) {
      setError(errMsg(e));
    } finally {
      setLoaded(true);
    }
  }, [teamId]);

  useEffect(() => {
    void load();
  }, [load]);

  useEffect(() => {
    if (!checkoutId) return;
    const timer = window.setInterval(() => void load(), 5000);
    return () => window.clearInterval(timer);
  }, [checkoutId, load]);

  async function startTrial(plan: string, billingInterval: BillingInterval) {
    setError('');
    setBusy(`checkout:${plan}:${billingInterval}`);
    try {
      const { url } = await api.startCheckout(plan, billingInterval);
      window.location.assign(url);
    } catch (e) {
      setError(errMsg(e));
      setBusy(null);
    }
  }

  async function manage() {
    setError('');
    setBusy('portal');
    try {
      const { url } = await api.billingPortal();
      window.location.assign(url);
    } catch (e) {
      setError(errMsg(e));
      setBusy(null);
    }
  }

  async function refresh() {
    await load();
    toast('Billing refreshed');
  }

  if (!loaded) {
    return (
      <div className="page">
        <div className="skeleton" style={{ height: 34, width: 220 }} />
      </div>
    );
  }

  const custom = billing?.customPlan ?? null;
  const isCustom = !!custom;
  const current = billing?.plans.find((p) => p.id === billing.plan);
  const paidPlans = billing?.plans.filter((p) => p.priceMinor > 0) ?? [];
  const isPaid = billing?.plan === 'hobby' || billing?.plan === 'pro';
  const isTrial = !isCustom && billing?.plan === 'trial';
  const suspended = !!billing?.suspended;
  const blocked = !!billing?.bandwidthBlocked;
  const planName = custom?.name ?? billing?.planName ?? current?.name ?? 'No active plan';
  const expired = !isCustom && !isPaid && !isTrial && !suspended && !blocked;
  const trialEnd = when(billing?.accountTrialEndsAt);
  const periodEnd = when(billing?.currentPeriodEnd);
  const trialDays = billing?.trialDays ?? 7;
  const currency = custom?.currency ?? billing?.currency ?? 'inr';
  const billingInterval: BillingInterval = custom?.billingInterval ?? billing?.interval ?? 'month';
  const statusText = blocked
    ? 'Bandwidth limit reached'
    : suspended
      ? isCustom
        ? 'Suspended'
        : 'Subscription required'
      : isCustom
        ? statusLabel(custom!.status)
        : isTrial
          ? 'Free trial'
          : statusLabel(billing?.status ?? 'inactive');
  const chipOk = !blocked && !suspended && (isCustom ? custom!.status === 'active' : isPaid);
  const nextInvoice = when(custom?.nextInvoiceAt);
  const contractEnd = when(custom?.contractEnd);
  const contractStart = when(custom?.contractStart);

  return (
    <div className="page">
      <div className="page-head">
        <div>
          <h1 className="page-title">Billing</h1>
          <div className="page-sub">
            {membership?.team.name} / {planName} plan / fixed limits, no surprises
          </div>
        </div>
        <div className="page-actions">
          <button className="btn" onClick={() => void refresh()}>
            Refresh
          </button>
          {billing?.hasSubscription && canManage && !isCustom && (
            <button className="btn" disabled={busy !== null} onClick={() => void manage()}>
              {busy === 'portal' ? 'Opening...' : 'Manage billing'}
            </button>
          )}
        </div>
      </div>

      {checkoutId && !isCustom && (
        <div className="alert alert-ok" style={{ marginBottom: 14 }}>
          Checkout complete. Polar is confirming the payment - this page updates automatically
          when the subscription is active.
        </div>
      )}
      {error && <div className="alert alert-error">{error}</div>}
      {blocked && (
        <div className="alert alert-error" style={{ marginBottom: 14 }}>
          Monthly bandwidth limit reached. Services are paused until the next monthly reset or a plan
          upgrade. See <Link to="/team/usage">usage</Link> for the reset date.
        </div>
      )}
      {!error && checkoutError && !isCustom && <div className="alert alert-error">{checkoutError}</div>}

      {!billing?.configured && !isCustom && (
        <div className="alert alert-error">
          Billing is not configured on this instance yet. Add{' '}
          <span className="mono">DP_POLAR_ACCESS_TOKEN</span>,{' '}
          <span className="mono">DP_POLAR_PRODUCT_ID</span>,{' '}
          <span className="mono">DP_POLAR_HOBBY_PRODUCT_ID</span>, and{' '}
          <span className="mono">DP_POLAR_WEBHOOK_SECRET</span> to the API environment, then restart.
        </div>
      )}
      {!canManage && !isCustom && (
        <div className="alert" style={{ marginBottom: 14 }}>
          Only team owners and admins can start a subscription or open the billing portal.
        </div>
      )}

      <section className="billing-hero">
        <div className="billing-hero-main">
          <div className="billing-hero-top">
            <div className="plan-mark">T</div>
            <div>
              <div className="billing-eyebrow">Current subscription</div>
            </div>
            <span className={`chip${chipOk ? ' chip-ok' : ''}`}>{statusText}</span>
          </div>

          <h2 className="billing-plan-title">{planName} plan</h2>
          <p>
            {blocked
              ? 'This workspace has used its monthly bandwidth allowance. Services are paused until the monthly reset or a plan upgrade with more bandwidth.'
              : suspended
              ? isCustom
                ? 'This custom workspace is suspended. Contact billing to restore access and restart your services.'
                : 'Your trial has ended. Subscribe to restart your services and keep deploying.'
              : isCustom
                ? custom!.status === 'past_due'
                  ? 'Your custom plan invoice is past due. Contact billing to settle it; access continues until the workspace is suspended.'
                  : custom!.status === 'canceled'
                    ? 'This custom plan is marked canceled. Contact billing to renew or move to a self-serve plan.'
                    : 'Your workspace is on a custom invoice plan. Limits are enforced automatically across every project and service.'
                : isTrial
                  ? `Your 7-day trial is active with up to 3 services and 1 GB monthly bandwidth. It ends ${trialEnd ?? 'soon'}. Subscribe before then to keep your services online.`
                  : isPaid
                    ? `Your workspace is ${statusLabel(billing?.status ?? '').toLowerCase()}. Limits are enforced automatically across every project and service.`
                    : 'Your workspace has no active plan. Choose Hobby or Pro to resume deploying; your existing projects and data are preserved.'}
          </p>

          <div className="billing-hero-price">
            <b>
              {isCustom
                ? money(custom!.priceMinor, currency)
                : isPaid
                  ? money(billing?.priceMinor ?? 0, currency)
                  : suspended
                    ? 'Suspended'
                    : isTrial
                      ? 'Free trial'
                      : 'Choose a plan'}
            </b>
            <span>
              {isCustom
                ? intervalSuffix(billingInterval)
                : isPaid
                  ? intervalSuffix(billingInterval)
                  : suspended || expired
                    ? 'choose a plan to deploy'
                    : isTrial
                      ? '7 days'
                      : 'choose a plan'}
            </span>
          </div>

          <div className="billing-actions">
            {billing?.hasSubscription && !isCustom && (
              <button
                className="btn btn-primary"
                disabled={!canManage || busy !== null || !billing?.configured}
                onClick={() => void manage()}
              >
                {busy === 'portal' ? 'Opening portal...' : 'Manage in Polar'}
              </button>
            )}
            {isCustom && (
              <a
                className="btn btn-primary"
                href={`mailto:${CONTACT_EMAIL}?subject=Custom%20plan%20billing`}
              >
                Contact billing
              </a>
            )}
            {!isPaid && !isCustom && (
              <a className="btn" href="#plans">
                Explore plans
              </a>
            )}
            <Link className="btn" to="/team/usage">
              View usage
            </Link>
          </div>
        </div>

        <div className="billing-hero-side">
          <div className="billing-hero-side-title">Plan includes</div>
          <div className="billing-stat-row">
            <span>Projects</span>
            <b>{custom ? custom.projectLimit : current?.projectLimit ?? '-'}</b>
          </div>
          <div className="billing-stat-row">
            <span>Services</span>
            <b>{custom ? custom.serviceLimit : current?.serviceLimit ?? '-'}</b>
          </div>
          <div className="billing-stat-row">
            <span>Bandwidth</span>
            <b>
              {custom
                ? `${formatBandwidth(custom.bandwidthLimitBytes)} / month`
                : current
                  ? `${formatBandwidth(current.bandwidthLimitBytes)} / month`
                  : '-'}
            </b>
          </div>
          <div className="billing-stat-row">
            <span>Custom domains</span>
            <b>{custom ? custom.domainLimit : current?.domainLimit ?? '-'}</b>
          </div>
          {isCustom && nextInvoice && (
            <div className="billing-stat-row">
              <span>Next invoice</span>
              <b>{nextInvoice}</b>
            </div>
          )}
          {isCustom && contractEnd && (
            <div className="billing-stat-row">
              <span>Contract ends</span>
              <b>{contractEnd}</b>
            </div>
          )}
          {isCustom && !contractEnd && contractStart && (
            <div className="billing-stat-row">
              <span>Contract started</span>
              <b>{contractStart}</b>
            </div>
          )}
          {isCustom && custom?.invoiceNote && (
            <div className="billing-stat-row">
              <span>Invoice note</span>
              <b>{custom.invoiceNote}</b>
            </div>
          )}
          {!isCustom && (isTrial || suspended) && trialEnd && (
            <div className="billing-stat-row">
              <span>{suspended ? 'Trial ended' : 'Trial ends'}</span>
              <b>{trialEnd}</b>
            </div>
          )}
          {!isCustom && periodEnd && (
            <div className="billing-stat-row">
              <span>{billing?.cancelAtPeriodEnd ? 'Access ends' : 'Next payment'}</span>
              <b>{periodEnd}</b>
            </div>
          )}
          {!isCustom && isPaid && billing?.status === 'past_due' && (
            <div className="billing-stat-row">
              <span style={{ color: '#ffffff' }}>Payment failed</span>
              <b style={{ color: '#d0d0d0' }}>Update your card in Polar</b>
            </div>
          )}
          {!isCustom && billing?.cancelAtPeriodEnd && (
            <div className="billing-stat-row">
              <span>Cancellation</span>
              <b>Scheduled</b>
            </div>
          )}
        </div>
      </section>

      {isCustom && custom ? (
        <>
          <div className="section-head-row" id="plans">
            <div>
              <h2 className="section-title">Custom plan</h2>
              <p className="section-sub">
                Flat negotiated price with hard caps, billed by invoice. Usage is measured against
                the same limits as Hobby and Pro; it is not metered.
              </p>
            </div>
          </div>

          <div className="billing-plans">
            <div className="billing-plan-card featured current">
              <span className="billing-plan-flag">Current plan</span>
              <div className="billing-plan-card-head">
                <h3 className="billing-plan-name">{custom.name}</h3>
                <div className="billing-plan-price">
                  {money(custom.priceMinor, custom.currency)}
                  <span>{intervalSuffix(custom.billingInterval)}</span>
                </div>
              </div>
              <p className="billing-plan-desc">
                Custom workspace plan / {statusLabel(custom.status)}
              </p>
              <ul className="billing-feature-list">{customLimits(custom)}</ul>
              <a
                className="btn btn-block"
                href={`mailto:${CONTACT_EMAIL}?subject=Custom%20plan%20limits`}
              >
                Contact billing
              </a>
              <div className="billing-plan-note">
                Billed by invoice. Your price is fixed and does not change with usage.
              </div>
            </div>
          </div>

          <div className="billing-info-grid">
            <article className="billing-info-card">
              <div className="billing-info-icon">
                <Icon name="rocket" size={17} />
              </div>
              <h3>How custom billing works</h3>
              <p>
                Your custom plan is a fixed monthly or yearly invoice price with hard workspace
                limits. See the <Link to="/team/usage">usage page</Link> for current projects,
                services, and monthly bandwidth against your plan. Exceeding a service cap blocks
                new resources, and reaching the bandwidth cap pauses services until the next monthly
                reset or upgrade. There are no metered overage charges.
              </p>
            </article>
            <article className="billing-info-card">
              <div className="billing-info-icon">
                <Icon name="card" size={17} />
              </div>
              <h3>Invoices and changes</h3>
              <p>
                Invoices are handled directly by Ternzer. To change limits, billing interval, or
                contract details, contact{' '}
                <a href={`mailto:${CONTACT_EMAIL}`} style={{ color: 'var(--accent)' }}>
                  {CONTACT_EMAIL}
                </a>
                . If an invoice is overdue, the workspace may be suspended until it is settled.
              </p>
            </article>
          </div>

          <div className="billing-provider-note">
            Billing: direct invoice / custom terms / flat price with hard caps.
          </div>
        </>
      ) : (
        <>
          <div className="section-head-row" id="plans">
            <div>
              <h2 className="section-title">Choose your plan</h2>
              <p className="section-sub">
                Fixed monthly or yearly plans with hard resource caps. New workspaces get a{' '}
                {trialDays}-day trial with up to 3 services and 1 GB monthly bandwidth;
                subscriptions start billing immediately.
              </p>
            </div>
            <div className="billing-interval-toggle" role="group" aria-label="Billing interval">
              <button
                type="button"
                className={selectedInterval === 'month' ? 'is-active' : ''}
                onClick={() => setSelectedInterval('month')}
              >
                Monthly
              </button>
              <button
                type="button"
                className={selectedInterval === 'year' ? 'is-active' : ''}
                onClick={() => setSelectedInterval('year')}
              >
                Yearly
              </button>
            </div>
          </div>

          <div className="billing-plans">
            {paidPlans.map((plan) => {
              const isCurrent = plan.id === billing?.plan && selectedInterval === billingInterval;
              const loading = busy === `checkout:${plan.id}:${selectedInterval}`;
              const featured = plan.id === 'pro';
              const available = planAvailable(plan, selectedInterval);
              const price = planPrice(plan, selectedInterval);
              const flag = isCurrent
                ? 'Current plan'
                : featured
                  ? 'Most popular'
                  : selectedInterval === 'year'
                    ? 'Yearly plan'
                    : 'Monthly plan';
              return (
                <div
                  className={`billing-plan-card${featured ? ' featured' : ''}${isCurrent ? ' current' : ''}`}
                  key={plan.id}
                >
                  <span className="billing-plan-flag">{flag}</span>
                  <div className="billing-plan-card-head">
                    <h3 className="billing-plan-name">{plan.name}</h3>
                    <div className="billing-plan-price">
                      {money(price, currency)}
                      <span>{intervalSuffix(selectedInterval)}</span>
                    </div>
                  </div>
                  <p className="billing-plan-desc">{planBlurb(plan.id)}</p>
                  <ul className="billing-feature-list">{planLimits(plan)}</ul>
                  {isCurrent ? (
                    <button className="btn btn-block" disabled>
                      Current plan
                    </button>
                  ) : billing?.hasSubscription ? (
                    <button
                      className="btn btn-block"
                      disabled={!canManage || busy !== null || !billing?.configured}
                      onClick={() => void manage()}
                    >
                      {plan.id === billing?.plan
                        ? 'Switch interval in Polar'
                        : 'Change in Polar'}
                    </button>
                  ) : (
                    <button
                      className={`btn btn-block${featured ? '' : ' btn-primary'}`}
                      disabled={!canManage || busy !== null || !available}
                      onClick={() => void startTrial(plan.id, selectedInterval)}
                    >
                      {loading
                        ? 'Opening checkout...'
                        : available
                          ? 'Subscribe'
                          : 'Not configured'}
                    </button>
                  )}
                  <div className="billing-plan-note">
                    {isCurrent
                      ? `This plan is active for your workspace, billed ${selectedInterval === 'year' ? 'yearly' : 'monthly'}.`
                      : `${money(price, currency)}${selectedInterval === 'year' ? '/year' : '/month'}, billed immediately. Cancel anytime from the Polar portal.`}
                  </div>
                </div>
              );
            })}
          </div>

          <div className="note" style={{ marginTop: 14 }}>
            {OUTSIDE_INDIA_NOTE}
          </div>

          <div className="billing-info-grid">
            <article className="billing-info-card">
              <div className="billing-info-icon">
                <Icon name="rocket" size={17} />
              </div>
              <h3>How the trial works</h3>
              <p>
                New workspaces get {trialDays} days with up to 3 services and 1 GB monthly
                bandwidth. When the trial ends, the services stop and the workspace waits for a
                subscription. Subscribing charges the
                selected plan and interval immediately, then renews at{' '}
                {paidPlans
                  .map(
                    (p) =>
                      `${p.name}: ${money(p.priceMinor, currency)}/month or ${money(p.yearlyPriceMinor, currency)}/year`,
                  )
                  .join('; ')}
                . You can update your card, switch plans, or cancel in the Polar portal at any time.
              </p>
            </article>
            <article className="billing-info-card">
              <div className="billing-info-icon">
                <Icon name="card" size={17} />
              </div>
              <h3>Payments and invoices</h3>
              <p>
                Payments, taxes, and invoices are handled securely by Polar. If a renewal payment
                fails, access continues for 3 days while Polar retries. After that, services stop
                until the payment is fixed. View current limits on the{' '}
                <Link to="/team/usage">usage page</Link> at any time.
              </p>
            </article>
          </div>

          <div className="billing-provider-note">
            Billing provider: <b>Polar</b> / INR in India, USD outside India / cancel anytime from the
            customer portal.
          </div>
        </>
      )}
    </div>
  );
}
