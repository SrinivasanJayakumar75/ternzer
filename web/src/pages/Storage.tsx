import { FormEvent, useCallback, useEffect, useState } from 'react';
import { useAuth } from '../App';
import {
  api,
  Environment,
  errMsg,
  Project as ProjectType,
  Service,
  StorageConnection,
  toast,
} from '../api';
import { Icon } from '../components/Icon';
import { Modal } from '../components/Modal';

type ProjectRow = { project: ProjectType; environments: Environment[] };

const PROVIDERS = ['R2', 'S3', 'MINIO', 'RAILWAY', 'OTHER'];

export default function Storage() {
  const { teamId } = useAuth();
  const [projects, setProjects] = useState<ProjectRow[]>([]);
  const [storages, setStorages] = useState<StorageConnection[]>([]);
  const [services, setServices] = useState<Record<string, Service[]>>({});
  const [loading, setLoading] = useState(true);
  const [showNew, setShowNew] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const [choice, setChoice] = useState<Record<string, string>>({});
  const [form, setForm] = useState({
    environmentId: '',
    name: '',
    provider: 'R2',
    endpoint: '',
    region: 'auto',
    bucket: '',
    accessKey: '',
    secretKey: '',
    pathStyle: true,
  });

  const environments = projects.flatMap((row) =>
    row.environments.map((environment) => ({
      ...environment,
      projectName: row.project.name,
    })),
  );

  const load = useCallback(async () => {
    try {
      const [projectRows, storageRows] = await Promise.all([api.projects(), api.storage()]);
      setProjects(projectRows);
      setStorages(storageRows);
      const grouped: Record<string, Service[]> = {};
      await Promise.all(
        projectRows.map(async (row) => {
          try {
            const overview = await api.overview(row.project.id);
            for (const card of overview.services) {
              const list = grouped[card.service.environmentId] ?? [];
              list.push(card.service);
              grouped[card.service.environmentId] = list;
            }
          } catch {
            // individual project may disappear between calls
          }
        }),
      );
      setServices(grouped);
      const firstEnvironment = projectRows[0]?.environments[0];
      if (firstEnvironment) {
        setForm((current) =>
          current.environmentId
            ? current
            : { ...current, environmentId: firstEnvironment.id },
        );
      }
    } catch (e) {
      setError(errMsg(e));
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    setLoading(true);
    void load();
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [teamId]);

  async function create(e: FormEvent) {
    e.preventDefault();
    setBusy(true);
    setError('');
    try {
      await api.createStorage({
        ...form,
        name: form.name.trim(),
        endpoint: form.endpoint.trim(),
        region: form.region.trim() || 'auto',
        bucket: form.bucket.trim(),
        accessKey: form.accessKey.trim(),
        secretKey: form.secretKey,
      });
      setShowNew(false);
      setForm((current) => ({
        ...current,
        name: '',
        endpoint: '',
        bucket: '',
        accessKey: '',
        secretKey: '',
      }));
      toast('Storage connection created');
      await load();
    } catch (err) {
      setError(errMsg(err));
    } finally {
      setBusy(false);
    }
  }

  async function link(storage: StorageConnection) {
    const serviceId = choice[storage.id];
    if (!serviceId) return;
    try {
      await api.linkStorage(storage.id, serviceId);
      toast('Storage linked. Redeploy the service to apply credentials.');
      await load();
    } catch (err) {
      toast(errMsg(err), 'error');
    }
  }

  async function unlink(storage: StorageConnection) {
    if (!storage.serviceId) return;
    try {
      await api.unlinkStorage(storage.id, storage.serviceId);
      toast('Storage unlinked');
      await load();
    } catch (err) {
      toast(errMsg(err), 'error');
    }
  }

  async function remove(storage: StorageConnection) {
    if (!window.confirm(`Delete storage connection “${storage.name}”? The bucket itself is not deleted.`)) {
      return;
    }
    try {
      await api.deleteStorage(storage.id);
      toast('Storage connection deleted');
      await load();
    } catch (err) {
      toast(errMsg(err), 'error');
    }
  }

  return (
    <div className="page">
      <div className="page-head">
        <div>
          <h1 className="page-title">Object storage</h1>
          <div className="page-sub">
            Connect an S3-compatible bucket and inject its credentials into a service.
          </div>
        </div>
        <div className="page-actions">
          <button
            className="btn"
            disabled={loading}
            onClick={() => void load()}
          >
            Refresh
          </button>
          <button className="btn btn-primary" onClick={() => setShowNew(true)} disabled={environments.length === 0}>
            <Icon name="plus" size={14} /> New connection
          </button>
        </div>
      </div>

      {error && <div className="alert alert-error">{error}</div>}

      <div className="note" style={{ marginBottom: 16 }}>
        Works with Cloudflare R2, AWS S3, Railway/Tigris, MinIO, Backblaze B2 and any
        S3-compatible endpoint. Credentials are encrypted at rest and injected only into the
        linked service at deploy time.
      </div>

      {!loading && storages.length === 0 ? (
        <div className="card card-pad">
          <h3 style={{ marginTop: 0 }}>No storage connections yet</h3>
          <p className="note">
            Create a project and environment first, then connect a bucket. A service can be linked
            to one bucket at a time.
          </p>
          <button className="btn btn-primary" onClick={() => setShowNew(true)} disabled={environments.length === 0}>
            Connect a bucket
          </button>
        </div>
      ) : (
        <div className="table-wrap">
          <table className="table">
            <thead>
              <tr>
                <th>Name</th>
                <th>Bucket</th>
                <th>Environment</th>
                <th>Linked service</th>
                <th style={{ width: 320 }}>Actions</th>
              </tr>
            </thead>
            <tbody>
              {storages.map((storage) => {
                const available = services[storage.environmentId] ?? [];
                const linked = storage.serviceId;
                return (
                  <tr key={storage.id}>
                    <td>
                      <b>{storage.name}</b>
                      <div className="note mono" style={{ fontSize: 11 }}>
                        {storage.provider} · {storage.endpoint}
                      </div>
                    </td>
                    <td className="mono">{storage.bucket}</td>
                    <td>
                      {storage.projectName} / {storage.environmentName}
                    </td>
                    <td>
                      {linked ? (
                        <span className="chip">{storage.serviceName}</span>
                      ) : (
                        <span className="note">Not linked</span>
                      )}
                    </td>
                    <td>
                      <div className="row" style={{ gap: 8, flexWrap: 'wrap' }}>
                        {!linked && available.length > 0 && (
                          <>
                            <select
                              className="select"
                              style={{ maxWidth: 170 }}
                              value={choice[storage.id] ?? ''}
                              onChange={(e) =>
                                setChoice((current) => ({ ...current, [storage.id]: e.target.value }))
                              }
                            >
                              <option value="">Choose service…</option>
                              {available.map((service) => (
                                <option key={service.id} value={service.id}>
                                  {service.name}
                                </option>
                              ))}
                            </select>
                            <button
                              className="btn btn-sm"
                              disabled={!choice[storage.id]}
                              onClick={() => void link(storage)}
                            >
                              Link
                            </button>
                          </>
                        )}
                        {linked && (
                          <button className="btn btn-sm" onClick={() => void unlink(storage)}>
                            Unlink
                          </button>
                        )}
                        <button className="btn btn-sm btn-danger" onClick={() => void remove(storage)}>
                          Delete
                        </button>
                      </div>
                    </td>
                  </tr>
                );
              })}
            </tbody>
          </table>
        </div>
      )}

      {storages.some((storage) => storage.serviceId) && (
        <div className="note" style={{ marginTop: 12 }}>
          After linking, redeploy the service. Ternzer injects{' '}
          <span className="mono">S3_ENDPOINT</span>, <span className="mono">S3_BUCKET</span>,{' '}
          <span className="mono">S3_ACCESS_KEY_ID</span>,{' '}
          <span className="mono">S3_SECRET_ACCESS_KEY</span>, and matching{' '}
          <span className="mono">AWS_*</span> variables.
        </div>
      )}

      {showNew && (
        <Modal
          title="Connect object storage"
          onClose={() => setShowNew(false)}
          footer={
            <>
              <button className="btn" onClick={() => setShowNew(false)}>
                Cancel
              </button>
              <button className="btn btn-primary" form="storage-form" disabled={busy}>
                {busy ? 'Saving…' : 'Save connection'}
              </button>
            </>
          }
        >
          <form id="storage-form" onSubmit={create}>
            {error && <div className="alert alert-error">{error}</div>}
            <div className="field">
              <label>Environment</label>
              <select
                className="select"
                value={form.environmentId}
                onChange={(e) => setForm({ ...form, environmentId: e.target.value })}
                required
              >
                <option value="">Choose an environment…</option>
                {environments.map((environment) => (
                  <option key={environment.id} value={environment.id}>
                    {environment.projectName} / {environment.name}
                  </option>
                ))}
              </select>
            </div>
            <div className="row">
              <div className="field" style={{ flex: 1 }}>
                <label>Connection name</label>
                <input
                  className="input"
                  placeholder="uploads"
                  value={form.name}
                  onChange={(e) => setForm({ ...form, name: e.target.value })}
                  required
                />
              </div>
              <div className="field" style={{ flex: 1 }}>
                <label>Provider</label>
                <select
                  className="select"
                  value={form.provider}
                  onChange={(e) => setForm({ ...form, provider: e.target.value })}
                >
                  {PROVIDERS.map((provider) => (
                    <option key={provider} value={provider}>
                      {provider}
                    </option>
                  ))}
                </select>
              </div>
            </div>
            <div className="field">
              <label>S3 endpoint</label>
              <input
                className="input mono"
                placeholder="https://<account-id>.r2.cloudflarestorage.com"
                value={form.endpoint}
                onChange={(e) => setForm({ ...form, endpoint: e.target.value })}
                required
              />
              <span className="field-hint">
                Cloudflare R2: <span className="mono">https://&lt;account-id&gt;.r2.cloudflarestorage.com</span>,
                region <span className="mono">auto</span>.
              </span>
            </div>
            <div className="row">
              <div className="field" style={{ flex: 1 }}>
                <label>Region</label>
                <input
                  className="input mono"
                  placeholder="auto"
                  value={form.region}
                  onChange={(e) => setForm({ ...form, region: e.target.value })}
                />
              </div>
              <div className="field" style={{ flex: 1 }}>
                <label>Bucket</label>
                <input
                  className="input mono"
                  placeholder="my-bucket"
                  value={form.bucket}
                  onChange={(e) => setForm({ ...form, bucket: e.target.value })}
                  required
                />
              </div>
            </div>
            <div className="field">
              <label>Access key ID</label>
              <input
                className="input mono"
                autoComplete="off"
                value={form.accessKey}
                onChange={(e) => setForm({ ...form, accessKey: e.target.value })}
                required
              />
            </div>
            <div className="field">
              <label>Secret access key</label>
              <input
                className="input mono"
                type="password"
                autoComplete="new-password"
                value={form.secretKey}
                onChange={(e) => setForm({ ...form, secretKey: e.target.value })}
                required
              />
              <span className="field-hint">
                Stored encrypted with <span className="mono">DP_SECRET_KEY</span> and never returned
                by the API.
              </span>
            </div>
            <div className="row" style={{ alignItems: 'flex-start', gap: 10 }}>
              <input
                id="path-style"
                type="checkbox"
                checked={form.pathStyle}
                onChange={(e) => setForm({ ...form, pathStyle: e.target.checked })}
                style={{ marginTop: 3 }}
              />
              <label htmlFor="path-style" style={{ fontSize: 13 }}>
                Path-style requests
                <div className="note" style={{ marginTop: 3 }}>
                  Recommended for R2 and MinIO. Turn off only if your provider requires
                  virtual-hosted-style bucket URLs.
                </div>
              </label>
            </div>
          </form>
        </Modal>
      )}
    </div>
  );
}
