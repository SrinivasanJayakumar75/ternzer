import { useCallback, useEffect, useRef, useState } from 'react';
import { api, errMsg, streamLogs } from '../api';
import { Modal } from './Modal';
import { Status } from './Status';

type Tab = 'build' | 'runtime';

export function LogDrawer({
  deploymentId,
  title,
  onClose,
}: {
  deploymentId: string;
  title: string;
  onClose: () => void;
}) {
  const [tab, setTab] = useState<Tab>('build');
  const [lines, setLines] = useState<string[]>([]);
  const [status, setStatus] = useState<string>('');
  const [done, setDone] = useState(false);
  const [detailStatus, setDetailStatus] = useState('');
  const [failure, setFailure] = useState('');
  const [runtime, setRuntime] = useState<string>('');
  const [runtimeState, setRuntimeState] = useState('');
  const [runtimeError, setRuntimeError] = useState('');
  const [search, setSearch] = useState('');
  const box = useRef<HTMLPreElement>(null);

  const refreshDetail = useCallback(async () => {
    try {
      const d = await api.deployment(deploymentId);
      setDetailStatus(d.status);
      setFailure(d.error?.trim() ?? '');
    } catch {
      // the stream will surface a DELETED status if the record disappears
    }
  }, [deploymentId]);

  useEffect(() => {
    void refreshDetail();
  }, [refreshDetail]);

  useEffect(() => {
    if (tab !== 'build') return;
    setLines([]);
    setStatus('');
    setDone(false);
    const stop = streamLogs(
      deploymentId,
      (line) => setLines((current) => [...current, line]),
      (final) => {
        setStatus(final);
        setDetailStatus(final);
        setDone(true);
        // terminal status: pull the record so a failed rollout shows *why*
        void refreshDetail();
      },
    );
    return stop;
  }, [deploymentId, tab, refreshDetail]);

  // Image-only deployments have no build output; jump straight to container logs.
  useEffect(() => {
    if (done && lines.length === 0 && !failure) setTab('runtime');
  }, [done, lines.length, failure]);

  useEffect(() => {
    if (tab !== 'runtime') return;
    let alive = true;
    const fetchLogs = async () => {
      try {
        const params = new URLSearchParams({ tail: '1000' });
        if (search.trim()) params.set('q', search.trim());
        const res = await fetch(
          `/api/v1/deployments/${deploymentId}/container-logs?${params.toString()}`,
          { credentials: 'include' },
        );
        if (!res.ok) {
          const payload = await res.json().catch(() => ({ error: res.statusText }));
          throw new Error(payload.error ?? res.statusText);
        }
        const data = (await res.json()) as { container: string | null; state: string; logs: string };
        if (!alive) return;
        setRuntime(data.logs ?? '');
        setRuntimeState(data.state ?? '');
        setRuntimeError('');
      } catch (e) {
        if (alive) setRuntimeError(errMsg(e));
      }
    };
    void fetchLogs();
    const timer = window.setInterval(fetchLogs, 4000);
    return () => {
      alive = false;
      window.clearInterval(timer);
    };
  }, [tab, deploymentId, search]);

  useEffect(() => {
    const el = box.current;
    if (el) el.scrollTop = el.scrollHeight;
  }, [lines, runtime]);

  const shownStatus = status || detailStatus || (tab === 'runtime' ? runtimeState : 'BUILDING');
  const failed = shownStatus === 'FAILED' || shownStatus === 'CRASHED';

  return (
    <Modal
      title={`Logs · ${title}`}
      onClose={onClose}
      wide
      footer={
        <button className="btn" onClick={onClose}>
          Close
        </button>
      }
    >
      <div className="row" style={{ justifyContent: 'space-between', marginBottom: 10 }}>
        <div className="row" style={{ gap: 8 }}>
          <Status status={shownStatus} />
          <span className="note">
            {tab === 'build'
              ? done
                ? failed
                  ? 'build finished · deploy failed'
                  : 'build finished'
                : 'streaming live build output'
              : runtimeState === 'NONE'
                ? 'no container for this deployment'
                : 'last 300 lines · refreshes every 4s'}
          </span>
        </div>
        <div className="tabs" style={{ borderBottom: 'none' }}>
          <button className={`tab${tab === 'build' ? ' active' : ''}`} onClick={() => setTab('build')}>
            Build
          </button>
          <button className={`tab${tab === 'runtime' ? ' active' : ''}`} onClick={() => setTab('runtime')}>
            Runtime
          </button>
        </div>
      </div>

      {tab === 'runtime' && (
        <input
          className="input"
          style={{ marginBottom: 10 }}
          placeholder="Filter runtime logs…"
          value={search}
          onChange={(e) => setSearch(e.target.value)}
        />
      )}

      {failure && (
        <div className="alert alert-error" style={{ marginBottom: 10 }}>
          <div style={{ fontWeight: 600, marginBottom: 6 }}>Why this deployment failed</div>
          <pre
            style={{
              margin: 0,
              whiteSpace: 'pre-wrap',
              fontFamily: 'var(--mono, ui-monospace, monospace)',
              fontSize: 12,
              maxHeight: 190,
              overflow: 'auto',
            }}
          >
            {failure}
          </pre>
          {/health check did not pass/i.test(failure) && (
            <div className="note" style={{ marginTop: 8 }}>
              The container never answered on its health-check port. Check <b>Manage → Settings → Container port</b>:
              Next.js listens on <span className="mono">3000</span>, Spring Boot on <span className="mono">8080</span>,
              or leave the port empty to auto-detect it from the image.
            </div>
          )}
        </div>
      )}

      {runtimeError && <div className="alert alert-error">{runtimeError}</div>}

      <pre className="terminal" ref={box}>
        {tab === 'build' ? (
          lines.length === 0 ? (
            <span className="tline-dim">
              {done && failure ? 'no build output for this deployment' : 'waiting for build output…'}
            </span>
          ) : (
            lines.map((line, i) => {
              const lower = line.toLowerCase();
              const cls = /error|failed|fatal/.test(lower)
                ? 'ln tline-err'
                : /success|ready|active|healthy|done/.test(lower)
                  ? 'ln tline-ok'
                  : line.startsWith('==>')
                    ? 'ln tline-dim'
                    : 'ln';
              return (
                <span key={i} className={cls}>
                  {line || ' '}
                </span>
              );
            })
          )
        ) : runtime.length === 0 ? (
          <span className="tline-dim">
            {runtimeState === 'NONE'
              ? 'This deployment has no container (it may have been superseded or stopped).'
              : 'No runtime output yet. The container may still be starting.'}
          </span>
        ) : (
          runtime.split('\n').map((line, i) => (
            <span key={i} className={/error|fatal|panic/.test(line.toLowerCase()) ? 'ln tline-err' : 'ln'}>
              {line || ' '}
            </span>
          ))
        )}
      </pre>
    </Modal>
  );
}
