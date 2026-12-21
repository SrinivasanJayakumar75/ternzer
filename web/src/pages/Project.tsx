import { FormEvent, useCallback, useEffect, useState } from 'react';
import { useNavigate, useParams, useSearchParams } from 'react-router-dom';
import {
  api,
  AlertEvent,
  AlertRule,
  Deployment,
  Domain,
  Environment,
  errMsg,
  GithubBranch,
  MetricSeries,
  GithubRepo,
  GithubStatus,
  Overview,
  Service,
  ServiceCard,
  toast,
  Usage,
} from '../api';
import { formatBandwidth } from '../bandwidth';
import { Icon } from '../components/Icon';
import { LogDrawer } from '../components/LogDrawer';
import { Modal } from '../components/Modal';
import { Status, busyStatus } from '../components/Status';

function publicUrl(hostname: string) {
  return `${window.location.protocol === 'https:' ? 'https' : 'http'}://${hostname}`;
}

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

function ago(iso?: string | null) {
  if (!iso) return '—';
  const seconds = (Date.now() - new Date(iso).getTime()) / 1000;
  if (seconds < 60) return `${Math.max(0, Math.floor(seconds))}s ago`;
  if (seconds < 3600) return `${Math.floor(seconds / 60)}m ago`;
  if (seconds < 86400) return `${Math.floor(seconds / 3600)}h ago`;
  return `${Math.floor(seconds / 86400)}d ago`;
}

function parseEnvLines(text: string): Record<string, string> {
  const values: Record<string, string> = {};
  for (const raw of text.split('\n')) {
    const line = raw.trim();
    if (!line || line.startsWith('#')) continue;
    const at = line.indexOf('=');
    if (at < 1) throw new Error(`invalid environment variable line: ${line}`);
    values[line.slice(0, at).trim()] = line.slice(at + 1).trim();
  }
  return values;
}

export default function Project() {
  const { id } = useParams();
  const navigate = useNavigate();
  const [search] = useSearchParams();
  const [data, setData] = useState<Overview | null>(null);
  const [error, setError] = useState('');
  const [showNew, setShowNew] = useState(false);
  const [settings, setSettings] = useState(false);
  const [selectedId, setSelectedId] = useState<string | null>(null);
  const [logs, setLogs] = useState<{ id: string; title: string } | null>(null);

  const load = useCallback(async () => {
    if (!id) return;
    try {
      const overview = await api.overview(id);
      setData(overview);
      setError('');
      document.title = `${overview.project.name} · dp`;
      window.dispatchEvent(
        new CustomEvent('dp:project', { detail: { id: overview.project.id, name: overview.project.name } }),
      );
    } catch (e) {
      setError(errMsg(e));
    }
  }, [id]);

  useEffect(() => {
    void load();
    const timer = window.setInterval(() => {
      if (document.visibilityState === 'visible') void load();
    }, 6000);
    return () => window.clearInterval(timer);
  }, [load]);

  useEffect(() => {
    const githubError = search.get('github_error');
    if (githubError) toast(githubError, 'error');
    else if (search.get('github') === 'connected') toast('GitHub connected', 'ok');
  }, [search]);

  const selected = data?.services.find((c) => c.service.id === selectedId) ?? null;

  async function deploy(card: ServiceCard) {
    try {
      const dep = await api.deploy(card.service.id);
      toast(`Deployment #${dep.seq} queued for ${card.service.name}`);
      setLogs({ id: dep.id, title: card.service.name });
      void load();
    } catch (e) {
      toast(errMsg(e), 'error');
    }
  }

  async function deleteProject() {
    if (!data) return;
    if (!window.confirm(`Delete project “${data.project.name}” and all of its services?\n\nThis permanently deletes containers, routes, volumes, images and logs.`)) return;
    try {
      await api.deleteProject(data.project.id);
      toast('Project deleted');
      navigate('/app');
    } catch (e) {
      toast(errMsg(e), 'error');
    }
  }

  async function createService(body: Record<string, unknown>) {
    const created = await api.createService(body);
    toast(`Service “${created.service.name}” created`);
    setShowNew(false);
    await load();
    try {
      const dep = await api.deploy(created.service.id);
      setLogs({ id: dep.id, title: created.service.name });
    } catch (e) {
      toast(errMsg(e), 'error');
    }
  }

  if (error && !data) {
    return (
      <div className="page">
        <div className="alert alert-error">{error}</div>
        <button className="btn" onClick={() => navigate('/app')}>
          Back to projects
        </button>
      </div>
    );
  }

  if (!data) {
    return (
      <div className="page">
        <div className="skeleton" style={{ height: 36, width: 260, marginBottom: 18 }} />
        <div className="service-grid">
          {[0, 1, 2].map((i) => (
            <div key={i} className="skeleton" style={{ height: 172 }} />
          ))}
        </div>
      </div>
    );
  }

  const usage = data.usage;

  return (
    <div className="page">
      <div className="page-head">
        <div>
          <div className="row" style={{ gap: 10 }}>
            <div className="project-glyph">{data.project.name.slice(0, 1).toUpperCase()}</div>
            <h1 className="page-title">{data.project.name}</h1>
          </div>
          <div className="page-sub row" style={{ gap: 8 }}>
            <span className="mono dim">{data.project.slug}</span>
            {data.environments.map((env) => (
              <span key={env.id} className="chip">
                {env.name}
              </span>
            ))}
          </div>
        </div>
        <div className="page-actions">
          <button className="btn btn-ghost" onClick={() => navigate(`/domains?project=${data.project.id}`)}>
            <Icon name="globe" /> Domains
          </button>
          <button className="btn btn-ghost" onClick={() => setSettings(true)}>
            <Icon name="settings" /> Settings
          </button>
          <button className="btn btn-primary" onClick={() => setShowNew(true)}>
            + New service
          </button>
        </div>
      </div>

      {error && <div className="alert alert-error">{error}</div>}

      <div className="row" style={{ justifyContent: 'space-between', marginBottom: 12 }}>
        <span className="note">
          {data.services.length} service{data.services.length === 1 ? '' : 's'} / {usage.services}/
          {usage.serviceLimit} used on the {usage.planName} plan /{' '}
          {formatBandwidth(usage.bandwidthUsedBytes)} of {formatBandwidth(usage.bandwidthLimitBytes)}{' '}
          monthly bandwidth
        </span>
        <span className="note">Deployments update automatically</span>
      </div>

      <div className="service-grid">
        {data.services.map((card) => (
          <div key={card.service.id} className="service-card">
            <div className="service-top">
              <div className="service-icon">
                <Icon name={card.service.kind === 'DATABASE' ? 'box' : 'box'} />
              </div>
              <div style={{ minWidth: 0, flex: 1 }}>
                <div className="service-name">{card.service.name}</div>
                <div className="service-kind">
                  {card.service.source === 'IMAGE' ? card.service.imageRef : card.service.repoUrl}
                </div>
              </div>
              <span style={{ marginLeft: 'auto' }}>
                <Status status={card.latest?.status} />
              </span>
            </div>

            {card.domains[0] ? (
              <a
                className="service-link"
                href={publicUrl(card.domains[0].hostname)}
                target="_blank"
                rel="noreferrer"
              >
                {card.domains[0].hostname} ↗
              </a>
            ) : card.service.privateService ? (
              <span className="service-link mono" title="Stable hostname on the private service network">
                {card.service.internalHost}
                {card.service.kind === 'WORKER'
                  ? ' (worker)'
                  : card.service.kind === 'CRON'
                    ? ' (cron)'
                    : `:${card.service.port ?? 'auto'}`}
              </span>
            ) : (
              <span className="note">no domain</span>
            )}

            {card.latest?.status === 'FAILED' && card.latest.error && (
              <div
                className="note"
                style={{ color: 'var(--red)', overflow: 'hidden', textOverflow: 'ellipsis', whiteSpace: 'nowrap' }}
                title={card.latest.error}
              >
                {card.latest.error.split('\n')[0]}
              </div>
            )}

            <div className="service-foot row" style={{ justifyContent: 'space-between' }}>
              <span className="dim" style={{ fontSize: 11.5 }}>
                {card.latest
                  ? `#${card.latest.seq}${card.latest.commitSha ? ` · ${card.latest.commitSha.slice(0, 7)}` : ''} deployed ${ago(card.latest.readyAt ?? card.latest.createdAt)}`
                  : 'never deployed'}
              </span>
              <span className="chip">
                {card.service.kind === 'WORKER'
                  ? 'worker'
                  : card.service.kind === 'CRON'
                    ? `cron · ${card.service.cronExpression ?? '—'}`
                    : card.service.source === 'GIT'
                      ? `${card.service.branch ?? 'main'}${card.service.port ? ` · :${card.service.port}` : ' · :auto'}`
                      : `:${card.service.port ?? 'auto'}`}
              </span>
            </div>

            <div className="service-actions">
              <button className="btn btn-sm btn-primary" onClick={() => void deploy(card)}>
                Deploy
              </button>
              <button
                className="btn btn-sm"
                disabled={!card.latest}
                onClick={() => card.latest && setLogs({ id: card.latest.id, title: card.service.name })}
              >
                Logs
              </button>
              <button className="btn btn-sm" onClick={() => setSelectedId(card.service.id)}>
                Manage
              </button>
            </div>
          </div>
        ))}

        <button className="new-service" onClick={() => setShowNew(true)}>
          <Icon name="plus" size={20} />
          <span>New service</span>
          <span className="note">Git repo, Docker image or database</span>
        </button>
      </div>

      {showNew && (
        <CreateServiceModal
          projectId={data.project.id}
          environments={data.environments}
          usage={usage}
          onClose={() => setShowNew(false)}
          onCreate={createService}
        />
      )}

      {selected && (
        <ServicePanel
          card={selected}
          usage={usage}
          onClose={() => setSelectedId(null)}
          onChanged={load}
          onLogs={(depId, title) => setLogs({ id: depId, title })}
        />
      )}

      {logs && <LogDrawer deploymentId={logs.id} title={logs.title} onClose={() => setLogs(null)} />}

      {settings && (
        <Modal
          title="Project settings"
          onClose={() => setSettings(false)}
          footer={<button className="btn" onClick={() => setSettings(false)}>Close</button>}
        >
          <div className="kv">
            <span className="k">Project ID</span>
            <span className="v mono">{data.project.id}</span>
          </div>
          <div className="kv">
            <span className="k">Slug</span>
            <span className="v mono">{data.project.slug}</span>
          </div>
          <div className="kv">
            <span className="k">Environments</span>
            <span className="v">{data.environments.map((e) => e.name).join(', ')}</span>
          </div>
          <div className="divider" />
          <div className="card" style={{ borderColor: 'rgba(0,0,0,0.2)', padding: 14 }}>
            <div className="card-title" style={{ color: 'var(--red)' }}>
              Danger zone
            </div>
            <div className="note" style={{ margin: '6px 0 12px' }}>
              Deleting the project removes every service, deployment and domain in it.
            </div>
            <button className="btn btn-danger" onClick={deleteProject}>
              Delete project
            </button>
          </div>
        </Modal>
      )}
    </div>
  );
}

