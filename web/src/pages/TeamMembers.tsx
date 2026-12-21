import { FormEvent, useCallback, useEffect, useState } from 'react';
import { useAuth } from '../App';
import { api, errMsg, Member, TeamInvitation, toast, Usage } from '../api';
import { Modal } from '../components/Modal';

export default function TeamMembers() {
  const { me, teamId } = useAuth();
  const [members, setMembers] = useState<Member[]>([]);
  const [invitations, setInvitations] = useState<TeamInvitation[]>([]);
  const [usage, setUsage] = useState<Usage | null>(null);
  const [role, setRole] = useState('');
  const [showAdd, setShowAdd] = useState(false);
  const [email, setEmail] = useState('');
  const [newRole, setNewRole] = useState('MEMBER');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const [inviteLink, setInviteLink] = useState('');

  const load = useCallback(async () => {
    if (!teamId) return;
    try {
      const view = await api.team(teamId);
      setMembers(view.members);
      setUsage(view.usage);
      setRole(view.role);
      if (view.role === 'OWNER' || view.role === 'ADMIN') {
        setInvitations(await api.invitations(teamId));
      } else {
        setInvitations([]);
      }
    } catch (e) {
      toast(errMsg(e), 'error');
    }
  }, [teamId]);

  useEffect(() => {
    void load();
  }, [load]);

  const canManage = role === 'OWNER' || role === 'ADMIN';

  async function invite(e: FormEvent) {
    e.preventDefault();
    setBusy(true);
    setError('');
    try {
      const created = await api.inviteMember(teamId!, email.trim(), newRole);
      toast(created.emailSent ? `Invitation sent to ${created.email}` : `Invitation created for ${created.email}`);
      setInviteLink(created.inviteUrl);
      setShowAdd(false);
      setEmail('');
      await load();
    } catch (err) {
      setError(errMsg(err));
    } finally {
      setBusy(false);
    }
  }

  async function cancel(invitation: TeamInvitation) {
    if (!window.confirm(`Cancel the invitation for ${invitation.email}?`)) return;
    try {
      await api.cancelInvitation(teamId!, invitation.id);
      toast('Invitation cancelled');
      await load();
    } catch (e) {
      toast(errMsg(e), 'error');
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

      {inviteLink && (
        <div className="card card-pad" style={{ marginBottom: 14 }}>
          <div className="card-title">Invitation link</div>
          <div className="note" style={{ marginBottom: 8 }}>
            Share this link if email delivery is not configured. It expires in 7 days.
          </div>
          <div className="row" style={{ gap: 8 }}>
            <input className="input mono" readOnly value={inviteLink} />
            <button
              className="btn btn-sm"
              onClick={() => {
                void navigator.clipboard?.writeText(inviteLink);
                toast('Invitation link copied');
              }}
            >
              Copy
            </button>
          </div>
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

      {canManage && invitations.length > 0 && (
        <div style={{ marginTop: 24 }}>
          <h3 className="section-title">Pending invitations</h3>
          <div className="table-wrap">
            <table className="table">
              <thead>
                <tr>
                  <th>Email</th>
                  <th>Role</th>
                  <th>Invited by</th>
                  <th>Expires</th>
                  <th className="right" />
                </tr>
              </thead>
              <tbody>
                {invitations.map((inv) => (
                  <tr key={inv.id}>
                    <td>{inv.email}</td>
                    <td>
                      <span className="chip">{inv.role.toLowerCase()}</span>
                    </td>
                    <td className="dim">{inv.invitedByEmail || '-'}</td>
                    <td className="dim">{new Date(inv.expiresAt).toLocaleDateString()}</td>
                    <td className="right">
                      <button className="btn btn-sm btn-ghost" onClick={() => void cancel(inv)}>
                        Cancel
                      </button>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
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
              <button className="btn btn-primary" onClick={invite} disabled={busy || !email.trim()}>
                {busy ? 'Sending...' : 'Send invitation'}
              </button>
            </>
          }
        >
          <form onSubmit={invite}>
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
              <span className="field-hint">
                They will receive an email invitation and can accept with an existing or new account
                using this email.
              </span>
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
