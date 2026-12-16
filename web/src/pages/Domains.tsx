import { FormEvent, useCallback, useEffect, useMemo, useState } from 'react';
import { Link, useSearchParams } from 'react-router-dom';
import {
  api,
  DnsCheck,
  DomainList,
  DomainTarget,
  DomainView,
  errMsg,
  toast,
} from '../api';
import { Icon } from '../components/Icon';

const STATUS_LABEL: Record<string, string> = {
  active: 'DNS active',
  pending_verification: 'Verify ownership',
  pending_dns: 'DNS pending',
  platform: 'Platform domain',
  verified: 'Verified',
  pending: 'Setup needed',
};

function certLabel(state: string) {
  switch (state.toUpperCase()) {
    case 'PENDING':
      return 'ownership pending';
    case 'ISSUING':
      return 'certificate issuing';
    case 'ACTIVE':
      return 'certificate active';
    default:
      return state.toLowerCase();
  }
}

function statusClass(status: string) {
  if (status === 'active' || status === 'verified') return 'chip chip-ok';
  if (status === 'pending_dns' || status === 'pending') return 'chip chip-warn';
  if (status === 'pending_verification') return 'chip chip-bad';
  return 'chip';
}

function rowStatus(domain: DomainView, check: DnsCheck | null, selectedId: string | null) {
  if (selectedId === domain.id && check) return check.status;
  if (!domain.custom) return 'platform';
  return domain.verifiedAt ? 'verified' : 'pending';
}

function ago(iso?: string | null) {
  if (!iso) return '—';
  const seconds = (Date.now() - new Date(iso).getTime()) / 1000;
  if (seconds < 60) return `${Math.max(0, Math.floor(seconds))}s ago`;
  if (seconds < 3600) return `${Math.floor(seconds / 60)}m ago`;
  if (seconds < 86400) return `${Math.floor(seconds / 3600)}h ago`;
  return `${Math.floor(seconds / 86400)}d ago`;
}

