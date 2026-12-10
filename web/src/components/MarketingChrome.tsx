import { useEffect, useState } from 'react';
import { Link, useLocation } from 'react-router-dom';
import { useAuth } from '../App';
import { ConsoleLink } from './ConsoleLink';
import { LogoMark } from './LogoMark';

function MenuIcon({ open }: { open: boolean }) {
  return (
    <svg viewBox="0 0 20 20" width="18" height="18" fill="none" stroke="currentColor" strokeWidth="1.8" strokeLinecap="round" aria-hidden="true">
      {open ? (
        <>
          <path d="m4.5 4.5 11 11" />
          <path d="m15.5 4.5-11 11" />
        </>
      ) : (
        <>
          <path d="M3.5 6h13" />
          <path d="M3.5 10h13" />
          <path d="M3.5 14h13" />
        </>
      )}
    </svg>
  );
}

export function MarketingNav() {
  const { me } = useAuth();
  const location = useLocation();
  const [open, setOpen] = useState(false);
  const home = location.pathname === '/';
  const hash = (id: string) => (home ? `#${id}` : `/#${id}`);

  useEffect(() => {
    setOpen(false);
  }, [location.pathname, location.hash]);

  return (
    <header className="mk-nav-wrap">
      <div className="mk-nav">
        <Link to="/" className="mk-brand" aria-label="Ternzer home">
          <LogoMark className="mk-mark" />
          <span className="mk-brand-text">Ternzer</span>
        </Link>

        <nav className="mk-nav-links" aria-label="Primary">
          <a href={hash('product')}>Product</a>
          <a href={hash('solutions')}>Solutions</a>
          <Link to="/pricing">Pricing</Link>
          <Link to="/docs">Docs</Link>
          <Link to="/about">About</Link>
        </nav>

        <div className="mk-nav-actions">
          <ConsoleLink className="mk-nav-signin" to={me ? '/app' : '/login'}>
            {me ? 'Dashboard' : 'Sign in'}
          </ConsoleLink>
          <ConsoleLink className="mk-nav-cta" to={me ? '/app' : '/register?plan=hobby'}>
            {me ? 'Open console' : 'Start free trial'}
          </ConsoleLink>
          <button
            className="mk-nav-toggle"
            aria-label={open ? 'Close menu' : 'Open menu'}
            aria-expanded={open}
            onClick={() => setOpen((value) => !value)}
          >
            <MenuIcon open={open} />
          </button>
        </div>
      </div>

      {open && (
        <div className="mk-mobile">
          <a href={hash('product')}>Product</a>
          <a href={hash('solutions')}>Solutions</a>
          <Link to="/pricing">Pricing</Link>
          <Link to="/docs">Docs</Link>
          <Link to="/about">About</Link>
          <div className="mk-mobile-actions">
            <ConsoleLink to={me ? '/app' : '/login'}>{me ? 'Dashboard' : 'Sign in'}</ConsoleLink>
            <ConsoleLink className="mk-nav-cta" to={me ? '/app' : '/register?plan=hobby'}>
              {me ? 'Open console' : 'Start free trial'}
            </ConsoleLink>
          </div>
        </div>
      )}
    </header>
  );
}

export function MarketingFooter() {
  const { me } = useAuth();
  return (
    <footer className="mk-footer">
      <div className="mk-footer-top">
        <div className="mk-footer-brand">
          <Link to="/" className="mk-brand">
            <LogoMark className="mk-mark" />
            <span className="mk-brand-text">Ternzer</span>
          </Link>
          <p>Deploy anything. Keep control of everything.</p>
          <span className="mk-footer-made">Self-hosted · Built for the long run</span>
        </div>

        <div className="mk-footer-grid">
          <div className="mk-footer-col">
            <h4>Product</h4>
            <a href="/#product">Features</a>
            <a href="/#solutions">Solutions</a>
            <a href="/#how">How it works</a>
            <Link to="/pricing">Pricing</Link>
            <Link to="/docs">Docs</Link>
          </div>
          <div className="mk-footer-col">
            <h4>Company</h4>
            <Link to="/about">About</Link>
            <a href="/#faq">FAQ</a>
            <a href="mailto:monotron@monotron.in">Contact</a>
            <Link to="/#product">Security</Link>
          </div>
          <div className="mk-footer-col">
            <h4>Legal</h4>
            <Link to="/privacy">Privacy policy</Link>
            <Link to="/terms">Terms of service</Link>
            <Link to="/pricing">Plans and billing</Link>
          </div>
          <div className="mk-footer-col">
            <h4>Account</h4>
            {me ? (
              <>
                <ConsoleLink to="/app">Dashboard</ConsoleLink>
                <ConsoleLink to="/billing">Billing</ConsoleLink>
                <ConsoleLink to="/team/members">Team</ConsoleLink>
              </>
            ) : (
              <>
                <ConsoleLink to="/login">Sign in</ConsoleLink>
                <ConsoleLink to="/register">Create account</ConsoleLink>
                <ConsoleLink to="/register?plan=hobby">Start free trial</ConsoleLink>
              </>
            )}
          </div>
        </div>
      </div>

      <div className="mk-footer-wordmark" aria-hidden="true">
        Ternzer
      </div>

      <div className="mk-footer-bottom">
        <span>Payments by Polar · © {new Date().getFullYear()} Ternzer</span>
        <span className="mk-footer-bottom-links">
          <Link to="/privacy">Privacy</Link>
          <Link to="/terms">Terms</Link>
        </span>
      </div>
    </footer>
  );
}
