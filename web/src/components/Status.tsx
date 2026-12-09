export function Status({ status }: { status?: string | null }) {
  const s = (status ?? '').toUpperCase();
  if (!s) {
    return (
      <span className="status status-idle">
        <span className="dot" /> no deploy
      </span>
    );
  }
  const good = ['ACTIVE', 'READY', 'SUCCEEDED', 'RUNNING'];
  const busy = ['QUEUED', 'PENDING', 'BUILDING', 'DEPLOYING', 'HEALTHCHECK', 'STARTING'];
  const bad = ['FAILED', 'CRASHED', 'ERROR'];
  const cls = good.includes(s)
    ? 'status-ok'
    : busy.includes(s)
      ? 'status-run'
      : bad.includes(s)
        ? 'status-bad'
        : 'status-idle';
  return (
    <span className={`status ${cls}`}>
      <span className="dot" />
      {s.toLowerCase().replace(/_/g, ' ')}
    </span>
  );
}

export function busyStatus(status?: string | null) {
  const s = (status ?? '').toUpperCase();
  return ['QUEUED', 'PENDING', 'BUILDING', 'DEPLOYING', 'HEALTHCHECK', 'STARTING'].includes(s);
}