export default function Domains() {
  const [data, setData] = useState<DomainList | null>(null);
  const [error, setError] = useState('');
  const [hostname, setHostname] = useState('');
  const [target, setTarget] = useState('');
  const [busy, setBusy] = useState(false);
  const [selectedId, setSelectedId] = useState<string | null>(null);
  const [check, setCheck] = useState<DnsCheck | null>(null);
  const [checking, setChecking] = useState(false);
  const [checkTick, setCheckTick] = useState(0);
  const [params, setParams] = useSearchParams();
  const projectFilter = params.get('project') ?? '';

  const load = useCallback(async () => {
    try {
      setData(await api.domains());
      setError('');
    } catch (e) {
      setError(errMsg(e));
    }
  }, []);

  useEffect(() => {
    document.title = 'Domains · Ternzer';
    void load();
  }, [load]);

  const allowedTargets = useMemo(() => {
    if (!data) return [];
    return projectFilter ? data.targets.filter((t) => t.projectId === projectFilter) : data.targets;
  }, [data, projectFilter]);

  const domains = useMemo(() => {
    if (!data) return [];
    return projectFilter ? data.domains.filter((d) => d.projectId === projectFilter) : data.domains;
  }, [data, projectFilter]);

  useEffect(() => {
    if (!allowedTargets.some((t) => t.serviceId === target)) {
      setTarget(allowedTargets[0]?.serviceId ?? '');
    }
  }, [allowedTargets, target]);

  useEffect(() => {
    setSelectedId(null);
    setCheck(null);
  }, [projectFilter]);

  useEffect(() => {
    let cancelled = false;
    if (!selectedId) {
      setCheck(null);
      return;
    }
    setCheck(null);
    setChecking(true);
    api
      .checkDomain(selectedId)
      .then((result) => {
        if (!cancelled) setCheck(result);
      })
      .catch((e) => {
        if (!cancelled) {
          setCheck(null);
          toast(errMsg(e), 'error');
        }
      })
      .finally(() => {
        if (!cancelled) setChecking(false);
      });
    return () => {
      cancelled = true;
    };
  }, [selectedId, checkTick]);

  const selected = domains.find((d) => d.id === selectedId) ?? (data?.domains.find((d) => d.id === selectedId) ?? null);
  const projects = useMemo(() => {
    const seen = new Map<string, string>();
    for (const t of data?.targets ?? []) seen.set(t.projectId, t.projectName);
    return [...seen.entries()].map(([id, name]) => ({ id, name }));
  }, [data]);

  async function addDomain(e: FormEvent) {
    e.preventDefault();
    if (!target) {
      toast('Choose a service first', 'error');
      return;
    }
    setBusy(true);
    setError('');
    try {
      const created = await api.addDomain(target, hostname.trim());
      toast('Domain added — now create the DNS records');
      setHostname('');
      await load();
      setSelectedId(created.id);
    } catch (err) {
      toast(errMsg(err), 'error');
    } finally {
      setBusy(false);
    }
  }

  async function removeDomain(domain: DomainView) {
    if (!window.confirm(`Remove ${domain.hostname}? Traffic for this hostname will stop routing.`)) return;
    try {
      await api.removeDomain(domain.id);
      if (selectedId === domain.id) {
        setSelectedId(null);
        setCheck(null);
      }
      toast('Domain removed');
      await load();
    } catch (e) {
      toast(errMsg(e), 'error');
    }
  }

  async function verifyDomain(domain: DomainView) {
    try {
      await api.verifyDomain(domain.id);
      toast('Ownership verified — redeploy queued; certificate will be issued');
      await load();
      setCheckTick((v) => v + 1);
    } catch (e) {
      toast(errMsg(e), 'error');
    }
  }

  function copyText(text: string, what: string) {
    navigator.clipboard.writeText(text).then(
      () => toast(`${what} copied`),
      () => toast('Copy failed', 'error'),
    );
  }

  function targetLabel(t: DomainTarget) {
    return `${t.projectName} / ${t.environmentName} / ${t.serviceName}`;
  }

  return (
    <div className="page">
      <div className="page-head">
        <div>
          <h1 className="page-title">Domains</h1>
          <div className="page-sub">
            Attach custom hostnames, copy DNS records, and verify routing to your services.
          </div>
        </div>
        <div className="page-actions">
          {projects.length > 1 && (
            <select
              className="select"
              value={projectFilter}
              onChange={(e) => setParams(e.target.value ? { project: e.target.value } : {})}
              aria-label="Filter by project"
            >
              <option value="">All projects</option>
              {projects.map((p) => (
                <option key={p.id} value={p.id}>
                  {p.name}
                </option>
              ))}
            </select>
          )}
          <span className="chip">{domains.length} domain{domains.length === 1 ? '' : 's'}</span>
        </div>
      </div>

      {error && <div className="alert alert-error">{error}</div>}

      <div className="card card-pad domain-add">
        <div className="card-head" style={{ padding: 0, border: 0, marginBottom: 14 }}>
          <div>
            <div className="card-title">Add a custom domain</div>
            <div className="card-desc">
              We will generate a CNAME for subdomains or an A record for apex domains, plus a TXT
              record for ownership verification.
            </div>
          </div>
        </div>
        <form className="domain-form" onSubmit={addDomain}>
          <div className="field">
            <label>Hostname</label>
            <input
              className="input mono"
              placeholder="app.example.com or example.com"
              value={hostname}
              onChange={(e) => setHostname(e.target.value)}
            />
          </div>
          <div className="field">
            <label>Service</label>
            <select className="select" value={target} onChange={(e) => setTarget(e.target.value)}>
              {allowedTargets.length === 0 && <option value="">No services available</option>}
              {allowedTargets.map((t) => (
                <option key={t.serviceId} value={t.serviceId}>
                  {targetLabel(t)}
                </option>
              ))}
            </select>
          </div>
          <button className="btn btn-primary" disabled={busy || !hostname.trim() || !target}>
            <Icon name="globe" /> {busy ? 'Adding…' : 'Add domain'}
          </button>
        </form>
        {data?.appsDomain.endsWith('.localhost') && (
          <div className="note" style={{ marginTop: 10 }}>
            Custom domains need a public target. Set <span className="mono">DP_APPS_DOMAIN</span> to a
            publicly resolvable hostname before pointing real DNS at this instance.
          </div>
        )}
        {!data?.ingressIp && (
          <div className="note" style={{ marginTop: 10 }}>
            Apex/root domains need an A record. Set <span className="mono">DP_INGRESS_IP</span> to this
            host&apos;s public IPv4 address to enable that record.
          </div>
        )}
      </div>

      <div className="table-wrap" style={{ marginTop: 16 }}>
        <table className="table">
          <thead>
            <tr>
              <th>Hostname</th>
              <th>Service</th>
              <th>DNS</th>
              <th>Certificate</th>
              <th>Added</th>
              <th className="right" />
            </tr>
          </thead>
          <tbody>
            {domains.length === 0 && (
              <tr>
                <td colSpan={6} className="muted">
                  No domains yet. Add one above and then create the DNS records shown.
                </td>
              </tr>
            )}
            {domains.map((domain) => {
              const status = rowStatus(domain, check, selectedId);
              return (
                <tr key={domain.id}>
                  <td>
                    <button
                      className="domain-name"
                      onClick={() => setSelectedId(selectedId === domain.id ? null : domain.id)}
                    >
                      {domain.hostname}
                    </button>
                    {!domain.custom && <span className="chip" style={{ marginLeft: 8 }}>default</span>}
                  </td>
                  <td>
                    <Link to={`/project/${domain.projectId}`} className="service-link">
                      {domain.projectName}
                    </Link>
                    <div className="dim" style={{ fontSize: 11.5 }}>{domain.serviceName}</div>
                  </td>
                  <td>
                    <span className={statusClass(status)}>{STATUS_LABEL[status] ?? status}</span>
                  </td>
                  <td>
                    <span className="chip">{certLabel(domain.certState)}</span>
                  </td>
                  <td className="dim">{ago(domain.createdAt)}</td>
                  <td className="right">
                    <div className="row" style={{ justifyContent: 'flex-end', gap: 4 }}>
                      <button className="btn btn-sm btn-ghost" onClick={() => setSelectedId(domain.id)}>
                        DNS
                      </button>
                      {domain.custom && (
                        <button className="btn btn-sm btn-ghost" onClick={() => void verifyDomain(domain)}>
                          Verify
                        </button>
                      )}
                      {domain.custom && (
                        <button className="btn btn-sm btn-ghost" onClick={() => void removeDomain(domain)}>
                          Remove
                        </button>
                      )}
                    </div>
                  </td>
                </tr>
              );
            })}
          </tbody>
        </table>
      </div>

      {selected && (
        <div className="card card-pad domain-detail">
          <div className="row" style={{ justifyContent: 'space-between', alignItems: 'flex-start' }}>
            <div>
              <div className="card-title mono">{selected.hostname}</div>
              <div className="card-desc">
                {selected.projectName} / {selected.serviceName}
                {selected.verifiedAt ? ` · verified ${ago(selected.verifiedAt)}` : ''}
              </div>
            </div>
            <div className="row" style={{ gap: 8 }}>
              <button className="btn btn-sm" onClick={() => setCheckTick((v) => v + 1)} disabled={checking}>
                {checking ? 'Checking…' : 'Recheck DNS'}
              </button>
              {selected.custom && (
                <button className="btn btn-sm btn-primary" onClick={() => void verifyDomain(selected)}>
                  Verify ownership
                </button>
              )}
            </div>
          </div>

          {!selected.custom ? (
            <div className="note" style={{ marginTop: 14 }}>
              This is a platform-managed hostname. It is routed automatically and does not need DNS
              records.
            </div>
          ) : checking && !check ? (
            <div className="note" style={{ marginTop: 14 }}>Looking up DNS records…</div>
          ) : check ? (
            <>
              <div className="domain-check-bar">
                <span className={statusClass(check.status)}>{STATUS_LABEL[check.status] ?? check.status}</span>
                <span className="note">
                  Ownership {check.ownershipVerified ? 'verified' : 'pending'} · routing{' '}
                  {check.routingReady ? 'ready' : 'pending'}
                </span>
              </div>

              {check.issues.length > 0 && (
                <div className="alert alert-warn" style={{ marginTop: 12 }}>
                  {check.issues.map((issue) => (
                    <div key={issue}>{issue}</div>
                  ))}
                </div>
              )}

              <div className="section-label" style={{ marginTop: 18 }}>Records to create</div>
              <div className="table-wrap">
                <table className="table">
                  <thead>
                    <tr>
                      <th>Type</th>
                      <th>Name</th>
                      <th>Value</th>
                      <th>TTL</th>
                      <th>Purpose</th>
                    </tr>
                  </thead>
                  <tbody>
                    {check.records.map((record) => (
                      <tr key={`${record.type}-${record.name}`}>
                        <td><span className="chip chip-accent">{record.type}</span></td>
                        <td className="mono">{record.name}</td>
                        <td>
                          <div className="copy-row">
                            <span className="mono domain-record-value">{record.value}</span>
                            <button
                              className="btn btn-sm btn-ghost"
                              onClick={() => copyText(record.value, `${record.type} value`)}
                            >
                              Copy
                            </button>
                          </div>
                        </td>
                        <td className="dim">{record.ttl}</td>
                        <td className="muted">{record.purpose}</td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>

              <div className="section-label" style={{ marginTop: 18 }}>What DNS currently returns</div>
              <div className="dns-observed">
                <Observed label="TXT" values={check.foundTxt} />
                <Observed label="CNAME" values={check.foundCname} />
                <Observed label="A" values={check.foundA} />
                <Observed label="AAAA" values={check.foundAaaa} />
              </div>

              {check.records.length === 0 && (
                <div className="note" style={{ marginTop: 10 }}>
                  This hostname has no routing record because it is an apex domain and
                  <span className="mono"> DP_INGRESS_IP</span> is not configured.
                </div>
              )}
            </>
          ) : (
            <div className="note" style={{ marginTop: 14 }}>DNS check failed. Try again.</div>
          )}
        </div>
      )}
    </div>
  );
}

function Observed({ label, values }: { label: string; values: string[] }) {
  return (
    <div className="dns-observed-row">
      <span className="dns-observed-type mono">{label}</span>
      {values.length === 0 ? (
        <span className="dim">none found</span>
      ) : (
        <span className="mono">{values.join(', ')}</span>
      )}
    </div>
  );
}
