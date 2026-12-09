import { FormEvent, useCallback, useEffect, useState } from 'react';
import { useAuth } from '../App';
import { api, ApiToken, errMsg, toast } from '../api';
import { Modal } from '../components/Modal';

export default function TeamTokens() {
  const { teamId } = useAuth();
  const [tokens, setTokens] = useState<ApiToken[]>([]);
  const [showCreate, setShowCreate] = useState(false);
  const [name, setName] = useState('');
  const [created, setCreated] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const [copied, setCopied] = useState(false);

  const load = useCallback(async () => {
    try {
      setTokens(await api.tokens());
    } catch (e) {
      toast(errMsg(e), 'error');
    }
  }, []);

  useEffect(() => {
    void load();
  }, [teamId, load]);

  async function create(e: FormEvent) {
    e.preventDefault();
    setBusy(true);
    try {
      const result = await api.createToken(name.trim() || 'token');
      setCreated(result.value);
      setName('');
      setShowCreate(false);
      await load();
    } catch (err) {
      toast(errMsg(err), 'error');
    } finally {
      setBusy(false);
    }
  }

  async function revoke(token: ApiToken) {
    if (!window.confirm(`Revoke token “${token.name}”?`)) return;
    try {
      await api.revokeToken(token.id);
      toast('Token revoked');
      await load();
    } catch (e) {
      toast(errMsg(e), 'error');
    }
  }

  async function copy(value: string) {
    try {
      await navigator.clipboard.writeText(value);
      setCopied(true);
      window.setTimeout(() => setCopied(false), 1500);
    } catch {
      toast('Copy failed — select the token manually', 'error');
    }
  }

  return (
    <div className="page">
      <div className="page-head">
        <div>
          <h1 className="page-title">API tokens</h1>
          <div className="page-sub">Use tokens for the CLI and CI/CD pipelines. Scoped to this team.</div>
        </div>
        <div className="page-actions">
          <button className="btn btn-primary" onClick={() => setShowCreate(true)}>
            + New token
          </button>
        </div>
      </div>

      <div className="table-wrap">
        <table className="table">
          <thead>
            <tr>
              <th>Name</th>
              <th>Token</th>
              <th>Created</th>
              <th>Last used</th>
              <th className="right" />
            </tr>
          </thead>
          <tbody>
            {tokens.map((token) => (
              <tr key={token.id}>
                <td>{token.name}</td>
                <td className="mono dim">{token.prefix}…</td>
                <td className="dim">{new Date(token.createdAt).toLocaleDateString()}</td>
                <td className="dim">{token.lastUsedAt ? new Date(token.lastUsedAt).toLocaleString() : 'never'}</td>
                <td className="right">
                  <button className="btn btn-sm btn-ghost" onClick={() => void revoke(token)}>
                    Revoke
                  </button>
                </td>
              </tr>
            ))}
            {tokens.length === 0 && (
              <tr>
                <td colSpan={5} className="muted">
                  No tokens yet.
                </td>
              </tr>
            )}
          </tbody>
        </table>
      </div>

      <div className="card card-pad" style={{ marginTop: 18 }}>
        <div className="card-title" style={{ marginBottom: 6 }}>
          Using a token
        </div>
        <div className="note" style={{ marginBottom: 10 }}>
          Pass it as a bearer token. The token's team is used, so <span className="mono">X-Team-Id</span> is not required.
        </div>
        <pre className="copy-box" style={{ padding: 12, whiteSpace: 'pre-wrap' }}>
          {`curl -H "Authorization: Bearer dpt_…" \\
  http://localhost:8090/api/v1/projects`}
        </pre>
      </div>

      {showCreate && (
        <Modal
          title="New API token"
          onClose={() => setShowCreate(false)}
          footer={
            <>
              <button className="btn" onClick={() => setShowCreate(false)}>
                Cancel
              </button>
              <button className="btn btn-primary" onClick={create} disabled={busy}>
                {busy ? 'Creating…' : 'Create token'}
              </button>
            </>
          }
        >
          <form onSubmit={create}>
            <div className="field">
              <label>Token name</label>
              <input
                className="input"
                autoFocus
                placeholder="github-actions"
                value={name}
                onChange={(e) => setName(e.target.value)}
              />
              <span className="field-hint">Name it after where it will be used.</span>
            </div>
          </form>
        </Modal>
      )}

      {created && (
        <Modal
          title="Token created"
          onClose={() => setCreated(null)}
          footer={
            <>
              <button className="btn" onClick={() => void copy(created)}>
                {copied ? 'Copied ✓' : 'Copy token'}
              </button>
              <button className="btn btn-primary" onClick={() => setCreated(null)}>
                Done
              </button>
            </>
          }
        >
          <div className="alert alert-ok">Copy this now — it will not be shown again.</div>
          <div className="copy-box">{created}</div>
        </Modal>
      )}
    </div>
  );
}
