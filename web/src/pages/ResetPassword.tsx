import { FormEvent, useState } from 'react';
import { Link, useSearchParams } from 'react-router-dom';
import { api, errMsg } from '../api';
import { LogoMark } from '../components/LogoMark';

export default function ResetPassword() {
  const [search] = useSearchParams();
  const token = search.get('token') || '';
  const [password, setPassword] = useState('');
  const [confirm, setConfirm] = useState('');
  const [busy, setBusy] = useState(false);
  const [done, setDone] = useState(false);
  const [error, setError] = useState('');

  async function submit(e: FormEvent) {
    e.preventDefault();
    setError('');
    if (password !== confirm) {
      setError('Passwords do not match');
      return;
    }
    setBusy(true);
    try {
      await api.resetPassword(token, password);
      setDone(true);
    } catch (err) {
      setError(errMsg(err));
    } finally {
      setBusy(false);
    }
  }

  return (
    <div className="auth-wrap">
      <div className="auth-card">
        <div className="auth-brand">
          <LogoMark className="brand-mark" />
          <div className="brand-name">Ternzer</div>
        </div>
        <h1 className="auth-title">Choose a new password</h1>
        <p className="auth-sub">Your other sessions will be signed out after the reset.</p>

        {!token ? (
          <div className="alert alert-error" style={{ marginBottom: 14 }}>
            This reset link is missing a token. Request a new link from the{' '}
            <Link to="/forgot-password">password reset page</Link>.
          </div>
        ) : done ? (
          <>
            <div className="alert" style={{ marginBottom: 14 }}>
              Your password has been changed. You can now sign in with the new password.
            </div>
            <Link className="btn btn-primary btn-block" to="/login">
              Sign in
            </Link>
          </>
        ) : (
          <>
            {error && <div className="alert alert-error">{error}</div>}
            <form onSubmit={submit}>
              <div className="field">
                <label htmlFor="password">New password</label>
                <input
                  id="password"
                  className="input"
                  type="password"
                  autoComplete="new-password"
                  placeholder="At least 8 characters"
                  value={password}
                  onChange={(e) => setPassword(e.target.value)}
                  minLength={8}
                  required
                />
              </div>
              <div className="field">
                <label htmlFor="confirm">Confirm new password</label>
                <input
                  id="confirm"
                  className="input"
                  type="password"
                  autoComplete="new-password"
                  placeholder="Repeat the password"
                  value={confirm}
                  onChange={(e) => setConfirm(e.target.value)}
                  minLength={8}
                  required
                />
              </div>
              <button className="btn btn-primary btn-block" disabled={busy}>
                {busy ? 'Updating…' : 'Update password'}
              </button>
            </form>
          </>
        )}

        <div className="auth-alt">
          <Link to="/login">Back to sign in</Link>
        </div>
      </div>
    </div>
  );
}
