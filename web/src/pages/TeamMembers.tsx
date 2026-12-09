import { FormEvent, useCallback, useEffect, useState } from 'react';
import { useAuth } from '../App';
import { api, errMsg, Member, toast, Usage } from '../api';
import { Modal } from '../components/Modal';

export default function TeamMembers() {
  const { me, teamId } = useAuth();
  const [members, setMembers] = useState<Member[]>([]);
  const [usage, setUsage] = useState<Usage | null>(null);
  const [role, setRole] = useState('');
  const [showAdd, setShowAdd] = useState(false);
  const [email, setEmail] = useState('');
  const [newRole, setNewRole] = useState('MEMBER');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');

  const load = useCallback(async () => {
    if (!teamId) return;
    try {
      const view = await api.team(teamId);
      setMembers(view.members);
      setUsage(view.usage);
      setRole(view.role);
    } catch (e) {
      toast(errMsg(e), 'error');
    }
  }, [teamId]);

  useEffect(() => {
    void load();
  }, [load]);

  const canManage = role === 'OWNER' || role === 'ADMIN';

  async function add(e: FormEvent) {
    e.preventDefault();
    setBusy(true);
    setError('');
    try {
      setMembers(await api.addMember(teamId!, email.trim(), newRole));
      toast('Member added');
      setShowAdd(false);
      setEmail('');
    } catch (err) {
      setError(errMsg(err));
    } finally {
      setBusy(false);
    }
  }

  async function remove(member: Member) {
    if (!window.confirm(`Remove ${member.name} from this team?`)) return;
    try {
      await api.removeMember(teamId!, member.userId);
      toast('Member removed');
      await load();
    } catch (e) {
      toast(errMsg(e), 'error');
    }
  }

  return (
    <div className="page">
      <div className="page-head">
        <div>
          <h1 className="page-title">Members</h1>
          <div className="page-sub">People with access to this team's projects.</div>
        </div>
        <div className="page-actions">
          <button className="btn btn-primary" onClick={() => setShowAdd(true)} disabled={!canManage}>
            + Invite member
          </button>
        </div>
      </div>

      {!canManage && (
        <div className="note" style={{ marginBottom: 14 }}>
          Only owners and admins can invite or remove members.
        </div>
      )}

      <div className="table-wrap">
        <table className="table">
          <thead>
            <tr>
              <th>Name</th>
              <th>Email</th>
              <th>Role</th>
              <th>Joined</th>
              <th className="right" />
            </tr>
          </thead>
          <tbody>
            {members.map((member) => (
              <tr key={member.userId}>
                <td>
                  <div className="row" style={{ gap: 8 }}>
                    <div className="avatar">{member.name.slice(0, 1).toUpperCase()}</div>
                    <span>{member.name}</span>
                    {member.userId === me?.user.id && <span className="chip">you</span>}
                  </div>
                </td>
                <td className="muted">{member.email}</td>
                <td>
                  <span className={`chip${member.role === 'OWNER' ? ' chip-accent' : ''}`}>
                    {member.role.toLowerCase()}
                  </span>
                </td>
                <td className="dim">{new Date(member.joinedAt).toLocaleDateString()}</td>
                <td className="right">
                  {canManage && member.userId !== me?.user.id && (
                    <button className="btn btn-sm btn-ghost" onClick={() => void remove(member)}>
                      Remove
                    </button>
                  )}
                </td>
              </tr>
            ))}
            {members.length === 0 && (
              <tr>
                <td colSpan={5} className="muted">
                  Loading…
                </td>
              </tr>
            )}
          </tbody>
        </table>
      </div>

      {usage && (
        <div className="note" style={{ marginTop: 14 }}>
          {usage.projects} project{usage.projects === 1 ? '' : 's'} · {usage.services} service
          {usage.services === 1 ? '' : 's'} on the {usage.planName} plan.
        </div>
      )}

      {showAdd && (
        <Modal
          title="Invite a member"
          onClose={() => setShowAdd(false)}
          footer={
            <>
              <button className="btn" onClick={() => setShowAdd(false)}>
                Cancel
              </button>
              <button className="btn btn-primary" onClick={add} disabled={busy || !email.trim()}>
                {busy ? 'Adding…' : 'Add member'}
              </button>
            </>
          }
        >
          <form onSubmit={add}>
            {error && <div className="alert alert-error">{error}</div>}
            <div className="field">
              <label>Email address</label>
              <input
                className="input"
                type="email"
                autoFocus
                placeholder="teammate@company.com"
                value={email}
                onChange={(e) => setEmail(e.target.value)}
              />
              <span className="field-hint">They need an existing dp account.</span>
            </div>
            <div className="field">
              <label>Role</label>
              <select className="select" value={newRole} onChange={(e) => setNewRole(e.target.value)}>
                <option value="MEMBER">Member — deploy and manage services</option>
                <option value="ADMIN">Admin — manage members and billing</option>
                <option value="OWNER">Owner — full control</option>
              </select>
            </div>
          </form>
        </Modal>
      )}
    </div>
  );
}