function CreateServiceModal({
  projectId,
  environments,
  usage,
  onClose,
  onCreate,
}: {
  projectId: string;
  environments: Environment[];
  usage: Usage;
  onClose: () => void;
  onCreate: (body: Record<string, unknown>) => Promise<void>;
}) {
  const [name, setName] = useState('');
  const [kind, setKind] = useState<'IMAGE' | 'GIT' | 'DATABASE'>('IMAGE');
  const [worker, setWorker] = useState(false);
  const [cron, setCron] = useState(false);
  const [cronExpression, setCronExpression] = useState('*/15 * * * *');
  const [imageRef, setImageRef] = useState('traefik/whoami');
  const [repoUrl, setRepoUrl] = useState('');
  const [branch, setBranch] = useState('main');
  const [dockerfilePath, setDockerfilePath] = useState('');
  const [rootDirectory, setRootDirectory] = useState('');
  const [startCommand, setStartCommand] = useState('');
  const [port, setPort] = useState('');
  const [healthcheckPath, setHealthcheckPath] = useState('/');
  const [cpuLimit, setCpuLimit] = useState('0.5');
  const [memoryMb, setMemoryMb] = useState('512');
  const [envText, setEnvText] = useState('');
  const [databaseEngine, setDatabaseEngine] = useState<'POSTGRES' | 'MYSQL' | 'REDIS'>('POSTGRES');
  const [databaseName, setDatabaseName] = useState('app');
  const [databaseUser, setDatabaseUser] = useState('ternzer');
  const [privateService, setPrivateService] = useState(false);
  const [exposeTcp, setExposeTcp] = useState(false);
  const [environmentId, setEnvironmentId] = useState(environments[0]?.id ?? '');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const [ghStatus, setGhStatus] = useState<GithubStatus | null>(null);
  const [repos, setRepos] = useState<GithubRepo[]>([]);
  const [branches, setBranches] = useState<GithubBranch[]>([]);
  const [repoQuery, setRepoQuery] = useState('');
  const [selectedRepo, setSelectedRepo] = useState('');
  const [reposLoading, setReposLoading] = useState(false);
  const [repoError, setRepoError] = useState('');
  const isDatabase = kind === 'DATABASE';
  const isWorker = worker && !isDatabase;
  const isCron = cron && !isDatabase;

  useEffect(() => {
    api.githubStatus().then(setGhStatus).catch(() => undefined);
  }, []);

  const loadRepos = useCallback(async () => {
    setReposLoading(true);
    setRepoError('');
    try {
      setRepos(await api.githubRepos());
    } catch (err) {
      setRepos([]);
      setRepoError(errMsg(err));
    } finally {
      setReposLoading(false);
    }
  }, []);

  useEffect(() => {
    if (!ghStatus?.connected) return;
    void loadRepos();
  }, [ghStatus?.connected, loadRepos]);

  const filteredRepos = repos.filter(
    (repo) =>
      !repoQuery.trim() ||
      repo.fullName.toLowerCase().includes(repoQuery.trim().toLowerCase()) ||
      (repo.description ?? '').toLowerCase().includes(repoQuery.trim().toLowerCase()),
  );

  function choose(next: 'IMAGE' | 'GIT' | 'DATABASE') {
    setKind(next);
    if (next === 'DATABASE') {
      setPrivateService(true);
      setWorker(false);
      setCron(false);
      setExposeTcp(false);
    }
    if (kind === 'DATABASE' && next !== 'DATABASE') setPrivateService(worker);
  }

  function chooseRepo(fullName: string) {
    setSelectedRepo(fullName);
    const repo = repos.find((r) => r.fullName === fullName);
    if (!repo) return;
    setRepoUrl(repo.cloneUrl);
    setBranch(repo.defaultBranch || 'main');
    if (!name.trim()) setName(repo.name);
    setBranches([]);
    api
      .githubBranches(repo.owner, repo.name)
      .then((list) => {
        setBranches(list);
        if (list.length > 0 && !list.some((b) => b.name === repo.defaultBranch)) {
          setBranch(list[0].name);
        }
      })
      .catch((err) => toast(errMsg(err), 'error'));
  }

  async function submit(e: FormEvent) {
    e.preventDefault();
    setError('');
    if (kind === 'GIT' && !repoUrl.trim()) {
      setError('Connect GitHub and choose a repository before creating this service.');
      return;
    }
    setBusy(true);
    try {
      await onCreate({
        environmentId,
        name: name.trim(),
        kind: isDatabase ? 'DATABASE' : isCron ? 'CRON' : isWorker ? 'WORKER' : 'APP',
        source: isDatabase ? 'IMAGE' : kind,
        imageRef: kind === 'IMAGE' ? imageRef.trim() : undefined,
        repoUrl: kind === 'GIT' ? repoUrl.trim() : undefined,
        branch: kind === 'GIT' ? branch.trim() || 'main' : undefined,
        dockerfilePath: kind === 'GIT' ? dockerfilePath.trim() || undefined : undefined,
        rootDirectory: kind === 'GIT' ? rootDirectory.trim() || undefined : undefined,
        startCommand: startCommand.trim() || undefined,
        cronExpression: isCron ? cronExpression.trim() || '*/15 * * * *' : undefined,
        port: isDatabase || isWorker || isCron ? undefined : port ? Number(port) : undefined,
        healthcheckPath:
          isDatabase || isWorker || isCron ? undefined : healthcheckPath.trim() || '/',
        cpuLimit: Number(cpuLimit) || undefined,
        memoryMb: Number(memoryMb) || undefined,
        privateService: isDatabase || isWorker || isCron ? true : privateService,
        exposeTcp: isDatabase || isWorker || isCron ? false : exposeTcp,
        databaseEngine: isDatabase ? databaseEngine : undefined,
        databaseName: isDatabase ? databaseName.trim() || 'app' : undefined,
        databaseUser: isDatabase ? databaseUser.trim() || 'ternzer' : undefined,
        env: parseEnvLines(envText),
      });
    } catch (err) {
      setError(errMsg(err));
    } finally {
      setBusy(false);
    }
  }

  return (
    <Modal
      title="New service"
      onClose={onClose}
      footer={
        <>
          <button className="btn" onClick={onClose}>
            Cancel
          </button>
          <button
            className="btn btn-primary"
            form="create-service"
            disabled={busy || !name.trim() || (kind === 'GIT' && !repoUrl.trim())}
          >
            {busy ? 'Creating…' : 'Create & deploy'}
          </button>
        </>
      }
    >
      <form id="create-service" onSubmit={submit}>
        {error && <div className="alert alert-error">{error}</div>}

        <div className="field">
          <label>Service name</label>
          <input
            className="input"
            autoFocus
            placeholder={isDatabase ? 'db' : 'api'}
            value={name}
            onChange={(e) => setName(e.target.value)}
            required
          />
        </div>

        <div className="row" style={{ marginBottom: 14 }}>
          <button
            type="button"
            className={`btn${kind === 'IMAGE' ? ' btn-primary' : ''}`}
            style={{ flex: 1 }}
            onClick={() => choose('IMAGE')}
          >
            Docker image
          </button>
          <button
            type="button"
            className={`btn${kind === 'GIT' ? ' btn-primary' : ''}`}
            style={{ flex: 1 }}
            onClick={() => choose('GIT')}
          >
            Git repository
          </button>
          <button
            type="button"
            className={`btn${kind === 'DATABASE' ? ' btn-primary' : ''}`}
            style={{ flex: 1 }}
            onClick={() => choose('DATABASE')}
          >
            Database
          </button>
        </div>

        {!isDatabase && (
          <div className="card card-pad" style={{ marginBottom: 14 }}>
            <div className="row" style={{ alignItems: 'flex-start', gap: 10 }}>
              <input
                id="background-worker"
                type="checkbox"
                checked={worker}
                onChange={(e) => {
                  setWorker(e.target.checked);
                  if (e.target.checked) {
                    setCron(false);
                    setPrivateService(true);
                    setExposeTcp(false);
                  }
                }}
                style={{ marginTop: 3 }}
              />
              <label htmlFor="background-worker" style={{ fontSize: 13 }}>
                Background worker
                <div className="note" style={{ marginTop: 3 }}>
                  A long-running process with no HTTP port, domain, or route. Use it for queues,
                  schedulers, and jobs. It still gets the same repo, build, CPU/RAM, variables,
                  volumes, logs, and auto-deploy behaviour as an app.
                </div>
              </label>
            </div>
            <div className="row" style={{ alignItems: 'flex-start', gap: 10, marginTop: 12 }}>
              <input
                id="cron-service"
                type="checkbox"
                checked={cron}
                onChange={(e) => {
                  setCron(e.target.checked);
                  if (e.target.checked) {
                    setWorker(false);
                    setPrivateService(true);
                    setExposeTcp(false);
                  }
                }}
                style={{ marginTop: 3 }}
              />
              <label htmlFor="cron-service" style={{ fontSize: 13 }}>
                Cron job
                <div className="note" style={{ marginTop: 3 }}>
                  Starts the container on a schedule and runs it to completion. No HTTP port,
                  domain, or route. Schedules are evaluated in UTC.
                </div>
              </label>
            </div>
            {isCron && (
              <div className="field" style={{ marginTop: 12, marginBottom: 0 }}>
                <label>Cron schedule (UTC)</label>
                <input
                  className="input mono"
                  placeholder="*/15 * * * *"
                  value={cronExpression}
                  onChange={(e) => setCronExpression(e.target.value)}
                />
                <span className="field-hint">
                  Five fields: minute hour day month weekday. Example: <span className="mono">0 3 * * *</span>.
                </span>
              </div>
            )}
          </div>
        )}

        {kind === 'IMAGE' && (
          <div className="field">
            <label>Image reference</label>
            <input
              className="input mono"
              placeholder="nginx:alpine"
              value={imageRef}
              onChange={(e) => setImageRef(e.target.value)}
              required
            />
            <span className="field-hint">Any registry the host can pull from.</span>
          </div>
        )}

        {kind === 'GIT' && (
          <>
            <div className="card card-pad" style={{ marginBottom: 14 }}>
              <div className="row" style={{ justifyContent: 'space-between', alignItems: 'flex-start', gap: 10 }}>
                <div>
                  <div className="card-title">Connect GitHub</div>
                  <div className="note" style={{ marginTop: 4 }}>
                    {ghStatus?.connected
                      ? `Connected as ${ghStatus.login ?? 'GitHub user'}. Private repositories are cloned with your token.`
                      : 'Link GitHub to choose a repository and branch, including private repos.'}
                  </div>
                </div>
                {!ghStatus ? (
                  <span className="chip">Checking…</span>
                ) : !ghStatus.configured ? (
                  <span className="chip">Not configured</span>
                ) : ghStatus.connected && ghStatus.repoAccess ? (
                  <span className="chip">Connected</span>
                ) : (
                  <a
                    className="btn btn-sm btn-primary"
                    href={`/api/v1/auth/github/start?mode=connect&returnTo=${encodeURIComponent(
                      `/project/${projectId}`,
                    )}`}
                  >
                    {ghStatus.connected ? 'Reconnect' : 'Connect GitHub'}
                  </a>
                )}
              </div>

              {ghStatus?.connected && (
                <div style={{ marginTop: 12 }}>
                  {repoError && <div className="alert alert-error">{repoError}</div>}
                  <div className="field">
                    <div
                      className="row"
                      style={{ alignItems: 'center', justifyContent: 'space-between' }}
                    >
                      <label>Search repositories</label>
                      <button
                        type="button"
                        className="btn btn-sm"
                        onClick={() => void loadRepos()}
                        disabled={reposLoading}
                      >
                        {reposLoading ? 'Loading…' : 'Refresh'}
                      </button>
                    </div>
                    <input
                      className="input"
                      placeholder="Filter by name or description"
                      value={repoQuery}
                      onChange={(e) => setRepoQuery(e.target.value)}
                    />
                  </div>
                  {!reposLoading && !repoError && repos.length === 0 && (
                    <div className="alert" style={{ marginBottom: 14 }}>
                      No repositories were returned. Reconnect GitHub and approve repository
                      access. If your repositories belong to an organisation, its owner may need to
                      approve Ternzer&apos;s OAuth app.{' '}
                      <a
                        href={`/api/v1/auth/github/start?mode=connect&returnTo=${encodeURIComponent(
                          `/project/${projectId}`,
                        )}`}
                      >
                        Reconnect GitHub
                      </a>
                    </div>
                  )}
                  <div className="field">
                    <label>Repository</label>
                    <select className="select" value={selectedRepo} onChange={(e) => chooseRepo(e.target.value)}>
                      <option value="">Choose a repository…</option>
                      {filteredRepos.map((repo) => (
                        <option key={repo.id} value={repo.fullName}>
                          {repo.fullName}
                          {repo.visibilityPrivate ? ' (private)' : ''}
                        </option>
                      ))}
                    </select>
                    {repos.length === 0 && (
                      <span className="field-hint">No repositories returned. Check the token&apos;s repo access.</span>
                    )}
                  </div>
                  <div className="field">
                    <label>Branch</label>
                    {branches.length > 0 ? (
                      <select className="select" value={branch} onChange={(e) => setBranch(e.target.value)}>
                        {branches.map((b) => (
                          <option key={b.name} value={b.name}>
                            {b.name}
                            {b.protectedBranch ? ' (protected)' : ''}
                          </option>
                        ))}
                      </select>
                    ) : (
                      <input
                        className="input mono"
                        list="github-branches"
                        value={branch}
                        onChange={(e) => setBranch(e.target.value)}
                        placeholder="main"
                      />
                    )}
                    <datalist id="github-branches">
                      {branches.map((b) => (
                        <option key={b.name} value={b.name} />
                      ))}
                    </datalist>
                  </div>
                </div>
              )}
            </div>

            <div className="field">
              <label>Repository URL</label>
              <input
                className="input mono"
                placeholder="https://github.com/you/app.git"
                value={repoUrl}
                onChange={(e) => setRepoUrl(e.target.value)}
              />
              <span className="field-hint">
                Pick a repository above, or paste any public Git URL. GitHub URLs use your
                connected token for private clones.
              </span>
            </div>

            <div className="row">
              <div className="field" style={{ flex: 1 }}>
                <label>Monorepo root directory</label>
                <input
                  className="input mono"
                  placeholder="apps/api"
                  value={rootDirectory}
                  onChange={(e) => setRootDirectory(e.target.value)}
                />
                <span className="field-hint">Build context inside the repo. Leave blank for the repository root.</span>
              </div>
              <div className="field" style={{ flex: 1 }}>
                <label>Dockerfile path</label>
                <input
                  className="input mono"
                  placeholder="Dockerfile"
                  value={dockerfilePath}
                  onChange={(e) => setDockerfilePath(e.target.value)}
                />
                <span className="field-hint">Relative to the root directory. Auto-generated if omitted.</span>
              </div>
            </div>
          </>
        )}

        {isDatabase && (
          <>
            <div className="row">
              <div className="field" style={{ flex: 1 }}>
                <label>Database engine</label>
                <select
                  className="select"
                  value={databaseEngine}
                  onChange={(e) =>
                    setDatabaseEngine(e.target.value as 'POSTGRES' | 'MYSQL' | 'REDIS')
                  }
                >
                  <option value="POSTGRES">PostgreSQL 16</option>
                  <option value="MYSQL">MySQL 8.4</option>
                  <option value="REDIS">Redis 7</option>
                </select>
              </div>
              {databaseEngine !== 'REDIS' && (
                <div className="field" style={{ flex: 1 }}>
                  <label>Database name</label>
                  <input
                    className="input mono"
                    value={databaseName}
                    onChange={(e) => setDatabaseName(e.target.value)}
                    placeholder="app"
                  />
                </div>
              )}
            </div>
            {databaseEngine !== 'REDIS' ? (
              <div className="field">
                <label>Database user</label>
                <input
                  className="input mono"
                  value={databaseUser}
                  onChange={(e) => setDatabaseUser(e.target.value)}
                  placeholder="ternzer"
                />
                <span className="field-hint">
                  A strong password is generated automatically. Copy the connection details from
                  Variables after creation. Data is stored in a managed named volume.
                </span>
              </div>
            ) : (
              <div className="field-hint" style={{ marginBottom: 14 }}>
                Redis is exposed to your other services over the private network. Use the internal
                hostname and port 6379 from your app.
              </div>
            )}
          </>
        )}

        {!isDatabase && (
          <div className="field">
            <label>Start command</label>
            <input
              className="input mono"
              placeholder={isCron ? 'node scripts/cleanup.js' : isWorker ? 'node worker.js' : 'optional override'}
              value={startCommand}
              onChange={(e) => setStartCommand(e.target.value)}
            />
            <span className="field-hint">
              Optional. Uses the image&apos;s default CMD when blank. Workers and cron jobs usually
              need a command here or in the Dockerfile.
            </span>
          </div>
        )}

        {!isDatabase && !isWorker && !isCron && (
          <div className="row">
            <div className="field" style={{ flex: 1 }}>
              <label>Container port</label>
              <input
                className="input mono"
                type="number"
                value={port}
                onChange={(e) => setPort(e.target.value)}
                placeholder="auto"
                min={1}
                max={65535}
              />
              <span className="field-hint">
                Leave blank to detect from the image&apos;s EXPOSE. Next.js is 3000, Spring Boot 8080.
              </span>
            </div>
            <div className="field" style={{ flex: 1 }}>
              <label>Healthcheck path</label>
              <input
                className="input mono"
                value={healthcheckPath}
                onChange={(e) => setHealthcheckPath(e.target.value)}
                placeholder="/"
              />
            </div>
          </div>
        )}

        <div className="card card-pad" style={{ marginBottom: 14 }}>
          <div className="row" style={{ alignItems: 'flex-start', gap: 10 }}>
            <input
              id="private-service"
              type="checkbox"
              checked={privateService}
              disabled={isDatabase || isWorker || isCron}
              onChange={(e) => setPrivateService(e.target.checked)}
              style={{ marginTop: 3 }}
            />
            <label htmlFor="private-service" style={{ fontSize: 13 }}>
              Private service
              <div className="note" style={{ marginTop: 3 }}>
                No public HTTP route. Reachable from other services at a stable internal hostname
                {isDatabase
                  ? ' (databases are always private).'
                  : isWorker
                    ? ' (workers are always private).'
                    : isCron
                      ? ' (cron jobs are always private).'
                      : '.'}
              </div>
            </label>
          </div>
          {!isWorker && !isCron && (
            <div className="row" style={{ alignItems: 'flex-start', gap: 10, marginTop: 12 }}>
              <input
                id="expose-tcp"
                type="checkbox"
                checked={exposeTcp}
                onChange={(e) => setExposeTcp(e.target.checked)}
                style={{ marginTop: 3 }}
              />
              <label htmlFor="expose-tcp" style={{ fontSize: 13 }}>
                Expose a host TCP port
                <div className="note" style={{ marginTop: 3 }}>
                  Auto-assigns a port from the platform range so external database clients can connect.
                  Open that port in your firewall only when needed.
                </div>
              </label>
            </div>
          )}
        </div>

        {!isDatabase && (
          <div className="row">
            <div className="field" style={{ flex: 1 }}>
              <label>CPU limit</label>
              <input
                className="input mono"
                type="number"
                step="0.1"
                min="0.1"
                value={cpuLimit}
                onChange={(e) => setCpuLimit(e.target.value)}
              />
              <span className="field-hint">Runtime sizing; not tied to your billing plan.</span>
            </div>
            <div className="field" style={{ flex: 1 }}>
              <label>Memory (MB)</label>
              <input
                className="input mono"
                type="number"
                step="64"
                min="128"
                value={memoryMb}
                onChange={(e) => setMemoryMb(e.target.value)}
              />
              <span className="field-hint">Runtime sizing; protected by the host capacity budget.</span>
            </div>
          </div>
        )}

        {!isDatabase && (
          <div className="field">
            <label>Environment variables</label>
            <textarea
              className="textarea"
              spellCheck={false}
              placeholder={'DATABASE_URL=postgres://…\nREDIS_URL=redis://…\nAPI_KEY=…'}
              value={envText}
              onChange={(e) => setEnvText(e.target.value)}
            />
            <span className="field-hint">
              One KEY=VALUE per line. Secrets are encrypted at rest with DP_SECRET_KEY; they apply on deploy.
            </span>
          </div>
        )}

        <div className="field">
          <label>Environment</label>
          <select className="select" value={environmentId} onChange={(e) => setEnvironmentId(e.target.value)}>
            {environments.map((env) => (
              <option key={env.id} value={env.id}>
                {env.name} ({env.kind.toLowerCase()})
              </option>
            ))}
          </select>
        </div>
      </form>
    </Modal>
  );
}

