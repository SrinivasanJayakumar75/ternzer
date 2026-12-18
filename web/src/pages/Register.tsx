import { FormEvent, useEffect, useState } from 'react';
import { Link, Navigate, useNavigate, useSearchParams } from 'react-router-dom';
import { useAuth } from '../App';
import { api, errMsg, PublicConfig } from '../api';
import { LogoMark } from '../components/LogoMark';

export default function Register() {
  const { me, signIn } = useAuth();
  const navigate = useNavigate();
  const [search] = useSearchParams();
  const plan = search.get('plan');
  const paidPlan = plan === 'hobby' || plan === 'pro' ? plan : null;
  const interval = search.get('interval') === 'year' ? 'year' : 'month';
  const [name, setName] = useState('');
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [teamName, setTeamName] = useState('');
  const [error, setError] = useState('');
  const [busy, setBusy] = useState(false);
  const [config, setConfig] = useState<PublicConfig | null>(null);

  useEffect(() => {
    api.publicConfig().then(setConfig).catch(() => undefined);
  }, []);

  if (me) return <Navigate to="/app" replace />;

  async function submit(e: FormEvent) {
    e.preventDefault();
    setError('');
    setBusy(true);
    try {
      const result = await api.signup(name, email, password, teamName);
      signIn(result);
      if (!result.user.emailVerifiedAt) {
        navigate('/verify-email');
      } else {
        navigate(paidPlan ? `/billing?interval=${interval}` : '/app');
      }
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
        <h1 className="auth-title">Create your workspace</h1>
        <p className="auth-sub">Deploy apps, databases and containers in minutes</p>

        {config?.signupEnabled === false ? (
          <div className="alert" style={{ marginBottom: 14 }}>
            New accounts are invite-only right now. Ask your workspace owner for access, or{' '}
            <Link to="/login">sign in</Link> if you already have an account.
          </div>
        ) : (
          <>
            {paidPlan && (
              <div className="alert" style={{ marginBottom: 14 }}>
                Your workspace starts with a 7-day trial, up to 3 services, and 1 GB monthly
                bandwidth. You can subscribe to{' '}
                {paidPlan === 'hobby' ? 'Hobby' : 'Pro'} monthly or yearly after the trial.
              </div>
            )}
            {config && !config.passwordResetEnabled && (
              <div className="alert" style={{ marginBottom: 14 }}>
                Email signup is temporarily unavailable because outgoing email is not configured. Use
                Google or GitHub below to create an account, or contact{' '}
                <a href="mailto:monotron@monotron.in">monotron@monotron.in</a>.
              </div>
            )}
            {error && <div className="alert alert-error">{error}</div>}

            <form
              onSubmit={submit}
              style={{ display: config && !config.passwordResetEnabled ? 'none' : undefined }}
            >
              <div className="field">
                <label htmlFor="name">Your name</label>
                <input
                  id="name"
                  className="input"
                  value={name}
                  onChange={(e) => setName(e.target.value)}
                  placeholder="Ada Lovelace"
                  required
                />
              </div>
              <div className="field">
                <label htmlFor="email">Work email</label>
                <input
                  id="email"
                  className="input"
                  type="email"
                  autoComplete="email"
                  value={email}
                  onChange={(e) => setEmail(e.target.value)}
                  placeholder="you@company.com"
                  required
                />
              </div>
              <div className="field">
                <label htmlFor="password">Password</label>
                <input
                  id="password"
                  className="input"
                  type="password"
                  autoComplete="new-password"
                  value={password}
                  onChange={(e) => setPassword(e.target.value)}
                  placeholder="At least 8 characters"
                  minLength={8}
                  required
                />
              </div>
              <div className="field">
                <label htmlFor="team">Team name</label>
                <input
                  id="team"
                  className="input"
                  value={teamName}
                  onChange={(e) => setTeamName(e.target.value)}
                  placeholder="Acme Inc (optional)"
                />
                <span className="field-hint">You can invite teammates later.</span>
              </div>
              <button className="btn btn-primary btn-block" disabled={busy}>
                {busy ? 'Creating…' : 'Create account'}
              </button>
            </form>

            {(config?.googleEnabled || config?.githubEnabled) && (
              <>
                <div className="auth-or">or</div>
                <div className="auth-providers">
                  {config?.googleEnabled && (
                    <a
                      className="btn btn-block"
                      href={`/api/v1/auth/google/start?returnTo=${encodeURIComponent('/app')}`}
                    >
                      Sign up with Google
                    </a>
                  )}
                  {config?.githubEnabled && (
                    <a
                      className="btn btn-block"
                      href={`/api/v1/auth/github/start?mode=login&returnTo=${encodeURIComponent('/app')}`}
                    >
                      Sign up with GitHub
                    </a>
                  )}
                </div>
              </>
            )}
          </>
        )}

        <div className="auth-alt">
          Already have an account? <Link to="/login">Sign in</Link>
        </div>
      </div>
    </div>
  );
}
