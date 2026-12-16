import { FormEvent, useCallback, useEffect, useState } from 'react';
import { useAuth } from '../App';
import { AdminTeam, api, CustomPlanInfo, errMsg } from '../api';

type FormState = {
  name: string;
  priceMinor: string;
  currency: string;
  billingInterval: string;
  status: string;
  projectLimit: string;
  serviceLimit: string;
  teamCpuLimit: string;
  teamMemoryLimitMb: string;
  serviceCpuLimit: string;
  serviceMemoryLimitMb: string;
  domainLimit: string;
  contractStart: string;
  contractEnd: string;
  nextInvoiceAt: string;
  invoiceNote: string;
};

const DEFAULT_FORM: FormState = {
  name: 'Custom',
  priceMinor: '',
  currency: 'inr',
  billingInterval: 'month',
  status: 'active',
  projectLimit: '100',
  serviceLimit: '40',
  teamCpuLimit: '4',
  teamMemoryLimitMb: '8192',
  serviceCpuLimit: '2',
  serviceMemoryLimitMb: '4096',
  domainLimit: '20',
  contractStart: '',
  contractEnd: '',
  nextInvoiceAt: '',
  invoiceNote: '',
};

function pad(value: number) {
  return String(value).padStart(2, '0');
}

function toLocalDateTime(iso?: string | null) {
  if (!iso) return '';
  const d = new Date(iso);
  if (Number.isNaN(d.getTime())) return '';
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}T${pad(d.getHours())}:${pad(d.getMinutes())}`;
}

function fromView(view: CustomPlanInfo): FormState {
  return {
    name: view.name,
    priceMinor: String(view.priceMinor),
    currency: view.currency,
    billingInterval: view.billingInterval,
    status: view.status,
    projectLimit: String(view.projectLimit),
    serviceLimit: String(view.serviceLimit),
    teamCpuLimit: String(view.teamCpuLimit),
    teamMemoryLimitMb: String(view.teamMemoryLimitMb),
    serviceCpuLimit: String(view.serviceCpuLimit),
    serviceMemoryLimitMb: String(view.serviceMemoryLimitMb),
    domainLimit: String(view.domainLimit),
    contractStart: view.contractStart ?? '',
    contractEnd: view.contractEnd ?? '',
    nextInvoiceAt: toLocalDateTime(view.nextInvoiceAt),
    invoiceNote: view.invoiceNote ?? '',
  };
}

function toPayload(form: FormState): Record<string, unknown> {
  const num = (value: string) => (value.trim() === '' ? null : Number(value));
  return {
    name: form.name.trim(),
    priceMinor: num(form.priceMinor),
    currency: form.currency,
    billingInterval: form.billingInterval,
    status: form.status,
    projectLimit: num(form.projectLimit),
    serviceLimit: num(form.serviceLimit),
    teamCpuLimit: num(form.teamCpuLimit),
    teamMemoryLimitMb: num(form.teamMemoryLimitMb),
    serviceCpuLimit: num(form.serviceCpuLimit),
    serviceMemoryLimitMb: num(form.serviceMemoryLimitMb),
    domainLimit: num(form.domainLimit),
    contractStart: form.contractStart || null,
    contractEnd: form.contractEnd || null,
    nextInvoiceAt: form.nextInvoiceAt ? new Date(form.nextInvoiceAt).toISOString() : null,
    invoiceNote: form.invoiceNote.trim() || null,
  };
}

function when(value?: string | null) {
  if (!value) return '-';
  const d = new Date(value);
  if (Number.isNaN(d.getTime())) return value;
  return new Intl.DateTimeFormat(undefined, {
    day: 'numeric',
    month: 'short',
    year: 'numeric',
  }).format(d);
}

export default function Admin() {
  const { platformAdmin } = useAuth();
  const [teams, setTeams] = useState<AdminTeam[]>([]);
  const [search, setSearch] = useState('');
  const [selected, setSelected] = useState<AdminTeam | null>(null);
  const [hasCustom, setHasCustom] = useState(false);
  const [form, setForm] = useState<FormState>(DEFAULT_FORM);
  const [loading, setLoading] = useState(true);
  const [busy, setBusy] = useState<string | null>(null);
  const [error, setError] = useState('');
  const [notice, setNotice] = useState('');

  const loadTeams = useCallback(async (query = '') => {
    setLoading(true);
    setError('');
    try {
      setTeams(await api.adminTeams(query.trim()));
    } catch (e) {
      setError(errMsg(e));
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    if (platformAdmin) void loadTeams();
  }, [platformAdmin, loadTeams]);

  async function selectTeam(team: AdminTeam) {
    setSelected(team);
    setError('');
    setNotice('');
    setBusy('load');
    try {
      const view = await api.adminCustomPlan(team.id);
      setForm(fromView(view));
      setHasCustom(true);
    } catch (e) {
      const message = errMsg(e);
      if (message.toLowerCase().includes('not found')) {
        setForm(DEFAULT_FORM);
        setHasCustom(false);
      } else {
        setError(message);
      }
    } finally {
      setBusy(null);
    }
  }

  async function save(e: FormEvent) {
    e.preventDefault();
    if (!selected) return;
    setBusy('save');
    setError('');
    setNotice('');
    try {
      const view = await api.adminSetCustomPlan(selected.id, toPayload(form));
      setForm(fromView(view));
      setHasCustom(true);
      setSelected((current) =>
        current ? { ...current, plan: 'custom', customPlanName: view.name, suspended: false } : current,
      );
      setNotice('Custom plan saved.');
      await loadTeams(search);
    } catch (err) {
      setError(errMsg(err));
    } finally {
      setBusy(null);
    }
  }

  async function suspend() {
    if (!selected) return;
    if (!window.confirm(`Suspend ${selected.name}? Services will be stopped until resumed.`)) return;
    setBusy('suspend');
    setError('');
    setNotice('');
    try {
      await api.adminSuspendCustomPlan(selected.id);
      setSelected((current) => (current ? { ...current, suspended: true } : current));
      setNotice('Workspace suspended.');
      await loadTeams(search);
    } catch (err) {
      setError(errMsg(err));
    } finally {
      setBusy(null);
    }
  }

  async function resume() {
    if (!selected) return;
    setBusy('resume');
    setError('');
    setNotice('');
    try {
      await api.adminResumeCustomPlan(selected.id);
      setSelected((current) => (current ? { ...current, suspended: false } : current));
      setNotice('Workspace resumed.');
      await loadTeams(search);
    } catch (err) {
      setError(errMsg(err));
    } finally {
      setBusy(null);
    }
  }

  async function remove() {
    if (!selected) return;
    if (!window.confirm(`Remove the custom plan for ${selected.name}? The workspace returns to Free.`)) return;
    setBusy('remove');
    setError('');
    setNotice('');
    try {
      await api.adminRemoveCustomPlan(selected.id);
      setHasCustom(false);
      setSelected((current) => (current ? { ...current, plan: 'free', customPlanName: null } : current));
      setForm(DEFAULT_FORM);
      setNotice('Custom plan removed; workspace is on Free.');
      await loadTeams(search);
    } catch (err) {
      setError(errMsg(err));
    } finally {
      setBusy(null);
    }
  }

  function update<K extends keyof FormState>(key: K, value: FormState[K]) {
    setForm((current) => ({ ...current, [key]: value }));
  }

  if (!platformAdmin) {
    return (
      <div className="page">
        <div className="page-head">
          <div>
            <h1 className="page-title">Platform admin</h1>
            <div className="page-sub">This page is restricted to platform operators.</div>
          </div>
        </div>
        <div className="card card-pad">
          <div className="card-title" style={{ marginBottom: 6 }}>
            Platform admin access required
          </div>
          <div className="note">
            Ask the instance owner to add your account email to{' '}
            <span className="mono">DP_PLATFORM_ADMIN_EMAILS</span> and redeploy the API.
          </div>
        </div>
      </div>
    );
  }

  return (
    <div className="page">
      <div className="page-head">
        <div>
          <h1 className="page-title">Platform admin</h1>
          <div className="page-sub">
            Manage negotiated custom invoice plans across all workspaces. Every change is written to
            the workspace audit log.
          </div>
        </div>
        <div className="page-actions">
          <button className="btn" disabled={loading} onClick={() => void loadTeams(search)}>
            Refresh
          </button>
        </div>
      </div>

      {error && <div className="alert alert-error">{error}</div>}
      {notice && <div className="alert alert-ok">{notice}</div>}

      <div className="card card-pad" style={{ marginBottom: 16 }}>
        <form
          className="row"
          style={{ gap: 8, flexWrap: 'wrap' }}
          onSubmit={(e) => {
            e.preventDefault();
            void loadTeams(search);
          }}
        >
          <input
            className="input"
            style={{ maxWidth: 360, flex: '1 1 220px' }}
            placeholder="Search workspace, owner email, or team id"
            value={search}
            onChange={(e) => setSearch(e.target.value)}
          />
          <button className="btn btn-primary" type="submit" disabled={loading}>
            {loading ? 'Searching...' : 'Search'}
          </button>
        </form>
      </div>

      <div className="table-wrap" style={{ marginBottom: 18 }}>
        <table className="table">
          <thead>
            <tr>
              <th>Workspace</th>
              <th>Team ID</th>
              <th>Plan</th>
              <th>Owners</th>
              <th>Custom plan</th>
              <th>Status</th>
              <th className="right" />
            </tr>
          </thead>
          <tbody>
            {teams.map((team) => (
              <tr key={team.id} className={selected?.id === team.id ? 'selected' : undefined}>
                <td>
                  <b>{team.name}</b>
                  <div className="note">Created {when(team.createdAt)}</div>
                </td>
                <td className="mono dim" style={{ fontSize: 12 }}>
                  {team.id}
                </td>
                <td>{team.plan}</td>
                <td className="dim">{team.owners || '-'}</td>
                <td>{team.customPlanName || '-'}</td>
                <td>
                  <span className={`chip${team.suspended ? '' : ' chip-ok'}`}>
                    {team.suspended ? 'Suspended' : 'Active'}
                  </span>
                </td>
                <td className="right">
                  <button
                    className="btn btn-sm btn-ghost"
                    disabled={busy === 'load'}
                    onClick={() => void selectTeam(team)}
                  >
                    {selected?.id === team.id ? 'Selected' : 'Manage'}
                  </button>
                </td>
              </tr>
            ))}
            {!loading && teams.length === 0 && (
              <tr>
                <td colSpan={7} className="muted">
                  No workspaces found.
                </td>
              </tr>
            )}
            {loading && teams.length === 0 && (
              <tr>
                <td colSpan={7} className="muted">
                  Loading workspaces...
                </td>
              </tr>
            )}
          </tbody>
        </table>
      </div>

      {selected && (
        <div className="card card-pad">
          <div
            className="row"
            style={{
              justifyContent: 'space-between',
              alignItems: 'flex-start',
              flexWrap: 'wrap',
              gap: 12,
              marginBottom: 16,
            }}
          >
            <div>
              <div className="card-title">{selected.name}</div>
              <div className="note mono" style={{ fontSize: 12 }}>
                {selected.id}
              </div>
              <div className="note">
                Current plan: {selected.plan}
                {hasCustom ? ' / custom invoice plan' : ''}
                {selected.owners ? ` / owners: ${selected.owners}` : ''}
              </div>
            </div>
            {hasCustom && (
              <div className="row" style={{ gap: 8, flexWrap: 'wrap' }}>
                {selected.suspended ? (
                  <button
                    className="btn btn-primary"
                    disabled={busy !== null}
                    onClick={() => void resume()}
                  >
                    {busy === 'resume' ? 'Resuming...' : 'Resume workspace'}
                  </button>
                ) : (
                  <button className="btn" disabled={busy !== null} onClick={() => void suspend()}>
                    {busy === 'suspend' ? 'Suspending...' : 'Suspend workspace'}
                  </button>
                )}
                <button
                  className="btn"
                  style={{ color: 'var(--danger, #b42318)' }}
                  disabled={busy !== null}
                  onClick={() => void remove()}
                >
                  {busy === 'remove' ? 'Removing...' : 'Remove custom plan'}
                </button>
              </div>
            )}
          </div>

          <form onSubmit={save}>
            <div
              style={{
                display: 'grid',
                gridTemplateColumns: 'repeat(auto-fit, minmax(220px, 1fr))',
                gap: 14,
                marginBottom: 14,
              }}
            >
              <div className="field">
                <label>Plan name</label>
                <input
                  className="input"
                  required
                  maxLength={80}
                  placeholder="Growth"
                  value={form.name}
                  onChange={(e) => update('name', e.target.value)}
                />
              </div>
              <div className="field">
                <label>Price (minor units)</label>
                <input
                  className="input"
                  required
                  type="number"
                  min={0}
                  step={1}
                  placeholder="5000000"
                  value={form.priceMinor}
                  onChange={(e) => update('priceMinor', e.target.value)}
                />
                <div className="field-hint">Paise for INR, cents for USD. 5000000 = 50,000.00 INR.</div>
              </div>
              <div className="field">
                <label>Currency</label>
                <select
                  className="select"
                  value={form.currency}
                  onChange={(e) => update('currency', e.target.value)}
                >
                  <option value="inr">INR</option>
                  <option value="usd">USD</option>
                </select>
              </div>
              <div className="field">
                <label>Billing interval</label>
                <select
                  className="select"
                  value={form.billingInterval}
                  onChange={(e) => update('billingInterval', e.target.value)}
                >
                  <option value="month">Monthly</option>
                  <option value="year">Yearly</option>
                </select>
              </div>
              <div className="field">
                <label>Invoice status</label>
                <select
                  className="select"
                  value={form.status}
                  onChange={(e) => update('status', e.target.value)}
                >
                  <option value="active">Active</option>
                  <option value="past_due">Past due</option>
                  <option value="canceled">Canceled</option>
                </select>
              </div>
              <div className="field">
                <label>Projects limit</label>
                <input
                  className="input"
                  required
                  type="number"
                  min={1}
                  step={1}
                  value={form.projectLimit}
                  onChange={(e) => update('projectLimit', e.target.value)}
                />
              </div>
              <div className="field">
                <label>Services limit</label>
                <input
                  className="input"
                  required
                  type="number"
                  min={1}
                  step={1}
                  value={form.serviceLimit}
                  onChange={(e) => update('serviceLimit', e.target.value)}
                />
              </div>
              <div className="field">
                <label>Custom domains limit</label>
                <input
                  className="input"
                  required
                  type="number"
                  min={0}
                  step={1}
                  value={form.domainLimit}
                  onChange={(e) => update('domainLimit', e.target.value)}
                />
              </div>
              <div className="field">
                <label>Workspace CPU limit (vCPU)</label>
                <input
                  className="input"
                  required
                  type="number"
                  min={0.01}
                  step={0.01}
                  value={form.teamCpuLimit}
                  onChange={(e) => update('teamCpuLimit', e.target.value)}
                />
              </div>
              <div className="field">
                <label>Workspace RAM limit (MB)</label>
                <input
                  className="input"
                  required
                  type="number"
                  min={1}
                  step={1}
                  value={form.teamMemoryLimitMb}
                  onChange={(e) => update('teamMemoryLimitMb', e.target.value)}
                />
              </div>
              <div className="field">
                <label>Per-service CPU limit (vCPU)</label>
                <input
                  className="input"
                  required
                  type="number"
                  min={0.01}
                  step={0.01}
                  value={form.serviceCpuLimit}
                  onChange={(e) => update('serviceCpuLimit', e.target.value)}
                />
              </div>
              <div className="field">
                <label>Per-service RAM limit (MB)</label>
                <input
                  className="input"
                  required
                  type="number"
                  min={1}
                  step={1}
                  value={form.serviceMemoryLimitMb}
                  onChange={(e) => update('serviceMemoryLimitMb', e.target.value)}
                />
              </div>
              <div className="field">
                <label>Contract start</label>
                <input
                  className="input"
                  type="date"
                  value={form.contractStart}
                  onChange={(e) => update('contractStart', e.target.value)}
                />
              </div>
              <div className="field">
                <label>Contract end</label>
                <input
                  className="input"
                  type="date"
                  value={form.contractEnd}
                  onChange={(e) => update('contractEnd', e.target.value)}
                />
              </div>
              <div className="field">
                <label>Next invoice at</label>
                <input
                  className="input"
                  type="datetime-local"
                  value={form.nextInvoiceAt}
                  onChange={(e) => update('nextInvoiceAt', e.target.value)}
                />
              </div>
              <div className="field" style={{ gridColumn: '1 / -1' }}>
                <label>Invoice note</label>
                <textarea
                  className="input"
                  rows={2}
                  maxLength={1000}
                  placeholder="Invoice #001 / NET-15"
                  style={{ width: '100%', resize: 'vertical' }}
                  value={form.invoiceNote}
                  onChange={(e) => update('invoiceNote', e.target.value)}
                />
              </div>
            </div>

            <div className="row" style={{ gap: 10, alignItems: 'center', flexWrap: 'wrap' }}>
              <button className="btn btn-primary" type="submit" disabled={busy !== null}>
                {busy === 'save' ? 'Saving...' : hasCustom ? 'Update custom plan' : 'Assign custom plan'}
              </button>
              <span className="note">
                Saving assigns the workspace to the custom invoice plan and resumes it if it was
                suspended. Per-service limits cannot exceed workspace limits.
              </span>
            </div>
          </form>
        </div>
      )}
    </div>
  );
}
