import { createContext, ReactNode, useCallback, useContext, useEffect, useState } from 'react';
import { Navigate, Outlet, Route, Routes, useLocation } from 'react-router-dom';
import { activeTeam, api, Me, setActiveTeam } from './api';
import { applySeo } from './seo';
import { AppShell } from './components/AppShell';
import Landing from './pages/Landing';
import Pricing from './pages/Pricing';
import About from './pages/About';
import Docs from './pages/Docs';
import Privacy from './pages/Privacy';
import Terms from './pages/Terms';
import Login from './pages/Login';
import Register from './pages/Register';
import ForgotPassword from './pages/ForgotPassword';
import ResetPassword from './pages/ResetPassword';
import VerifyEmail from './pages/VerifyEmail';
import Projects from './pages/Projects';
import Project from './pages/Project';
import Domains from './pages/Domains';
import Storage from './pages/Storage';
import Billing from './pages/Billing';
import TeamMembers from './pages/TeamMembers';
import AcceptInvite from './pages/AcceptInvite';
import TeamTokens from './pages/TeamTokens';
import TeamUsage from './pages/TeamUsage';
import Admin from './pages/Admin';

type AuthState = {
  me: Me | null;
  loading: boolean;
  teamId: string | null;
  platformAdmin: boolean;
  refresh: () => Promise<void>;
  setTeam: (id: string) => void;
  signIn: (me: Me) => void;
  logout: () => Promise<void>;
};

const AuthCtx = createContext<AuthState | null>(null);

export function useAuth(): AuthState {
  const ctx = useContext(AuthCtx);
  if (!ctx) throw new Error('useAuth outside provider');
  return ctx;
}

function AuthProvider({ children }: { children: ReactNode }) {
  const [me, setMe] = useState<Me | null>(null);
  const [loading, setLoading] = useState(true);
  const [teamId, setTeamId] = useState<string | null>(null);
  const [platformAdmin, setPlatformAdmin] = useState(false);

  function apply(m: Me) {
    setMe(m);
    const stored = activeTeam();
    const valid = stored && m.teams.some((t) => t.team.id === stored);
    const id = valid ? stored : (m.activeTeamId ?? m.teams[0]?.team.id ?? null);
    if (id) setActiveTeam(id);
    setTeamId(id);
  }

  const refresh = useCallback(async () => {
    try {
      apply(await api.me());
      try {
        setPlatformAdmin((await api.adminMe()).platformAdmin);
      } catch {
        setPlatformAdmin(false);
      }
    } catch {
      setMe(null);
      setPlatformAdmin(false);
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    void refresh();
  }, [refresh]);

  const signIn = (m: Me) => {
    apply(m);
    setLoading(false);
    void api.adminMe()
      .then((result) => setPlatformAdmin(result.platformAdmin))
      .catch(() => setPlatformAdmin(false));
  };

  const setTeam = (id: string) => {
    setActiveTeam(id);
    setTeamId(id);
  };

  const logout = async () => {
    await api.logout();
    setMe(null);
    setPlatformAdmin(false);
  };

  return (
    <AuthCtx.Provider value={{ me, loading, teamId, platformAdmin, refresh, setTeam, signIn, logout }}>
      {children}
    </AuthCtx.Provider>
  );
}

function SeoManager() {
  const location = useLocation();
  useEffect(() => {
    applySeo(location.pathname);
  }, [location.pathname]);
  return null;
}

function RequireAuth() {
  const { me, loading } = useAuth();
  const location = useLocation();
  if (loading) {
    return (
      <div className="splash">
        <div className="spinner" />
      </div>
    );
  }
  if (!me) return <Navigate to="/login" replace />;
  if (!me.user.emailVerifiedAt && location.pathname !== '/verify-email') {
    return <Navigate to="/verify-email" replace />;
  }
  return <Outlet />;
}

export default function App() {
  return (
    <AuthProvider>
      <SeoManager />
      <Routes>
        <Route path="/" element={<Landing />} />
        <Route path="/pricing" element={<Pricing />} />
        <Route path="/about" element={<About />} />
        <Route path="/docs" element={<Docs />} />
        <Route path="/privacy" element={<Privacy />} />
        <Route path="/terms" element={<Terms />} />
        <Route path="/login" element={<Login />} />
        <Route path="/register" element={<Register />} />
        <Route path="/forgot-password" element={<ForgotPassword />} />
        <Route path="/reset-password" element={<ResetPassword />} />
        <Route path="/verify-email" element={<VerifyEmail />} />
        <Route path="/accept-invite" element={<AcceptInvite />} />
        <Route element={<RequireAuth />}>
          <Route element={<AppShell />}>
            <Route path="/app" element={<Projects />} />
            <Route path="/project/:id" element={<Project />} />
            <Route path="/domains" element={<Domains />} />
            <Route path="/storage" element={<Storage />} />
            <Route path="/billing" element={<Billing />} />
            <Route path="/team/members" element={<TeamMembers />} />
            <Route path="/team/tokens" element={<TeamTokens />} />
            <Route path="/team/usage" element={<TeamUsage />} />
            <Route path="/admin" element={<Admin />} />
          </Route>
        </Route>
        <Route path="*" element={<Navigate to="/" replace />} />
      </Routes>
    </AuthProvider>
  );
}
