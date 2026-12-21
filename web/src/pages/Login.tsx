import { FormEvent, useEffect, useState } from 'react';
import { Link, Navigate, useNavigate, useSearchParams } from 'react-router-dom';
import { useAuth } from '../App';
import { api, errMsg, PublicConfig } from '../api';
import { LogoMark } from '../components/LogoMark';

export default function Login() {
  const { me, signIn } = useAuth();
  const navigate = useNavigate();
  const [search] = useSearchParams();
  const plan = search.get('plan');
  const paidPlan = plan === 'hobby' || plan === 'pro' ? plan : null;
  const rawNext = search.get('next');
  const nextPath = rawNext && rawNext.startsWith('/') && !rawNext.startsWith('//') ? rawNext : null;
  const afterLogin = nextPath ?? (paidPlan ? '/billing' : '/app');
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [error, setError] = useState('');
  const [busy, setBusy] = useState(false);
  const [config, setConfig] = useState<PublicConfig | null>(null);
  const githubError = search.get('github_error');
  const googleError = search.get('google_error');

  useEffect(() => {
    api.publicConfig().then(setConfig).catch(() => undefined);
  }, []);

  if (me) return <Navigate to={afterLogin} replace />;

  async function submit(e: FormEvent) {
    e.preventDefault();
    setError('');
    setBusy(true);
    try {
      signIn(await api.login(email, password));
      navigate(afterLogin);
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
        <h1 className="auth-title">Welcome back</h1>
        <p className="auth-sub">Sign in to your deployment workspace</p>

        {(error || githubError || googleError) && (
          <div className="alert alert-error">{error || githubError || googleError}</div>
        )}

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
          <div className="field">
            <label htmlFor="password">Password</label>
            <input
              id="password"
              className="input"
              type="password"
              autoComplete="current-password"
              placeholder="••••••••"
              value={password}
              onChange={(e) => setPassword(e.target.value)}
              required
            />
          </div>
          {config?.passwordResetEnabled && (
            <div style={{ textAlign: 'right', marginTop: -6, marginBottom: 14 }}>
              <Link to="/forgot-password" style={{ fontSize: 13 }}>
                Forgot password?
              </Link>
            </div>
          )}
          <button className="btn btn-primary btn-block" disabled={busy}>
            {busy ? 'Signing in…' : 'Sign in'}
          </button>
        </form>

        {(config?.googleEnabled || config?.githubEnabled) && (
          <>
            <div className="auth-or">or</div>
            <div className="auth-providers">
              {config?.googleEnabled && (
                <a
                  className="btn btn-block"
                  href={`/api/v1/auth/google/start?returnTo=${encodeURIComponent(afterLogin)}`}
                >
                  Continue with Google
                </a>
              )}
              {config?.githubEnabled && (
                <a
                  className="btn btn-block"
                  href={`/api/v1/auth/github/start?mode=login&returnTo=${encodeURIComponent(
                    afterLogin,
                  )}`}
                >
                  Continue with GitHub
                </a>
              )}
            </div>
          </>
        )}

        <div className="auth-alt">
          {config?.signupEnabled === false ? (
            <>New accounts are invite-only. Ask your workspace owner for access.</>
          ) : (
            <>
              New to Ternzer? <Link to="/register">Create an account</Link>
            </>
          )}
        </div>
      </div>
    </div>
  );
}