function formatBytes(bytes: number) {
  if (!Number.isFinite(bytes) || bytes <= 0) return '0 B';
  const units = ['B', 'KB', 'MB', 'GB', 'TB'];
  let value = bytes;
  let unit = 0;
  while (value >= 1024 && unit < units.length - 1) {
    value /= 1024;
    unit++;
  }
  return `${value >= 10 || unit === 0 ? value.toFixed(0) : value.toFixed(1)} ${units[unit]}`;
}

function Sparkline({
  label,
  value,
  points,
}: {
  label: string;
  value: string;
  points: number[];
}) {
  const max = Math.max(...points, 1);
  const width = 320;
  const height = 64;
  const path = points
    .map((point, index) => {
      const x = points.length === 1 ? 0 : (index / (points.length - 1)) * width;
      const y = height - (Math.max(0, point) / max) * (height - 8) - 4;
      return `${index === 0 ? 'M' : 'L'}${x.toFixed(1)},${y.toFixed(1)}`;
    })
    .join(' ');
  return (
    <div className="card card-pad" style={{ minWidth: 0 }}>
      <div className="row" style={{ justifyContent: 'space-between', alignItems: 'baseline' }}>
        <span className="note">{label}</span>
        <b className="mono" style={{ fontSize: 15 }}>
          {value}
        </b>
      </div>
      {points.length > 0 ? (
        <svg viewBox={`0 0 ${width} ${height}`} style={{ width: '100%', height: 64, marginTop: 8 }}>
          <path d={path} fill="none" stroke="currentColor" strokeWidth="2" vectorEffect="non-scaling-stroke" />
        </svg>
      ) : (
        <div className="note" style={{ height: 64, display: 'flex', alignItems: 'center' }}>
          No samples yet.
        </div>
      )}
    </div>
  );
}

