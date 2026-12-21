import { useEffect, useState } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { useAuth } from '../App';
import { api, errMsg, InvitationPreview, toast } from '../api';

export default function AcceptInvite() {
  const { me, loading, refresh } = useAuth();
  const navigate = useNavigate();
  const token = new URLSearchParams(window.location.search).get('token') ?? '';
  const [preview, setPreview] = useState<InvitationPreview | null>(null);
  const [error, setError] = useState('');
  const [busy, setBusy] = useState(false);

  useEffect(() => {
    document.title = 'Workspace invitation - Ternzer';
    if (!token) {
      setError('This invitation link is missing its token.');
      return;
    }
    api
      .invitationPreview(token)
      .then(setPreview)
      .catch((e) => setError(errMsg(e)));
  }, [token]);

  async function accept() {
    setBusy(true);
    setError('');
    try {
      const result = await api.acceptInvitation(token);
      toast(`Joined ${result.teamName}`);
      await refresh();
      navigate('/app');
    } catch (e) {
      setError(errMsg(e));
    } finally {
      setBusy(false);
    }
  }

  const emailMismatch =
    me && preview && me.user.email.trim().toLowerCase() !== preview.email.trim().toLowerCase();

  return (
    <div className="auth-wrap">
      <div className="auth-card card card-pad">
        <div className="auth-logo">Ternzer</div>
        <h1 className="auth-title">Workspace invitation</h1>
        {error && <div className="alert alert-error">{error}</div>}
        {!preview && !error && <div className="note">Loading invitation...</div>}
        {preview && (
          <>
            <div className={preview.valid ? 'alert alert-ok' : 'alert alert-error'}>
              {preview.valid
                ? `${preview.email} was invited to join ${preview.teamName} as ${preview.role.toLowerCase()}.`
                : 'This invitation has expired or was already accepted.'}
            </div>
            {preview.valid && loading && <div className="note">Checking your session...</div>}
            {preview.valid && !loading && !me && (
              <div className="note" style={{ marginBottom: 12 }}>
                Sign in or create an account with <b>{preview.email}</b>, then open this link again to
                accept.
                <div className="row" style={{ gap: 8, marginTop: 12 }}>
                  <Link
                    className="btn btn-primary"
                    to={`/login?next=${encodeURIComponent(`/accept-invite?token=${token}`)}`}
                  >
                    Sign in
                  </Link>
                  <Link
                    className="btn"
                    to={`/register?next=${encodeURIComponent(`/accept-invite?token=${token}`)}`}
                  >
                    Create account
                  </Link>
                </div>
              </div>
            )}
            {preview.valid && me && emailMismatch && (
              <div className="alert alert-error">
                You are signed in as {me.user.email}. Sign out and sign in as {preview.email} to accept
                this invitation.
              </div>
            )}
            {preview.valid && me && !emailMismatch && (
              <button className="btn btn-primary" disabled={busy} onClick={() => void accept()}>
                {busy ? 'Accepting...' : `Join ${preview.teamName}`}
              </button>
            )}
          </>
        )}
      </div>
    </div>
  );
}
