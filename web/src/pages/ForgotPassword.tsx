import { FormEvent, useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import { api, errMsg, PublicConfig } from '../api';
import { LogoMark } from '../components/LogoMark';

export default function ForgotPassword() {
  const [email, setEmail] = useState('');
  const [busy, setBusy] = useState(false);
  const [sent, setSent] = useState(false);
  const [error, setError] = useState('');
  const [config, setConfig] = useState<PublicConfig | null>(null);

  useEffect(() => {
    api.publicConfig().then(setConfig).catch(() => undefined);
  }, []);

  async function submit(e: FormEvent) {
    e.preventDefault();
    setError('');
    setBusy(true);
    try {
      await api.forgotPassword(email);
      setSent(true);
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
        <h1 className="auth-title">Reset your password</h1>
        <p className="auth-sub">We will email you a secure link that expires in one hour.</p>

        {config?.passwordResetEnabled === false ? (
          <div className="alert" style={{ marginBottom: 14 }}>
            Password reset is not configured on this install. Ask the workspace owner to reset
            your access, or <Link to="/login">return to sign in</Link>.
          </div>
        ) : sent ? (
          <>
            <div className="alert" style={{ marginBottom: 14 }}>
              If an account exists for <b>{email}</b>, a reset link is on its way. Check your spam
              folder if it does not arrive within a few minutes.
            </div>
            <Link className="btn btn-primary btn-block" to="/login">
              Back to sign in
            </Link>
          </>
        ) : (
          <>
            {error && <div className="alert alert-error">{error}</div>}
            <form onSubmit={submit}>
              <div className="field">
                <label htmlFor="email">Email</label>
                <input
                  id="email"
                  className="input"
                  type="email"
                  autoComplete="email"
                  placeholder="you@company.com"
                  value={email}
                  onChange={(e) => setEmail(e.target.value)}
                  required
                />
              </div>
              <button className="btn btn-primary btn-block" disabled={busy || !config}>
                {busy ? 'Sending…' : 'Send reset link'}
              </button>
            </form>
          </>
        )}

        <div className="auth-alt">
          Remembered it? <Link to="/login">Sign in</Link>
        </div>
      </div>
    </div>
  );
}
