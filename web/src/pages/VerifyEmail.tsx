import { useCallback, useEffect, useState } from 'react';
import { Link, useSearchParams } from 'react-router-dom';
import { useAuth } from '../App';
import { api, errMsg, toast } from '../api';
import { LogoMark } from '../components/LogoMark';

export default function VerifyEmail() {
  const { me, loading, refresh, logout } = useAuth();
  const [search] = useSearchParams();
  const token = search.get('token') ?? '';
  const [status, setStatus] = useState<'idle' | 'verifying' | 'success' | 'error'>(
    token ? 'verifying' : 'idle',
  );
  const [error, setError] = useState('');
  const [resending, setResending] = useState(false);
  const [cooldown, setCooldown] = useState(0);

  useEffect(() => {
    if (!token) return;
    let alive = true;
    setStatus('verifying');
    api
      .verifyEmail(token)
      .then(async () => {
        if (!alive) return;
        setStatus('success');
        await refresh();
      })
      .catch((e) => {
        if (!alive) return;
        setStatus('error');
        setError(errMsg(e));
      });
    return () => {
      alive = false;
    };
  }, [token, refresh]);

  useEffect(() => {
    if (cooldown <= 0) return;
    const timer = window.setInterval(() => setCooldown((value) => Math.max(0, value - 1)), 1000);
    return () => window.clearInterval(timer);
  }, [cooldown]);

  const resend = useCallback(async () => {
    setResending(true);
    setError('');
    try {
      const result = await api.resendVerification();
      if (result.alreadyVerified) {
        toast('Your email is already verified');
        await refresh();
      } else {
        toast('Verification email sent');
        setCooldown(60);
      }
    } catch (e) {
      setError(errMsg(e));
    } finally {
      setResending(false);
    }
  }, [refresh]);

  if (loading) {
    return (
      <div className="splash">
        <div className="spinner" />
      </div>
    );
  }

  const verified = status === 'success' || !!me?.user.emailVerifiedAt;

  return (
    <div className="auth-wrap">
      <div className="auth-card">
        <div className="auth-brand">
          <LogoMark className="brand-mark" />
          <div className="brand-name">Ternzer</div>
        </div>

        {verified ? (
          <>
            <h1 className="auth-title">Email verified</h1>
            <p className="auth-sub">Your Ternzer account is active.</p>
            <div className="alert" style={{ marginBottom: 14 }}>
              Your email address is confirmed. You can now use projects, deployments and billing.
            </div>
            {me ? (
              <Link className="btn btn-primary btn-block" to="/app">
                Open console
              </Link>
            ) : (
              <Link className="btn btn-primary btn-block" to="/login">
                Sign in
              </Link>
            )}
          </>
        ) : status === 'verifying' ? (
          <>
            <h1 className="auth-title">Verifying your email</h1>
            <p className="auth-sub">Checking your verification link…</p>
            <div className="spinner" />
          </>
        ) : (
          <>
            <h1 className="auth-title">Verify your email</h1>
            <p className="auth-sub">
              We sent a verification link to{' '}
              {me?.user.email ? <b>{me.user.email}</b> : 'your email address'}.
            </p>

            {status === 'error' && (
              <div className="alert alert-error" style={{ marginBottom: 14 }}>
                {error || 'This verification link is invalid or has expired.'}
              </div>
            )}

            {me ? (
              <>
                <div className="alert" style={{ marginBottom: 14 }}>
                  Open the link in your inbox to activate your workspace. Check spam if it has
                  not arrived within a few minutes.
                </div>
                <button
                  className="btn btn-primary btn-block"
                  disabled={resending || cooldown > 0}
                  onClick={() => void resend()}
                >
                  {resending
                    ? 'Sending…'
                    : cooldown > 0
                      ? `Resend in ${cooldown}s`
                      : 'Resend verification email'}
                </button>
                <button
                  className="btn btn-block"
                  style={{ marginTop: 8 }}
                  onClick={() =>
                    void logout().then(() => {
                      window.location.assign('/login');
                    })
                  }
                >
                  Sign out
                </button>
              </>
            ) : (
              <div className="alert" style={{ marginBottom: 14 }}>
                Go to <Link to="/login">Sign in</Link> and use your email address to resend the
                verification link. If you opened this page from an email link, make sure the
                entire link was copied.
              </div>
            )}
          </>
        )}

        <div className="auth-alt">
          <Link to="/login">Back to sign in</Link>
        </div>
      </div>
    </div>
  );
}