type Tab = 'deployments' | 'variables' | 'domains' | 'settings' | 'metrics';

function ServicePanel({
  card,
  usage,
  onClose,
  onChanged,
  onLogs,
}: {
  card: ServiceCard;
  usage: Usage;
  onClose: () => void;
  onChanged: () => Promise<void> | void;
  onLogs: (deploymentId: string, title: string) => void;
}) {
  const service = card.service;
  const [tab, setTab] = useState<Tab>('deployments');
  const [deployments, setDeployments] = useState<Deployment[]>([]);
  const [envText, setEnvText] = useState<string | null>(null);
  const [domainName, setDomainName] = useState('');
  const [dnsFor, setDnsFor] = useState<string | null>(null);
  const [dnsData, setDnsData] = useState<Record<string, string> | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const [settings, setSettings] = useState({
    port: service.port ? String(service.port) : '',
    healthcheckPath: service.healthcheckPath ?? '/',
    cpuLimit: String(service.cpuLimit ?? 1),
    memoryMb: String(service.memoryMb ?? 512),
    replicas: String(service.replicas ?? 1),
    privateService: service.privateService,
    exposeTcp: service.publicPort != null,
    startCommand: service.startCommand ?? '',
    cronExpression: service.cronExpression ?? '',
    rootDirectory: service.rootDirectory ?? '',
    dockerfilePath: service.dockerfilePath ?? '',
    branch: service.branch ?? 'main',
  });
  const [savingSettings, setSavingSettings] = useState(false);
  const [autoBusy, setAutoBusy] = useState(false);
  const [metricsRange, setMetricsRange] = useState<'1h' | '24h' | '7d'>('1h');
  const [metrics, setMetrics] = useState<MetricSeries | null>(null);
  const [alerts, setAlerts] = useState<{ rules: AlertRule[]; events: AlertEvent[] }>({
    rules: [],
    events: [],
  });
  const [metricsLoading, setMetricsLoading] = useState(false);
  const [alertMetric, setAlertMetric] = useState('CPU');
  const [alertThreshold, setAlertThreshold] = useState('80');
  const [alertWebhook, setAlertWebhook] = useState('');
  const [alertEmail, setAlertEmail] = useState('');
  const [alertCooldown, setAlertCooldown] = useState('15');
  const [alertBusy, setAlertBusy] = useState(false);

  // Re-sync only when a different service is opened: the parent polls every few seconds
  // and re-rendering with a fresh card must not wipe edits in progress.
  useEffect(() => {
    setSettings({
      port: service.port ? String(service.port) : '',
      healthcheckPath: service.healthcheckPath ?? '/',
      cpuLimit: String(service.cpuLimit ?? 1),
      memoryMb: String(service.memoryMb ?? 512),
      replicas: String(service.replicas ?? 1),
      privateService: service.privateService,
      exposeTcp: service.publicPort != null,
      startCommand: service.startCommand ?? '',
      cronExpression: service.cronExpression ?? '',
      rootDirectory: service.rootDirectory ?? '',
      dockerfilePath: service.dockerfilePath ?? '',
      branch: service.branch ?? 'main',
    });
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [service.id]);

  const loadDeployments = useCallback(async () => {
    try {
      setDeployments(await api.deployments(service.id));
    } catch (e) {
      setError(errMsg(e));
    }
  }, [service.id]);

  useEffect(() => {
    void loadDeployments();
    const timer = window.setInterval(() => void loadDeployments(), 4000);
    return () => window.clearInterval(timer);
  }, [loadDeployments]);

  const loadMetrics = useCallback(async () => {
    setMetricsLoading(true);
    try {
      const [series, alertData] = await Promise.all([
        api.metrics(service.id, metricsRange),
        api.alerts(service.id),
      ]);
      setMetrics(series);
      setAlerts(alertData);
    } catch (e) {
      setError(errMsg(e));
    } finally {
      setMetricsLoading(false);
    }
  }, [service.id, metricsRange]);

  useEffect(() => {
    if (tab !== 'metrics') return;
    void loadMetrics();
    const timer = window.setInterval(() => void loadMetrics(), 30_000);
    return () => window.clearInterval(timer);
  }, [tab, loadMetrics]);

  async function addAlert() {
    setAlertBusy(true);
    setError('');
    try {
      await api.createAlert(service.id, {
        metric: alertMetric,
        threshold: alertMetric === 'DEPLOYMENT_FAILED' ? 1 : Number(alertThreshold) || 0,
        webhookUrl: alertWebhook.trim() || undefined,
        email: alertEmail.trim() || undefined,
        cooldownMinutes: Number(alertCooldown) || 15,
      });
      setAlertWebhook('');
      setAlertEmail('');
      toast('Alert rule created');
      await loadMetrics();
    } catch (e) {
      setError(errMsg(e));
    } finally {
      setAlertBusy(false);
    }
  }

  async function removeAlert(rule: AlertRule) {
    try {
      await api.deleteAlert(service.id, rule.id);
      toast('Alert rule deleted');
      await loadMetrics();
    } catch (e) {
      toast(errMsg(e), 'error');
    }
  }

  useEffect(() => {
    if (tab !== 'variables' || envText !== null) return;
    api
      .env(service.id)
      .then((map) =>
        setEnvText(
          Object.entries(map)
            .map(([k, v]) => `${k}=${v}`)
            .join('\n'),
        ),
      )
      .catch((e) => setError(errMsg(e)));
  }, [tab, envText, service.id]);

  async function saveEnv() {
    setBusy(true);
    setError('');
    try {
      const values = parseEnvLines(envText ?? '');
      await api.setEnv(service.id, values);
      toast('Variables saved — they apply on the next deploy');
      setEnvText(null);
    } catch (e) {
      setError(errMsg(e));
    } finally {
      setBusy(false);
    }
  }

  async function addDomain(e: FormEvent) {
    e.preventDefault();
    setBusy(true);
    try {
      await api.addDomain(service.id, domainName.trim());
      toast('Domain added');
      setDomainName('');
      await onChanged();
    } catch (err) {
      toast(errMsg(err), 'error');
    } finally {
      setBusy(false);
    }
  }

  async function removeDomain(domain: Domain) {
    if (!window.confirm(`Remove ${domain.hostname}?`)) return;
    try {
      await api.removeDomain(domain.id);
      await onChanged();
    } catch (e) {
      toast(errMsg(e), 'error');
    }
  }

  async function verifyDomain(domain: Domain) {
    try {
      await api.verifyDomain(domain.id);
      toast(`${domain.hostname} verified`);
      await onChanged();
    } catch (e) {
      toast(errMsg(e), 'error');
    }
  }

  async function toggleDns(domain: Domain) {
    if (dnsFor === domain.id) {
      setDnsFor(null);
      return;
    }
    try {
      setDnsData(await api.domainDns(domain.id));
      setDnsFor(domain.id);
    } catch (e) {
      toast(errMsg(e), 'error');
    }
  }

  async function rollback(dep: Deployment) {
    try {
      const next = await api.rollback(dep.id);
      toast(`Rolling back to #${dep.seq}`);
      onLogs(next.id, `${service.name} (rollback)`);
      await loadDeployments();
    } catch (e) {
      toast(errMsg(e), 'error');
    }
  }

  async function stop(dep: Deployment) {
    try {
      await api.stop(dep.id);
      toast('Deployment stopped');
      await loadDeployments();
      await onChanged();
    } catch (e) {
      toast(errMsg(e), 'error');
    }
  }

  async function redeploy() {
    try {
      const dep = await api.deploy(service.id);
      onLogs(dep.id, service.name);
      await loadDeployments();
    } catch (e) {
      toast(errMsg(e), 'error');
    }
  }

  async function toggleAutoDeploy() {
    setAutoBusy(true);
    setError('');
    try {
      const updated = await api.updateService(service.id, { autoDeploy: !service.autoDeploy });
      toast(updated.service.autoDeploy ? 'Auto deploy enabled' : 'Auto deploy disabled');
      await onChanged();
    } catch (e) {
      toast(errMsg(e), 'error');
    } finally {
      setAutoBusy(false);
    }
  }

  function copyText(text: string, what: string) {
    navigator.clipboard.writeText(text).then(
      () => toast(`${what} copied`),
      () => toast('Copy failed', 'error'),
    );
  }

  async function saveSettings() {
    setSavingSettings(true);
    setError('');
    try {
      const updated = await api.updateService(service.id, {
        port: settings.port.trim() === '' ? 0 : Number(settings.port),
        healthcheckPath: settings.healthcheckPath.trim() || '/',
        cpuLimit: Number(settings.cpuLimit) || 1,
        memoryMb: Number(settings.memoryMb) || 512,
        replicas: Number(settings.replicas) || 1,
        privateService: settings.privateService,
        exposeTcp: settings.exposeTcp,
        startCommand: settings.startCommand.trim() || undefined,
        cronExpression:
          service.kind === 'CRON' ? settings.cronExpression.trim() || undefined : undefined,
        rootDirectory: settings.rootDirectory.trim() || undefined,
        dockerfilePath: settings.dockerfilePath.trim() || undefined,
        branch: service.source === 'GIT' ? settings.branch.trim() || 'main' : undefined,
      });
      setSettings({
        port: updated.service.port ? String(updated.service.port) : '',
        healthcheckPath: updated.service.healthcheckPath ?? '/',
        cpuLimit: String(updated.service.cpuLimit ?? 1),
        memoryMb: String(updated.service.memoryMb ?? 512),
        replicas: String(updated.service.replicas ?? 1),
        privateService: updated.service.privateService,
        exposeTcp: updated.service.publicPort != null,
        startCommand: updated.service.startCommand ?? '',
        cronExpression: updated.service.cronExpression ?? '',
        rootDirectory: updated.service.rootDirectory ?? '',
        dockerfilePath: updated.service.dockerfilePath ?? '',
        branch: updated.service.branch ?? 'main',
      });
      const networkingChanged =
        updated.service.privateService !== service.privateService ||
        updated.service.publicPort !== service.publicPort ||
        updated.service.replicas !== service.replicas;
      if (networkingChanged) {
        const deployment = await api.deploy(service.id);
        onLogs(deployment.id, service.name);
        toast('Networking changed — redeploying');
      } else {
        toast('Service settings saved — they apply on the next deploy');
      }
      await onChanged();
    } catch (e) {
      setError(errMsg(e));
    } finally {
      setSavingSettings(false);
    }
  }

  async function remove() {
    if (!window.confirm(`Delete service “${service.name}”?\n\nThis permanently deletes its container, route, volumes, images and logs.`)) return;
    try {
      await api.deleteService(service.id);
      toast('Service deleted');
      onClose();
      await onChanged();
    } catch (e) {
      toast(errMsg(e), 'error');
    }
  }

  return (
    <Modal
      title={service.name}
      wide
      onClose={onClose}
      footer={
        <>
          <button className="btn btn-danger" onClick={remove}>
            Delete service
          </button>
          <span style={{ flex: 1 }} />
          <button className="btn" onClick={onClose}>
            Close
          </button>
          <button className="btn btn-primary" onClick={redeploy}>
            Deploy
          </button>
        </>
      }
    >
      <div className="row" style={{ justifyContent: 'space-between', marginBottom: 12 }}>
        <div className="row" style={{ gap: 8 }}>
          <Status status={card.latest?.status} />
          <span className="note mono">{service.source === 'IMAGE' ? service.imageRef : service.repoUrl}</span>
        </div>
      </div>

      <div className="tabs" style={{ marginBottom: 16 }}>
        {(['deployments', 'variables', 'domains', 'metrics', 'settings'] as Tab[]).map((t) => (
          <button key={t} className={`tab${tab === t ? ' active' : ''}`} onClick={() => setTab(t)}>
            {t[0].toUpperCase() + t.slice(1)}
          </button>
        ))}
      </div>

      {error && <div className="alert alert-error">{error}</div>}

      {tab === 'deployments' && (
        <div className="table-wrap">
          <table className="table">
            <thead>
              <tr>
                <th>#</th>
                <th>Status</th>
                <th>Reason</th>
                <th>Created</th>
                <th className="right">Actions</th>
              </tr>
            </thead>
            <tbody>
              {deployments.length === 0 && (
                <tr>
                  <td colSpan={5} className="muted">
                    No deployments yet — hit Deploy.
                  </td>
                </tr>
              )}
              {deployments.map((dep) => (
                <tr key={dep.id}>
                  <td className="mono">{dep.seq}</td>
                  <td>
                    <Status status={dep.status} />
                  </td>
                  <td className="muted">
                    <div>
                      {dep.reason ?? '—'}
                      {dep.commitSha && (
                        <span className="mono dim" style={{ fontSize: 11, marginLeft: 6 }}>
                          {dep.commitSha.slice(0, 7)}
                        </span>
                      )}
                    </div>
                    {dep.error && (
                      <div
                        className="tline-err"
                        style={{ fontSize: 11.5, marginTop: 2, maxWidth: 420, overflow: 'hidden', textOverflow: 'ellipsis', whiteSpace: 'nowrap' }}
                        title={dep.error}
                      >
                        {dep.error.split('\n')[0]}
                      </div>
                    )}
                  </td>
                  <td className="dim">{ago(dep.createdAt)}</td>
                  <td>
                    <div className="row" style={{ justifyContent: 'flex-end', gap: 4 }}>
                      <button className="btn btn-sm btn-ghost" onClick={() => onLogs(dep.id, `${service.name} #${dep.seq}`)}>
                        Logs
                      </button>
                      {(dep.status === 'ACTIVE' || dep.status === 'SUPERSEDED') && (
                        <button className="btn btn-sm btn-ghost" onClick={() => void rollback(dep)}>
                          Rollback
                        </button>
                      )}
                      {(dep.status === 'ACTIVE' || busyStatus(dep.status)) && (
                        <button className="btn btn-sm btn-ghost" onClick={() => void stop(dep)}>
                          Stop
                        </button>
                      )}
                    </div>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}

      {tab === 'variables' && (
        <div>
          <div className="field">
            <label>Environment variables</label>
            <textarea
              className="textarea"
              spellCheck={false}
              placeholder={'DATABASE_URL=postgres://…\nAPI_KEY=…'}
              value={envText ?? ''}
              onChange={(e) => setEnvText(e.target.value)}
            />
            <span className="field-hint">One KEY=VALUE per line. Lines starting with # are ignored.</span>
          </div>
          <button className="btn btn-primary" onClick={saveEnv} disabled={busy || envText === null}>
            {busy ? 'Saving…' : 'Save variables'}
          </button>
        </div>
      )}

      {tab === 'domains' && (
        <div>
          {service.privateService ? (
            <div className="card card-pad">
              <div className="card-title">Private service</div>
              <div className="note" style={{ marginTop: 6 }}>
                This service has no public HTTP route and cannot have domains attached. It is
                reachable from other services at{' '}
                <span className="mono">
                  {service.internalHost}:{service.port ?? 'auto'}
                </span>
                . Switch it to public in Settings if you need a URL.
              </div>
            </div>
          ) : (
            <>
          <form className="row" onSubmit={addDomain} style={{ marginBottom: 14 }}>
            <input
              className="input mono"
              placeholder="app.example.com"
              value={domainName}
              onChange={(e) => setDomainName(e.target.value)}
            />
            <button className="btn btn-primary" disabled={busy || !domainName.trim()}>
              Add domain
            </button>
          </form>

          {card.domains.length === 0 ? (
            <div className="note">No domains attached.</div>
          ) : (
            <div className="table-wrap">
              <table className="table">
                <thead>
                  <tr>
                    <th>Hostname</th>
                    <th>Type</th>
                    <th>Certificate</th>
                    <th className="right" />
                  </tr>
                </thead>
                <tbody>
                  {card.domains.map((domain) => (
                    <tr key={domain.id}>
                      <td>
                        <a className="service-link" href={publicUrl(domain.hostname)} target="_blank" rel="noreferrer">
                          {domain.hostname} ↗
                        </a>
                      </td>
                      <td className="muted">{domain.custom ? 'custom' : 'default'}</td>
                      <td>
                        <span className="chip">{certLabel(domain.certState)}</span>
                      </td>
                      <td className="right">
                        <div className="row" style={{ justifyContent: 'flex-end', gap: 4 }}>
                          <button className="btn btn-sm btn-ghost" onClick={() => void toggleDns(domain)}>
                            DNS
                          </button>
                          {domain.custom && (
                            <button className="btn btn-sm btn-ghost" onClick={() => void verifyDomain(domain)}>
                              Verify
                            </button>
                          )}
                          <button className="btn btn-sm btn-ghost" onClick={() => void removeDomain(domain)}>
                            Remove
                          </button>
                        </div>
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}

          {dnsFor && dnsData && (
            <div className="card card-pad" style={{ marginTop: 12 }}>
              <div className="card-title" style={{ marginBottom: 8 }}>
                DNS records for {dnsData.hostname}
              </div>
              <div className="kv">
                <span className="k">TXT name</span>
                <span className="v mono">{dnsData.txtName}</span>
              </div>
              <div className="kv">
                <span className="k">TXT value</span>
                <span className="v mono">{dnsData.txtValue}</span>
              </div>
              {dnsData.apex === 'true' ? (
                <div className="kv">
                  <span className="k">A record</span>
                  <span className="v mono">
                    {dnsData.aTarget
                      ? `${dnsData.aName} → ${dnsData.aTarget}`
                      : 'Set DP_INGRESS_IP to your public IPv4 address'}
                  </span>
                </div>
              ) : (
                <div className="kv">
                  <span className="k">CNAME</span>
                  <span className="v mono">
                    {dnsData.cnameName} → {dnsData.cnameTarget}
                  </span>
                </div>
              )}
              <div className="note" style={{ marginTop: 8 }}>
                Create the records, wait for propagation, then press Verify. Use the Domains page
                for live DNS checks and apex-domain handling.
              </div>
            </div>
          )}

          <div className="note" style={{ marginTop: 12 }}>
            Point a CNAME/A record at this host, then the domain is served through Traefik. Default
            domains on <span className="mono">apps.localhost</span> resolve locally.
          </div>
            </>
          )}
        </div>
      )}

      {tab === 'settings' && (
        <div>
          <div className="card" style={{ padding: 14, marginBottom: 18 }}>
            <div className="card-title">Networking</div>
            <div className="kv" style={{ marginTop: 6 }}>
              <span className="k">Internal hostname</span>
              <span className="v mono">{service.internalHost}</span>
            </div>
            <div className="kv">
              <span className="k">Internal port</span>
              <span className="v mono">{service.port ?? 'auto-detect on deploy'}</span>
            </div>
            {service.publicPort != null && (
              <div className="kv">
                <span className="k">Public TCP</span>
                <span className="v mono">
                  {window.location.hostname}:{service.publicPort}
                </span>
              </div>
            )}
            <div className="row" style={{ gap: 6, marginTop: 8 }}>
              <button
                className="btn btn-sm"
                onClick={() =>
                  copyText(
                    `${service.internalHost}:${service.port ?? ''}`,
                    'Internal hostname',
                  )
                }
              >
                Copy internal address
              </button>
              {service.publicPort != null && (
                <button
                  className="btn btn-sm"
                  onClick={() =>
                    copyText(`${window.location.hostname}:${service.publicPort}`, 'Public TCP address')
                  }
                >
                  Copy public TCP address
                </button>
              )}
            </div>

            <div className="row" style={{ alignItems: 'flex-start', gap: 10, marginTop: 14 }}>
              <input
                id="edit-private"
                type="checkbox"
                checked={settings.privateService}
                disabled={
                  service.kind === 'DATABASE' ||
                  service.kind === 'WORKER' ||
                  service.kind === 'CRON'
                }
                onChange={(e) => setSettings({ ...settings, privateService: e.target.checked })}
                style={{ marginTop: 3 }}
              />
              <label htmlFor="edit-private" style={{ fontSize: 13 }}>
                Private service
                <div className="note" style={{ marginTop: 3 }}>
                  No public HTTP route. Other services reach it at{' '}
                  <span className="mono">{service.internalHost}</span>.
                  {service.kind === 'DATABASE'
                    ? ' Databases are always private.'
                    : service.kind === 'CRON'
                      ? ' Cron jobs are always private.'
                      : ''}
                </div>
              </label>
            </div>

            {service.kind !== 'WORKER' && service.kind !== 'CRON' && (
              <div className="row" style={{ alignItems: 'flex-start', gap: 10, marginTop: 12 }}>
                <input
                  id="edit-tcp"
                  type="checkbox"
                  checked={settings.exposeTcp}
                  onChange={(e) => setSettings({ ...settings, exposeTcp: e.target.checked })}
                  style={{ marginTop: 3 }}
                />
                <label htmlFor="edit-tcp" style={{ fontSize: 13 }}>
                  Expose a host TCP port
                  <div className="note" style={{ marginTop: 3 }}>
                    Publishing a database port to the internet is risky. Open only the assigned port,
                    restrict it in your firewall, and prefer the internal hostname for app-to-database
                    traffic. TCP-exposed services restart with a short downtime.
                  </div>
                </label>
              </div>
            )}
          </div>

          {service.source === 'GIT' && (
            <div className="card" style={{ padding: 14, marginBottom: 18 }}>
              <div className="row" style={{ justifyContent: 'space-between', alignItems: 'flex-start' }}>
                <div style={{ minWidth: 0 }}>
                  <div className="card-title">Auto deploy</div>
                  <div className="note">
                    Rebuild and deploy when a commit lands on{' '}
                    <span className="mono">{service.branch ?? 'main'}</span>.
                  </div>
                </div>
                <button
                  className={`btn btn-sm ${service.autoDeploy ? 'btn-primary' : ''}`}
                  onClick={() => void toggleAutoDeploy()}
                  disabled={autoBusy}
                >
                  {autoBusy ? '…' : service.autoDeploy ? 'Enabled' : 'Disabled'}
                </button>
              </div>

              {service.autoDeploy && (
                <div style={{ marginTop: 12 }}>
                  <div className="kv">
                    <span className="k">Webhook URL</span>
                    <span className="v mono" style={{ wordBreak: 'break-all' }}>
                      {`${window.location.origin}/api/v1/hooks/github/${service.id}`}
                    </span>
                  </div>
                  <div className="row" style={{ marginBottom: 10 }}>
                    <button
                      className="btn btn-sm"
                      onClick={() =>
                        copyText(`${window.location.origin}/api/v1/hooks/github/${service.id}`, 'Webhook URL')
                      }
                    >
                      Copy URL
                    </button>
                  </div>
                  <div className="kv">
                    <span className="k">Secret</span>
                    <span className="v mono" style={{ wordBreak: 'break-all' }}>
                      {service.webhookSecret ?? '—'}
                    </span>
                  </div>
                  <div className="row" style={{ marginBottom: 10 }}>
                    <button
                      className="btn btn-sm"
                      onClick={() => copyText(service.webhookSecret ?? '', 'Secret')}
                      disabled={!service.webhookSecret}
                    >
                      Copy secret
                    </button>
                  </div>
                  <div className="note">
                    GitHub → repo Settings → Webhooks: payload URL above, content type{' '}
                    <span className="mono">application/json</span>, event <span className="mono">push</span>.
                    On localhost use a tunnel; otherwise the built-in poller checks the branch every
                    minute.
                  </div>
                  <div className="kv" style={{ marginTop: 8 }}>
                    <span className="k">Last commit</span>
                    <span className="v mono">
                      {service.lastCommitSha ? service.lastCommitSha.slice(0, 7) : '—'}
                    </span>
                  </div>
                </div>
              )}
            </div>
          )}

          {service.kind !== 'WORKER' && service.kind !== 'CRON' && (
            <div className="row">
              <div className="field" style={{ flex: 1 }}>
                <label>Container port</label>
                <input
                  className="input mono"
                  type="number"
                  min={1}
                  max={65535}
                  placeholder="auto"
                  value={settings.port}
                  onChange={(e) => setSettings({ ...settings, port: e.target.value })}
                />
                <span className="field-hint">
                  Blank = detect from the image&apos;s EXPOSE. Next.js 3000, Spring Boot 8080.
                </span>
              </div>
              <div className="field" style={{ flex: 1 }}>
                <label>Healthcheck path</label>
                <input
                  className="input mono"
                  value={settings.healthcheckPath}
                  onChange={(e) => setSettings({ ...settings, healthcheckPath: e.target.value })}
                  placeholder="/"
                />
              </div>
            </div>
          )}

          <div className="field">
            <label>Start command</label>
            <input
              className="input mono"
              placeholder={
                service.kind === 'CRON'
                  ? 'node scripts/cleanup.js'
                  : service.kind === 'WORKER'
                    ? 'node worker.js'
                    : 'optional override'
              }
              value={settings.startCommand}
              onChange={(e) => setSettings({ ...settings, startCommand: e.target.value })}
            />
            <span className="field-hint">Blank uses the image&apos;s default CMD.</span>
          </div>

          {service.kind === 'CRON' && (
            <div className="field">
              <label>Cron schedule (UTC)</label>
              <input
                className="input mono"
                placeholder="0 3 * * *"
                value={settings.cronExpression}
                onChange={(e) => setSettings({ ...settings, cronExpression: e.target.value })}
              />
              <span className="field-hint">
                Five fields: minute hour day month weekday. The container starts, runs, and exits.
              </span>
            </div>
          )}

          {service.source === 'GIT' && (
            <div className="field">
              <label>Branch</label>
              <input
                className="input mono"
                placeholder="main"
                value={settings.branch}
                onChange={(e) => setSettings({ ...settings, branch: e.target.value })}
              />
              <span className="field-hint">
                Auto-deploy polls this branch, or receives signed push webhooks.
              </span>
            </div>
          )}

          {service.source === 'GIT' && (
            <div className="row">
              <div className="field" style={{ flex: 1 }}>
                <label>Monorepo root directory</label>
                <input
                  className="input mono"
                  placeholder="apps/api"
                  value={settings.rootDirectory}
                  onChange={(e) => setSettings({ ...settings, rootDirectory: e.target.value })}
                />
              </div>
              <div className="field" style={{ flex: 1 }}>
                <label>Dockerfile path</label>
                <input
                  className="input mono"
                  placeholder="Dockerfile"
                  value={settings.dockerfilePath}
                  onChange={(e) => setSettings({ ...settings, dockerfilePath: e.target.value })}
                />
              </div>
            </div>
          )}

          <div className="row">
            <div className="field" style={{ flex: 1 }}>
              <label>CPU limit</label>
              <input
                className="input mono"
                type="number"
                step="0.1"
                min="0.1"
                value={settings.cpuLimit}
                onChange={(e) => setSettings({ ...settings, cpuLimit: e.target.value })}
              />
            </div>
            <div className="field" style={{ flex: 1 }}>
              <label>Memory (MB)</label>
              <input
                className="input mono"
                type="number"
                step="64"
                min="128"
                value={settings.memoryMb}
                onChange={(e) => setSettings({ ...settings, memoryMb: e.target.value })}
              />
            </div>
            {service.kind !== 'DATABASE' &&
              service.kind !== 'CRON' &&
              service.publicPort == null && (
                <div className="field" style={{ flex: 1 }}>
                  <label>Replicas</label>
                  <input
                    className="input mono"
                    type="number"
                    step="1"
                    min="1"
                    max="20"
                    value={settings.replicas}
                    onChange={(e) => setSettings({ ...settings, replicas: e.target.value })}
                  />
                </div>
              )}
          </div>

          <div className="note" style={{ marginTop: -6, marginBottom: 16 }}>
            Runtime sizing is protected by the platform host capacity budget and is not tied to your
            billing plan. Replicas each receive the selected CPU and memory and are load-balanced on
            the next deploy.
          </div>

          <div className="row" style={{ marginBottom: 16 }}>
            <button className="btn btn-primary" onClick={() => void saveSettings()} disabled={savingSettings}>
              {savingSettings ? 'Saving…' : 'Save settings'}
            </button>
            <span className="note">Port and health check changes apply on the next deploy.</span>
          </div>

          <div className="divider" />

          <div className="kv">
            <span className="k">Service ID</span>
            <span className="v mono">{service.id}</span>
          </div>
          <div className="kv">
            <span className="k">Source</span>
            <span className="v">{service.source}</span>
          </div>
          <div className="kv">
            <span className="k">{service.source === 'IMAGE' ? 'Image' : 'Repository'}</span>
            <span className="v mono">{service.source === 'IMAGE' ? service.imageRef : service.repoUrl}</span>
          </div>
          {service.source === 'GIT' && (
            <div className="kv">
              <span className="k">Branch</span>
              <span className="v mono">{service.branch}</span>
            </div>
          )}
          <div className="kv">
            <span className="k">Effective port</span>
            <span className="v mono">{service.port ?? 'auto-detect'}</span>
          </div>
          <div className="kv">
            <span className="k">Healthcheck</span>
            <span className="v mono">{service.healthcheckPath}</span>
          </div>
          <div className="kv">
            <span className="k">Replicas</span>
            <span className="v mono">{service.replicas}</span>
          </div>
        </div>
      )}

      {tab === 'metrics' && (
        <div>
          <div className="row" style={{ justifyContent: 'space-between', alignItems: 'center' }}>
            <div>
              <h3 className="section-title">Metrics</h3>
              <p className="section-sub">Sampled every 60 seconds. Raw samples are kept for 7 days.</p>
            </div>
            <div className="row" style={{ gap: 6 }}>
              {(['1h', '24h', '7d'] as const).map((range) => (
                <button
                  key={range}
                  className={`btn btn-sm${metricsRange === range ? ' btn-primary' : ''}`}
                  onClick={() => setMetricsRange(range)}
                >
                  {range}
                </button>
              ))}
              <button className="btn btn-sm" onClick={() => void loadMetrics()} disabled={metricsLoading}>
                {metricsLoading ? 'Loading…' : 'Refresh'}
              </button>
            </div>
          </div>

          <div className="row" style={{ gap: 12, alignItems: 'stretch', flexWrap: 'wrap', marginTop: 12 }}>
            <div style={{ flex: 1, minWidth: 260 }}>
              <Sparkline
                label="CPU"
                value={`${(metrics?.points.at(-1)?.cpuPercent ?? 0).toFixed(1)}%`}
                points={(metrics?.points ?? []).map((point) => point.cpuPercent)}
              />
            </div>
            <div style={{ flex: 1, minWidth: 260 }}>
              <Sparkline
                label="Memory"
                value={formatBytes(metrics?.points.at(-1)?.memoryBytes ?? 0)}
                points={(metrics?.points ?? []).map((point) => point.memoryBytes)}
              />
            </div>
            <div style={{ flex: 1, minWidth: 260 }}>
              <Sparkline
                label="Network"
                value={formatBytes(
                  (metrics?.points.at(-1)?.netRxBytes ?? 0) +
                    (metrics?.points.at(-1)?.netTxBytes ?? 0),
                )}
                points={(metrics?.points ?? []).map(
                  (point) => point.netRxBytes + point.netTxBytes,
                )}
              />
            </div>
          </div>

          <div className="divider" />

          <h3 className="section-title">Alert rules</h3>
          {alerts.rules.length === 0 ? (
            <p className="note">No alert rules yet.</p>
          ) : (
            <div className="table-wrap" style={{ marginBottom: 12 }}>
              <table className="table">
                <thead>
                  <tr>
                    <th>Metric</th>
                    <th>Threshold</th>
                    <th>Notify</th>
                    <th>Cooldown</th>
                    <th>Last fired</th>
                    <th />
                  </tr>
                </thead>
                <tbody>
                  {alerts.rules.map((rule) => (
                    <tr key={rule.id}>
                      <td>{rule.metric}</td>
                      <td>{rule.metric === 'DEPLOYMENT_FAILED' ? 'Any failure' : `${rule.threshold}%`}</td>
                      <td className="mono" style={{ fontSize: 11 }}>
                        {rule.webhookUrl ? 'webhook' : ''}
                        {rule.webhookUrl && rule.email ? ' + ' : ''}
                        {rule.email ? 'email' : ''}
                        {!rule.webhookUrl && !rule.email ? 'event only' : ''}
                      </td>
                      <td>{rule.cooldownMinutes}m</td>
                      <td className="dim">{rule.lastFiredAt ? ago(rule.lastFiredAt) : 'never'}</td>
                      <td className="right">
                        <button className="btn btn-sm btn-danger" onClick={() => void removeAlert(rule)}>
                          Delete
                        </button>
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}

          <div className="card card-pad" style={{ marginBottom: 14 }}>
            <div className="row" style={{ gap: 10, alignItems: 'flex-end', flexWrap: 'wrap' }}>
              <div className="field" style={{ minWidth: 170, marginBottom: 0 }}>
                <label>Metric</label>
                <select
                  className="select"
                  value={alertMetric}
                  onChange={(e) => setAlertMetric(e.target.value)}
                >
                  <option value="CPU">CPU %</option>
                  <option value="MEMORY">Memory %</option>
                  <option value="DEPLOYMENT_FAILED">Deployment failed</option>
                </select>
              </div>
              <div className="field" style={{ width: 150, marginBottom: 0 }}>
                <label>Threshold %</label>
                <input
                  className="input mono"
                  type="number"
                  min={1}
                  max={100}
                  disabled={alertMetric === 'DEPLOYMENT_FAILED'}
                  value={alertMetric === 'DEPLOYMENT_FAILED' ? '1' : alertThreshold}
                  onChange={(e) => setAlertThreshold(e.target.value)}
                />
              </div>
              <div className="field" style={{ minWidth: 220, flex: 1, marginBottom: 0 }}>
                <label>Webhook URL</label>
                <input
                  className="input mono"
                  placeholder="https://hooks.slack.com/…"
                  value={alertWebhook}
                  onChange={(e) => setAlertWebhook(e.target.value)}
                />
              </div>
              <div className="field" style={{ minWidth: 190, marginBottom: 0 }}>
                <label>Email</label>
                <input
                  className="input"
                  type="email"
                  placeholder="ops@example.com"
                  value={alertEmail}
                  onChange={(e) => setAlertEmail(e.target.value)}
                />
              </div>
              <div className="field" style={{ width: 130, marginBottom: 0 }}>
                <label>Cooldown (min)</label>
                <input
                  className="input mono"
                  type="number"
                  min={1}
                  max={1440}
                  value={alertCooldown}
                  onChange={(e) => setAlertCooldown(e.target.value)}
                />
              </div>
              <button className="btn btn-primary" disabled={alertBusy} onClick={() => void addAlert()}>
                {alertBusy ? 'Saving…' : 'Add alert'}
              </button>
            </div>
            <div className="note" style={{ marginTop: 8 }}>
              Webhook alerts are delivered first. Email requires SMTP to be configured.
              Alerts also appear in the event list below.
            </div>
          </div>

          <h3 className="section-title">Recent alerts</h3>
          {alerts.events.length === 0 ? (
            <p className="note">No alerts have fired.</p>
          ) : (
            <div className="table-wrap">
              <table className="table">
                <thead>
                  <tr>
                    <th>Time</th>
                    <th>Metric</th>
                    <th>Message</th>
                    <th>Delivered</th>
                  </tr>
                </thead>
                <tbody>
                  {alerts.events.map((event) => (
                    <tr key={event.id}>
                      <td className="dim">{ago(event.createdAt)}</td>
                      <td>{event.metric}</td>
                      <td>{event.message}</td>
                      <td>
                        <span className={`chip${event.delivered ? ' chip-ok' : ''}`}>
                          {event.delivered ? 'delivered' : 'event only'}
                        </span>
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}
        </div>
      )}
    </Modal>
  );
}
