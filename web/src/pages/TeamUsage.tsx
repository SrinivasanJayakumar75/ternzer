import { useCallback, useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import { useAuth } from '../App';
import { api, errMsg, toast, Usage } from '../api';
import { formatBandwidth } from '../bandwidth';
import { priceLabel } from '../currency';

function pct(used: number, limit: number) {
  if (!limit) return 0;
  return Math.min(100, Math.round((used / limit) * 100));
}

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
    case 'past_due':
      return 'Payment past due';
    case 'canceled':
      return 'Canceled';
    default:
      return status;
  }
}

export default function TeamUsage() {
  const { teamId, me } = useAuth();
  const [usage, setUsage] = useState<Usage | null>(null);
  const [loaded, setLoaded] = useState(false);

  const load = useCallback(async () => {
    if (!teamId) return;
    try {
      setUsage(await api.usage(teamId));
    } catch (e) {
      toast(errMsg(e), 'error');
    } finally {
      setLoaded(true);
    }
  }, [teamId]);

  useEffect(() => {
    void load();
  }, [load]);

  const team = me?.teams.find((t) => t.team.id === teamId)?.team;

  if (!loaded) {
    return (
      <div className="page">
        <div className="skeleton" style={{ height: 34, width: 220 }} />
      </div>
    );
  }

  const custom = usage?.customPlan ?? null;
  const projectPct = pct(usage?.projects ?? 0, usage?.projectLimit ?? 0);
  const servicePct = pct(usage?.services ?? 0, usage?.serviceLimit ?? 0);
  const bandwidthPct = pct(usage?.bandwidthUsedBytes ?? 0, usage?.bandwidthLimitBytes ?? 0);
  const nextInvoice = when(custom?.nextInvoiceAt);
  const contractEnd = when(custom?.contractEnd);
  const resetAt = when(usage?.bandwidthResetAt);
  const remaining = Math.max(0, (usage?.bandwidthLimitBytes ?? 0) - (usage?.bandwidthUsedBytes ?? 0));
  const exhausted =
    !!usage && usage.bandwidthLimitBytes > 0 && usage.bandwidthUsedBytes >= usage.bandwidthLimitBytes;

  return (
    <div className="page">
      <div className="page-head">
        <div>
          <h1 className="page-title">Usage</h1>
          <div className="page-sub">
            {team?.name} / {usage?.planName ?? 'No active plan'}
          </div>
        </div>
        <div className="page-actions">
          <button className="btn" onClick={() => void load()}>
            Refresh
          </button>
        </div>
      </div>

      {(usage?.bandwidthBlocked || exhausted) && (
        <div className="alert alert-error">
          Monthly bandwidth limit reached. Services are paused until {resetAt ?? 'the next monthly reset'}{' '}
          or until the workspace is upgraded to a plan with more bandwidth.
        </div>
      )}

      {usage?.plan === 'custom' && custom && (
        <div className="card card-pad" style={{ marginBottom: 18 }}>
          <div className="row" style={{ justifyContent: 'space-between', marginBottom: 8 }}>
            <span className="card-title">Custom plan billing</span>
            <span className={`chip${custom.status === 'active' ? ' chip-ok' : ''}`}>
              {statusLabel(custom.status)}
            </span>
          </div>
          <div className="row" style={{ alignItems: 'baseline', gap: 8, marginBottom: 8 }}>
            <b style={{ fontSize: 22 }}>{money(custom.priceMinor, custom.currency)}</b>
            <span className="note">
              {custom.billingInterval === 'year' ? '/ year' : '/ month'} / flat invoice price
            </span>
          </div>
          <div className="note" style={{ marginBottom: 6 }}>
            {custom.name} is billed at a fixed negotiated price. The usage below is measured against
            your custom hard limits and does not change your invoice. Exceeding a project or service
            limit blocks new resources; reaching the bandwidth cap pauses services until reset or
            upgrade.
          </div>
          {nextInvoice && (
            <div className="billing-stat-row">
              <span>Next invoice</span>
              <b>{nextInvoice}</b>
            </div>
          )}
          {contractEnd && (
            <div className="billing-stat-row">
              <span>Contract ends</span>
              <b>{contractEnd}</b>
            </div>
          )}
          {custom.invoiceNote && (
            <div className="billing-stat-row">
              <span>Invoice note</span>
              <b>{custom.invoiceNote}</b>
            </div>
          )}
          <div className="note" style={{ marginTop: 10 }}>
            To change limits or contract details, contact{' '}
            <a href="mailto:monotron@monotron.in" style={{ color: 'var(--accent)' }}>
              monotron@monotron.in
            </a>
            .
          </div>
        </div>
      )}

      <div className="stat-grid" style={{ marginBottom: 18 }}>
        <div className="stat">
          <div className="n">{usage?.projects ?? 0}</div>
          <div className="l">projects</div>
        </div>
        <div className="stat">
          <div className="n">{usage?.services ?? 0}</div>
          <div className="l">services</div>
        </div>
        <div className="stat">
          <div className="n">{formatBandwidth(usage?.bandwidthUsedBytes ?? 0)}</div>
          <div className="l">bandwidth used</div>
        </div>
        <div className="stat">
          <div className="n">{formatBandwidth(remaining)}</div>
          <div className="l">bandwidth remaining</div>
        </div>
      </div>

      <div className="card card-pad" style={{ marginBottom: 12 }}>
        <div className="row" style={{ justifyContent: 'space-between', marginBottom: 8 }}>
          <span className="card-title">Projects</span>
          <span className="note mono">
            {usage?.projects}/{usage?.projectLimit}
          </span>
        </div>
        <div className={`progress${projectPct >= 80 ? ' warn' : ''}`}>
          <span style={{ width: `${projectPct}%` }} />
        </div>
      </div>

      <div className="card card-pad" style={{ marginBottom: 12 }}>
        <div className="row" style={{ justifyContent: 'space-between', marginBottom: 8 }}>
          <span className="card-title">Services</span>
          <span className="note mono">
            {usage?.services}/{usage?.serviceLimit}
          </span>
        </div>
        <div className={`progress${servicePct >= 80 ? ' warn' : ''}`}>
          <span style={{ width: `${servicePct}%` }} />
        </div>
      </div>

      <div className="card card-pad">
        <div className="row" style={{ justifyContent: 'space-between', marginBottom: 8 }}>
          <span className="card-title">Monthly bandwidth</span>
          <span className="note mono">
            {formatBandwidth(usage?.bandwidthUsedBytes ?? 0)}/{formatBandwidth(usage?.bandwidthLimitBytes ?? 0)}
          </span>
        </div>
        <div className={`progress${bandwidthPct >= 80 ? ' warn' : ''}`}>
          <span style={{ width: `${bandwidthPct}%` }} />
        </div>
        <div className="note" style={{ marginTop: 8 }}>
          Counts outbound traffic from your running services. Resets on {resetAt ?? 'the 1st of each month'} (UTC).
          There are no metered overage charges: if the allowance runs out, services pause until the
          next reset or a plan upgrade.
        </div>
      </div>

      <div className="note" style={{ marginTop: 16 }}>
        {usage?.plan === 'custom' ? (
          <>
            Limits are managed by Ternzer for your custom plan.{' '}
            <Link to="/billing" style={{ color: 'var(--accent)' }}>
              View custom billing
            </Link>{' '}
            for price and invoice details.
          </>
        ) : usage?.plan === 'expired' || usage?.plan === 'free' ? (
          <>
            Your workspace has no active plan, so services are paused.{' '}
            <Link to="/billing" style={{ color: 'var(--accent)' }}>
              Choose Hobby or Pro
            </Link>{' '}
            to resume deploying from {priceLabel('hobby')}/month.
          </>
        ) : (
          <>
            Need more room?{' '}
            <Link to="/billing" style={{ color: 'var(--accent)' }}>
              Compare Hobby and Pro
            </Link>{' '}
            in billing.
          </>
        )}
      </div>
    </div>
  );
}
