import { useCallback, useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import { useAuth } from '../App';
import { api, errMsg, toast, Usage } from '../api';
import { priceLabel } from '../currency';

function pct(used: number, limit: number) {
  if (!limit) return 0;
  return Math.min(100, Math.round((used / limit) * 100));
}

function cpu(value: number) {
  return Number.isInteger(value) ? String(value) : value.toFixed(2);
}

function memory(mb: number) {
  if (mb >= 1024) {
    const gb = mb / 1024;
    return `${Number.isInteger(gb) ? gb : gb.toFixed(1)} GB`;
  }
  return `${mb} MB`;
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

  const projectPct = pct(usage?.projects ?? 0, usage?.projectLimit ?? 0);
  const servicePct = pct(usage?.services ?? 0, usage?.serviceLimit ?? 0);
  const cpuPct = pct(usage?.cpuUsed ?? 0, usage?.cpuLimit ?? 0);
  const memoryPct = pct(usage?.memoryUsedMb ?? 0, usage?.memoryLimitMb ?? 0);

  return (
    <div className="page">
      <div className="page-head">
        <div>
          <h1 className="page-title">Usage</h1>
          <div className="page-sub">
            {team?.name} · {usage?.planName ?? 'Free'} plan
          </div>
        </div>
        <div className="page-actions">
          <button className="btn" onClick={() => void load()}>
            Refresh
          </button>
        </div>
      </div>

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
          <div className="n">{cpu(usage?.cpuUsed ?? 0)}</div>
          <div className="l">vCPU allocated</div>
        </div>
        <div className="stat">
          <div className="n">{memory(usage?.memoryUsedMb ?? 0)}</div>
          <div className="l">RAM allocated</div>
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

      <div className="card card-pad" style={{ marginBottom: 12 }}>
        <div className="row" style={{ justifyContent: 'space-between', marginBottom: 8 }}>
          <span className="card-title">CPU</span>
          <span className="note mono">
            {cpu(usage?.cpuUsed ?? 0)}/{cpu(usage?.cpuLimit ?? 0)} vCPU
          </span>
        </div>
        <div className={`progress${cpuPct >= 80 ? ' warn' : ''}`}>
          <span style={{ width: `${cpuPct}%` }} />
        </div>
        <div className="note" style={{ marginTop: 8 }}>
          Each service can use up to {cpu(usage?.serviceCpuLimit ?? 0)} vCPU.
        </div>
      </div>

      <div className="card card-pad">
        <div className="row" style={{ justifyContent: 'space-between', marginBottom: 8 }}>
          <span className="card-title">Memory</span>
          <span className="note mono">
            {memory(usage?.memoryUsedMb ?? 0)}/{memory(usage?.memoryLimitMb ?? 0)}
          </span>
        </div>
        <div className={`progress${memoryPct >= 80 ? ' warn' : ''}`}>
          <span style={{ width: `${memoryPct}%` }} />
        </div>
        <div className="note" style={{ marginTop: 8 }}>
          Each service can use up to {memory(usage?.serviceMemoryLimitMb ?? 0)} of RAM.
        </div>
      </div>

      <div className="note" style={{ marginTop: 16 }}>
        {usage?.plan === 'free' ? (
          <>
            Hobby includes 10 projects, 10 services, 1 vCPU, and 2 GB RAM.{' '}
            <Link to="/billing" style={{ color: 'var(--accent)' }}>
              Start a 7-day free trial
            </Link>{' '}
            from {priceLabel('hobby')}/month.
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
