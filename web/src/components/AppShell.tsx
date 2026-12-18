import { useEffect, useState } from 'react';
import { Link, NavLink, Outlet, useLocation, useNavigate } from 'react-router-dom';
import { useAuth } from '../App';
import { api, Billing } from '../api';
import { Icon } from './Icon';
import { LogoMark } from './LogoMark';

type Toast = { id: number; message: string; kind: 'ok' | 'error' };
type NavItem = { to: string; label: string; icon: string; end?: boolean };
type NavSection = { label: string; items: NavItem[] };

const NAV_SECTIONS: NavSection[] = [
  {
    label: 'Workspace',
    items: [
      { to: '/app', label: 'Projects', icon: 'grid', end: true },
      { to: '/domains', label: 'Domains', icon: 'globe' },
      { to: '/storage', label: 'Object storage', icon: 'box' },
    ],
  },
  {
    label: 'Team',
    items: [
      { to: '/team/members', label: 'Members', icon: 'users' },
      { to: '/team/tokens', label: 'API tokens', icon: 'key' },
      { to: '/team/usage', label: 'Usage', icon: 'chart' },
    ],
  },
  {
    label: 'Account',
    items: [{ to: '/billing', label: 'Billing', icon: 'card' }],
  },
];

export function AppShell() {
  const { me, teamId, setTeam, logout, platformAdmin } = useAuth();
  const [toasts, setToasts] = useState<Toast[]>([]);
  const [projectNames, setProjectNames] = useState<Record<string, string>>({});
  const [mobileNavOpen, setMobileNavOpen] = useState(false);
  const [billing, setBilling] = useState<Billing | null>(null);
  const location = useLocation();
  const navigate = useNavigate();

  useEffect(() => {
    const handler = (event: Event) => {
      const detail = (event as CustomEvent).detail as { id: string; name: string };
      setProjectNames((current) => ({ ...current, [detail.id]: detail.name }));
    };
    window.addEventListener('dp:project', handler);
    return () => window.removeEventListener('dp:project', handler);
  }, []);

  useEffect(() => {
    const handler = (event: Event) => {
      const detail = (event as CustomEvent).detail as { message: string; kind: 'ok' | 'error' };
      const id = Math.random();
      setToasts((current) => [...current, { id, ...detail }]);
      window.setTimeout(() => setToasts((current) => current.filter((t) => t.id !== id)), 4200);
    };
    window.addEventListener('dp:toast', handler);
    return () => window.removeEventListener('dp:toast', handler);
  }, []);

  useEffect(() => {
    setMobileNavOpen(false);
  }, [location.pathname]);

  useEffect(() => {
    if (!teamId) return;
    let active = true;
    const load = () => {
      api.billing()
        .then((value) => {
          if (active) setBilling(value);
        })
        .catch(() => undefined);
    };
    load();
    const timer = window.setInterval(load, 60_000);
    return () => {
      active = false;
      window.clearInterval(timer);
    };
  }, [teamId]);

  const navSections: NavSection[] = platformAdmin
    ? [
        ...NAV_SECTIONS,
        { label: 'Platform', items: [{ to: '/admin', label: 'Admin', icon: 'users' }] },
      ]
    : NAV_SECTIONS;
  const membership = me?.teams.find((t) => t.team.id === teamId);
  const team = membership?.team;
  const planLabel = team
    ? team.plan === 'trial'
      ? 'Free trial'
      : team.plan === 'expired'
        ? 'No active plan'
        : team.plan.charAt(0).toUpperCase() + team.plan.slice(1)
    : 'No active plan';
  const trialEnd = billing?.accountTrialEndsAt ? new Date(billing.accountTrialEndsAt) : null;
  const trialDaysLeft = trialEnd
    ? Math.max(0, Math.ceil((trialEnd.getTime() - Date.now()) / 86_400_000))
    : null;
  const showBandwidthBanner = !!billing?.bandwidthBlocked;
  const showTrialBanner =
    billing?.plan === 'trial' && !billing.suspended && !showBandwidthBanner && trialDaysLeft !== null;
  const showExpiredBanner =
    billing?.plan === 'expired' && !billing.suspended && !showBandwidthBanner;
  const showSuspendedBanner = !!billing?.suspended && !showBandwidthBanner;
  const initials = (me?.user.name || me?.user.email || '?')
    .split(/[\s@._-]+/)
    .filter(Boolean)
    .slice(0, 2)
    .map((p) => p[0]?.toUpperCase())
    .join('');

  const parts = location.pathname.split('/').filter(Boolean);
  const crumbs: { label: string; to?: string }[] =
    parts[0] === 'billing'
      ? [{ label: 'Billing' }]
      : parts[0] === 'admin'
        ? [{ label: 'Platform admin' }]
        : parts[0] === 'domains'
          ? [{ label: 'Domains' }]
          : parts[0] === 'storage'
            ? [{ label: 'Object storage' }]
            : [{ label: 'Projects', to: '/app' }];
  if (parts[0] === 'project') {
    crumbs.push({ label: projectNames[parts[1]] ?? 'Project' });
  } else if (parts[0] === 'team') {
    crumbs.push({ label: 'Team' });
    crumbs.push({ label: parts[1] === 'members' ? 'Members' : parts[1] === 'tokens' ? 'API tokens' : 'Usage' });
  }

  async function signOut() {
    await logout();
    navigate('/login');
  }

  return (
    <div className="aws-shell">
      {mobileNavOpen && (
        <div className="aws-menu-backdrop" onClick={() => setMobileNavOpen(false)} />
      )}

      <header className="aws-global">
        <button
          className="aws-mobile-toggle"
          onClick={() => setMobileNavOpen((value) => !value)}
          aria-label={mobileNavOpen ? 'Close console menu' : 'Open console menu'}
          aria-expanded={mobileNavOpen}
        >
          <Icon name={mobileNavOpen ? 'close' : 'menu'} size={16} />
        </button>

        <Link to="/app" className="aws-brand" aria-label="Ternzer console">
          <LogoMark className="aws-brand-mark" />
          <span className="aws-brand-text">
            Ternzer <em>Console</em>
          </span>
        </Link>

        <div className="aws-global-right">
          <span className="aws-region">
            <i /> Hosted
          </span>
          <div className="aws-account">
            <span className="aws-avatar">{initials}</span>
            <span className="aws-account-name">{me?.user.name?.split(' ')[0] ?? 'Account'}</span>
            <Icon name="chevron" size={11} />
          </div>
        </div>
      </header>

      {mobileNavOpen && (
        <div className="aws-mobile-nav">
          <div className="aws-mobile-nav-head">
            <span>Console menu</span>
            <button onClick={() => setMobileNavOpen(false)} aria-label="Close console menu">
              <Icon name="close" size={14} />
            </button>
          </div>

          <div className="aws-team-switch">
            <span>Current workspace</span>
            <select value={teamId ?? ''} onChange={(e) => setTeam(e.target.value)} aria-label="Team">
              {me?.teams.map((t) => (
                <option key={t.team.id} value={t.team.id}>
                  {t.team.name}
                </option>
              ))}
            </select>
          </div>

          <nav className="aws-nav" aria-label="Mobile console">
            {navSections.map((section) => (
              <div key={section.label} className="aws-nav-group">
                <div className="aws-nav-label">{section.label}</div>
                {section.items.map((item) => (
                  <NavLink
                    key={item.to}
                    to={item.to}
                    end={item.end}
                    onClick={() => setMobileNavOpen(false)}
                    className={({ isActive }) => (isActive ? 'active' : undefined)}
                  >
                    <span className="aws-nav-icon">
                      <Icon name={item.icon} size={15} />
                    </span>
                    <span>{item.label}</span>
                  </NavLink>
                ))}
              </div>
            ))}
          </nav>

          <div className="aws-side-bottom">
            <Link to="/billing" className="aws-plan-card" onClick={() => setMobileNavOpen(false)}>
              <div>
                <span className="aws-plan-label">{planLabel} plan</span>
                <b>{team?.plan === 'expired' ? 'Choose a plan to deploy' : 'Workspace capacity'}</b>
                <em>{team?.plan === 'expired' ? 'Hobby, Pro, or custom' : 'Limits and invoices'}</em>
              </div>
              <span className="aws-plan-link">View plan →</span>
            </Link>
            <div className="aws-user-row">
              <span className="aws-avatar">{initials}</span>
              <div>
                <b>{me?.user.name}</b>
                <span>{me?.user.email}</span>
              </div>
              <button className="aws-signout" title="Sign out" onClick={signOut}>
                ⏻
              </button>
            </div>
          </div>
        </div>
      )}

      <div className="aws-layout">
        <aside className="aws-side">
          <div className="aws-team-switch">
            <span>Current workspace</span>
            <select value={teamId ?? ''} onChange={(e) => setTeam(e.target.value)} aria-label="Team">
              {me?.teams.map((t) => (
                <option key={t.team.id} value={t.team.id}>
                  {t.team.name}
                </option>
              ))}
            </select>
          </div>

          <nav className="aws-nav" aria-label="Console">
            {navSections.map((section) => (
              <div key={section.label} className="aws-nav-group">
                <div className="aws-nav-label">{section.label}</div>
                {section.items.map((item) => (
                  <NavLink
                    key={item.to}
                    to={item.to}
                    end={item.end}
                    className={({ isActive }) => (isActive ? 'active' : undefined)}
                  >
                    <span className="aws-nav-icon">
                      <Icon name={item.icon} size={15} />
                    </span>
                    <span>{item.label}</span>
                  </NavLink>
                ))}
              </div>
            ))}
          </nav>

          <div className="aws-side-bottom">
            {location.pathname !== '/billing' && (
              <Link to="/billing" className="aws-plan-card">
                <div>
                  <span className="aws-plan-label">{planLabel} plan</span>
                  <b>{team?.plan === 'expired' ? 'Choose a plan to deploy' : 'Workspace capacity'}</b>
                  <em>{team?.plan === 'expired' ? 'Hobby, Pro, or custom' : 'Limits and invoices'}</em>
                </div>
                <span className="aws-plan-link">View plan →</span>
              </Link>
            )}
            <div className="aws-user-row">
              <span className="aws-avatar">{initials}</span>
              <div>
                <b>{me?.user.name}</b>
                <span>{me?.user.email}</span>
              </div>
              <button className="aws-signout" title="Sign out" onClick={signOut}>
                ⏻
              </button>
            </div>
          </div>
        </aside>

        <div className="aws-work">
          <div className="aws-contextbar">
            <div className="aws-crumbs">
              <Link to="/app" className="aws-home" aria-label="Console home">
                <Icon name="home" size={14} />
              </Link>
              {crumbs.map((crumb, index) => (
                <span key={`${crumb.label}-${index}`} className="aws-crumb">
                  {index > 0 && <span className="aws-crumb-sep">/</span>}
                  {crumb.to ? <Link to={crumb.to}>{crumb.label}</Link> : <span>{crumb.label}</span>}
                </span>
              ))}
            </div>
            <div className="aws-context-right">
              <span className="aws-live-chip">
                <i /> Live workspace
              </span>
              <span className="aws-context-plan">
                {planLabel} plan · {membership?.role.toLowerCase()}
              </span>
            </div>
          </div>

          {(showTrialBanner || showSuspendedBanner || showBandwidthBanner || showExpiredBanner) && (
            <div className={`trial-banner${showSuspendedBanner || showBandwidthBanner || showExpiredBanner ? ' trial-banner-urgent' : ''}`}>
              <span>
                {showBandwidthBanner
                  ? 'Monthly bandwidth limit reached. Services are paused until the next monthly reset or a plan upgrade.'
                  : showSuspendedBanner
                    ? 'Your trial has ended. Subscribe to restart your services.'
                    : showExpiredBanner
                      ? 'Your workspace has no active plan. Choose Hobby or Pro to resume deploying.'
                      : `Free trial: ${trialDaysLeft} ${trialDaysLeft === 1 ? 'day' : 'days'} left. You can run up to 3 services with 1 GB bandwidth.`}
              </span>
              <Link to="/billing">
                {showBandwidthBanner ? 'Upgrade plan' : showSuspendedBanner || showExpiredBanner ? 'View plans' : 'View plans'}
              </Link>
            </div>
          )}

          <main className="aws-main">
            <Outlet />
          </main>
        </div>
      </div>

      <div className="toasts">
        {toasts.map((t) => (
          <div key={t.id} className={`toast${t.kind === 'error' ? ' error' : ''}`}>
            {t.message}
          </div>
        ))}
      </div>
    </div>
  );
}
