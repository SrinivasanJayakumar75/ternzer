import { FormEvent, useCallback, useEffect, useState } from 'react';
import { useAuth } from '../App';
import { AdminTeam, api, CustomPlanInfo, errMsg, RuntimeNodeView } from '../api';

type FormState = {
  name: string;
  priceMinor: string;
  currency: string;
  billingInterval: string;
  status: string;
  projectLimit: string;
  serviceLimit: string;
  bandwidthGb: string;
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
  serviceLimit: '30',
  bandwidthGb: '25',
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
    bandwidthGb: String(Number((view.bandwidthLimitBytes / (1024 * 1024 * 1024)).toFixed(2))),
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
    bandwidthLimitBytes:
      form.bandwidthGb.trim() === '' ? null : Math.round(Number(form.bandwidthGb) * 1024 * 1024 * 1024),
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

  const [nodes, setNodes] = useState<RuntimeNodeView[]>([]);
  const [nodeError, setNodeError] = useState('');
  const [nodeNotice, setNodeNotice] = useState('');
  const [nodeBusy, setNodeBusy] = useState<string | null>(null);
  const [nodeForm, setNodeForm] = useState({
    name: '',
    kind: 'DOCKER',
    kubeContext: '',
    dockerHost: '',
    tlsVerify: true,
    certPath: '',
    cpuCapacity: '14',
    memoryCapacityMb: '65536',
  });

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

  const loadNodes = useCallback(async () => {
    try {
      setNodes(await api.adminRuntimeNodes());
      setNodeError('');
    } catch (e) {
      setNodeError(errMsg(e));
    }
  }, []);

  useEffect(() => {
    if (platformAdmin) {
      void loadTeams();
      void loadNodes();
    }
  }, [platformAdmin, loadTeams, loadNodes]);

  async function createNode(e: FormEvent) {
    e.preventDefault();
    setNodeBusy('create');
    setNodeError('');
    setNodeNotice('');
    try {
      const created = await api.adminCreateRuntimeNode({
        name: nodeForm.name.trim(),
        kind: nodeForm.kind,
        kubeContext: nodeForm.kind === 'KUBERNETES' ? nodeForm.kubeContext.trim() || null : null,
        dockerHost: nodeForm.kind === 'DOCKER' ? nodeForm.dockerHost.trim() : null,
        tlsVerify: nodeForm.tlsVerify,
        certPath: nodeForm.kind === 'DOCKER' ? nodeForm.certPath.trim() || null : null,
        cpuCapacity: Number(nodeForm.cpuCapacity),
        memoryCapacityMb: Number(nodeForm.memoryCapacityMb),
        state: 'ONLINE',
      });
      setNodeNotice(`Runtime node '${created.node.name}' added.`);
      setNodeForm((current) => ({ ...current, name: '', dockerHost: '', kubeContext: '', certPath: '' }));
      await loadNodes();
    } catch (e) {
      setNodeError(errMsg(e));
    } finally {
      setNodeBusy(null);
    }
  }

  async function toggleNode(nodeView: RuntimeNodeView) {
    const nextState = nodeView.node.state === 'DRAINING' ? 'ONLINE' : 'DRAINING';
    setNodeBusy(`state-${nodeView.node.id}`);
    setNodeError('');
    setNodeNotice('');
    try {
      await api.adminUpdateRuntimeNode(nodeView.node.id, { state: nextState });
      setNodeNotice(
        nextState === 'DRAINING'
          ? `Node '${nodeView.node.name}' is draining; no new services will be placed on it.`
          : `Node '${nodeView.node.name}' is accepting new services.`,
      );
      await loadNodes();
    } catch (e) {
      setNodeError(errMsg(e));
    } finally {
      setNodeBusy(null);
    }
  }

  async function deleteNode(nodeView: RuntimeNodeView) {
    if (!window.confirm(`Delete runtime node '${nodeView.node.name}'?`)) return;
    setNodeBusy(`delete-${nodeView.node.id}`);
    setNodeError('');
    setNodeNotice('');
    try {
      await api.adminDeleteRuntimeNode(nodeView.node.id);
      setNodeNotice(`Runtime node '${nodeView.node.name}' deleted.`);
      await loadNodes();
    } catch (e) {
      setNodeError(errMsg(e));
    } finally {
      setNodeBusy(null);
    }
  }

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
    if (
      !window.confirm(
        `Remove the custom plan for ${selected.name}? Services will stop and the workspace will have no active plan until it subscribes.`,
      )
    )
      return;
    setBusy('remove');
    setError('');
    setNotice('');
    try {
      await api.adminRemoveCustomPlan(selected.id);
      setHasCustom(false);
      setSelected((current) => (current ? { ...current, plan: 'expired', customPlanName: null } : current));
      setForm(DEFAULT_FORM);
      setNotice('Custom plan removed; services stopped and workspace has no active plan.');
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
        <div
          className="row"
          style={{ justifyContent: 'space-between', alignItems: 'flex-start', gap: 12, marginBottom: 12 }}
        >
          <div>
            <div className="card-title">Runtime nodes</div>
            <div className="note">
              Capacity-aware placement for customer containers. Placement is sticky per service; drain a
              node to stop new placements without stopping existing services. The local node inherits the
              control-plane Docker environment.
            </div>
          </div>
          <button className="btn btn-sm" disabled={nodeBusy !== null} onClick={() => void loadNodes()}>
            Refresh nodes
          </button>
        </div>
        {nodeError && <div className="alert alert-error">{nodeError}</div>}
        {nodeNotice && <div className="alert alert-ok">{nodeNotice}</div>}
        <div className="table-wrap" style={{ marginBottom: 14 }}>
          <table className="table">
            <thead>
              <tr>
                <th>Node</th>
                <th>State</th>
                <th>Docker endpoint</th>
                <th>CPU</th>
                <th>Memory</th>
                <th>Last heartbeat</th>
                <th className="right" />
              </tr>
            </thead>
            <tbody>
              {nodes.map((view) => {
                const n = view.node;
                const usedServices = view.allocatedCpu > 0 || view.allocatedMemoryMb > 0;
                return (
                  <tr key={n.id}>
                    <td>
                      <b>{n.name}</b>
                      {view.defaultNode && <span className="chip chip-ok" style={{ marginLeft: 6 }}>default</span>}
                      {n.lastError && <div className="note">{n.lastError}</div>}
                    </td>
                    <td>
                      <span className={`chip${n.state === 'ONLINE' ? ' chip-ok' : ''}`}>{n.state}</span>
                    </td>
                    <td className="mono dim" style={{ fontSize: 12 }}>
                      <span className="chip">{n.kind || 'DOCKER'}</span>{' '}
                      {n.kind === 'KUBERNETES'
                        ? n.kubeContext || 'default kube context'
                        : n.dockerHost || 'inherited Docker environment'}
                      {n.kind !== 'KUBERNETES' && n.dockerHost && (
                        <div className="note">
                          TLS {n.tlsVerify ? 'verify' : 'off'}
                          {n.certPath ? ` · ${n.certPath}` : ''}
                        </div>
                      )}
                    </td>
                    <td>
                      {view.allocatedCpu.toFixed(2)} / {n.cpuCapacity} vCPU
                    </td>
                    <td>
                      {view.allocatedMemoryMb} / {n.memoryCapacityMb} MB
                    </td>
                    <td className="dim">{n.lastHeartbeatAt ? when(n.lastHeartbeatAt) : '-'}</td>
                    <td className="right">
                      <div className="row" style={{ gap: 6, justifyContent: 'flex-end' }}>
                        <button
                          className="btn btn-sm btn-ghost"
                          disabled={nodeBusy !== null}
                          onClick={() => void toggleNode(view)}
                        >
                          {n.state === 'DRAINING' ? 'Bring online' : 'Drain'}
                        </button>
                        {!view.defaultNode && (
                          <button
                            className="btn btn-sm btn-ghost"
                            disabled={nodeBusy !== null || usedServices}
                            title={usedServices ? 'Node still hosts services' : 'Delete node'}
                            onClick={() => void deleteNode(view)}
                          >
                            Delete
                          </button>
                        )}
                      </div>
                    </td>
                  </tr>
                );
              })}
              {nodes.length === 0 && (
                <tr>
                  <td colSpan={7} className="muted">
                    No runtime nodes registered.
                  </td>
                </tr>
              )}
            </tbody>
          </table>
        </div>
        <form onSubmit={createNode}>
          <div
            style={{
              display: 'grid',
              gridTemplateColumns: 'repeat(auto-fit, minmax(190px, 1fr))',
              gap: 12,
              marginBottom: 12,
            }}
          >
            <div className="field">
              <label>Node kind</label>
              <select
                className="select"
                value={nodeForm.kind}
                onChange={(e) => setNodeForm((c) => ({ ...c, kind: e.target.value }))}
              >
                <option value="DOCKER">DOCKER</option>
                <option value="KUBERNETES">KUBERNETES</option>
              </select>
            </div>
            <div className="field">
              <label>Node name</label>
              <input
                className="input"
                required
                maxLength={80}
                placeholder="runtime-2"
                value={nodeForm.name}
                onChange={(e) => setNodeForm((c) => ({ ...c, name: e.target.value }))}
              />
            </div>
            {nodeForm.kind === 'KUBERNETES' ? (
              <div className="field">
                <label>Kube context</label>
                <input
                  className="input"
                  placeholder="default (uses local kubeconfig)"
                  value={nodeForm.kubeContext}
                  onChange={(e) => setNodeForm((c) => ({ ...c, kubeContext: e.target.value }))}
                />
                <div className="field-hint">
                  Context from kubeconfig available to API and worker. Requires a registry and DP_REGISTRY_PUSH=true.
                </div>
              </div>
            ) : (
              <>
                <div className="field">
                  <label>Docker host</label>
                  <input
                    className="input"
                    required
                    placeholder="tcp://10.0.0.20:2376"
                    value={nodeForm.dockerHost}
                    onChange={(e) => setNodeForm((c) => ({ ...c, dockerHost: e.target.value }))}
                  />
                  <div className="field-hint">tcp://, ssh:// or unix:// endpoint reachable by API and worker.</div>
                </div>
                <div className="field">
                  <label>Certificate path</label>
                  <input
                    className="input"
                    placeholder="/certs/runtime-2"
                    value={nodeForm.certPath}
                    onChange={(e) => setNodeForm((c) => ({ ...c, certPath: e.target.value }))}
                  />
                </div>
              </>
            )}
            <div className="field">
              <label>CPU capacity (vCPU)</label>
              <input
                className="input"
                required
                type="number"
                min={0.1}
                step={0.1}
                value={nodeForm.cpuCapacity}
                onChange={(e) => setNodeForm((c) => ({ ...c, cpuCapacity: e.target.value }))}
              />
            </div>
            <div className="field">
              <label>Memory capacity (MB)</label>
              <input
                className="input"
                required
                type="number"
                min={128}
                step={128}
                value={nodeForm.memoryCapacityMb}
                onChange={(e) => setNodeForm((c) => ({ ...c, memoryCapacityMb: e.target.value }))}
              />
            </div>
            {nodeForm.kind === 'DOCKER' && (
              <div className="field">
                <label>TLS verification</label>
                <label className="row" style={{ gap: 8, alignItems: 'center', marginTop: 8 }}>
                  <input
                    type="checkbox"
                    checked={nodeForm.tlsVerify}
                    onChange={(e) => setNodeForm((c) => ({ ...c, tlsVerify: e.target.checked }))}
                  />
                  <span className="note">Verify Docker daemon certificate</span>
                </label>
              </div>
            )}
          </div>
          <button className="btn btn-primary" type="submit" disabled={nodeBusy !== null}>
            {nodeBusy === 'create' ? 'Adding node...' : 'Add runtime node'}
          </button>
        </form>
      </div>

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
                <label>Monthly bandwidth (GB)</label>
                <input
                  className="input"
                  required
                  type="number"
                  min={1}
                  max={10000}
                  step={0.01}
                  placeholder="25"
                  value={form.bandwidthGb}
                  onChange={(e) => update('bandwidthGb', e.target.value)}
                />
                <div className="field-hint">Outbound traffic per calendar month (UTC), e.g. 25 = 25 GB.</div>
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
                suspended. Plans differ by projects, services, monthly bandwidth, and domains.
              </span>
            </div>
          </form>
        </div>
      )}
    </div>
  );
}
