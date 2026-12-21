export type Team = { id: string; name: string; plan: string; createdAt: string };
export type TeamRef = { team: Team; role: string };
export type Me = {
  user: { id: string; email: string; name: string; emailVerifiedAt?: string | null };
  teams: TeamRef[];
  activeTeamId: string;
};
export type Project = { id: string; teamId: string; name: string; slug: string; createdAt: string };
export type Environment = { id: string; projectId: string; name: string; kind: string };
export type Service = {
  id: string;
  environmentId: string;
  name: string;
  kind: string;
  privateService: boolean;
  source: 'IMAGE' | 'GIT';
  imageRef?: string | null;
  repoUrl?: string | null;
  branch?: string | null;
  dockerfilePath?: string | null;
  rootDirectory?: string | null;
  startCommand?: string | null;
  cronExpression?: string | null;
  port?: number | null;
  publicPort?: number | null;
  internalHost: string;
  healthcheckPath: string;
  replicas: number;
  cpuLimit: number;
  memoryMb: number;
  autoDeploy: boolean;
  webhookSecret?: string | null;
  lastCommitSha?: string | null;
};
export type Deployment = {
  id: string;
  serviceId: string;
  seq: number;
  status: string;
  imageRef?: string | null;
  commitSha?: string | null;
  reason?: string | null;
  error?: string | null;
  createdAt: string;
  readyAt?: string | null;
};
export type Domain = { id: string; serviceId: string; hostname: string; custom: boolean; certState: string };
export type DomainView = {
  id: string;
  serviceId: string;
  serviceName: string;
  projectId: string;
  projectName: string;
  hostname: string;
  custom: boolean;
  certState: string;
  verifiedAt?: string | null;
  createdAt: string;
};
export type DomainTarget = {
  serviceId: string;
  serviceName: string;
  projectId: string;
  projectName: string;
  environmentId: string;
  environmentName: string;
};
export type DomainList = {
  domains: DomainView[];
  targets: DomainTarget[];
  appsDomain: string;
  ingressIp?: string | null;
};
export type DnsRecord = { type: string; name: string; value: string; ttl: number; purpose: string };
export type DnsCheck = {
  hostname: string;
  status: 'platform' | 'pending_verification' | 'pending_dns' | 'active';
  ownershipVerified: boolean;
  routingReady: boolean;
  apex: boolean;
  expectedTxtValue: string;
  foundTxt: string[];
  foundCname: string[];
  foundA: string[];
  foundAaaa: string[];
  cnameTarget: string;
  ingressIp?: string | null;
  records: DnsRecord[];
  issues: string[];
};
export type CustomPlanInfo = {
  name: string;
  priceMinor: number;
  currency: string;
  billingInterval: 'month' | 'year';
  status: 'active' | 'past_due' | 'canceled' | string;
  projectLimit: number;
  serviceLimit: number;
  bandwidthLimitBytes: number;
  domainLimit: number;
  contractStart?: string | null;
  contractEnd?: string | null;
  nextInvoiceAt?: string | null;
  invoiceNote?: string | null;
};
export type Usage = {
  plan: string;
  planName: string;
  projects: number;
  services: number;
  deployments: number;
  projectLimit: number;
  serviceLimit: number;
  bandwidthUsedBytes: number;
  bandwidthLimitBytes: number;
  bandwidthResetAt: string;
  bandwidthBlocked: boolean;
  domainLimit: number;
  customPlan?: CustomPlanInfo | null;
};
export type Plan = {
  id: string;
  name: string;
  priceMinor: number;
  usdPriceMinor: number;
  yearlyPriceMinor: number;
  yearlyUsdPriceMinor: number;
  projectLimit: number;
  serviceLimit: number;
  bandwidthLimitBytes: number;
  domainLimit: number;
  available: boolean;
  yearlyAvailable: boolean;
};
export type Billing = {
  plan: string;
  planName: string;
  status: string;
  configured: boolean;
  priceMinor: number;
  usdPriceMinor: number;
  interval: 'month' | 'year';
  currency: string;
  trialDays: number;
  currentPeriodEnd?: string | null;
  trialEnd?: string | null;
  accountTrialEndsAt?: string | null;
  cancelAtPeriodEnd: boolean;
  suspended: boolean;
  bandwidthBlocked: boolean;
  hasSubscription: boolean;
  provider: string;
  plans: Plan[];
  customPlan?: CustomPlanInfo | null;
};
export type ServiceCard = { service: Service; domains: Domain[]; latest: Deployment | null };
export type Overview = { project: Project; environments: Environment[]; services: ServiceCard[]; usage: Usage };
export type MetricPoint = {
  at: string;
  cpuPercent: number;
  memoryBytes: number;
  netRxBytes: number;
  netTxBytes: number;
};
export type MetricSeries = {
  serviceId: string;
  range: string;
  from: string;
  to: string;
  points: MetricPoint[];
};
export type AlertRule = {
  id: string;
  serviceId: string;
  metric: string;
  threshold: number;
  webhookUrl?: string | null;
  email?: string | null;
  cooldownMinutes: number;
  enabled: boolean;
  lastFiredAt?: string | null;
  createdAt: string;
};
export type AlertEvent = {
  id: number;
  ruleId?: string | null;
  serviceId: string;
  metric: string;
  message: string;
  value?: number | null;
  delivered: boolean;
  createdAt: string;
};
export type ServiceAlerts = { rules: AlertRule[]; events: AlertEvent[] };
export type StorageConnection = {
  id: string;
  name: string;
  provider: string;
  endpoint: string;
  region: string;
  bucket: string;
  accessKey: string;
  pathStyle: boolean;
  projectId: string;
  projectName: string;
  environmentId: string;
  environmentName: string;
  serviceId?: string | null;
  serviceName?: string | null;
  createdAt: string;
};
export type Member = { userId: string; name: string; email: string; role: string; joinedAt: string };
export type TeamInvitation = {
  id: string;
  email: string;
  role: string;
  invitedByEmail?: string | null;
  expiresAt: string;
  createdAt: string;
};
export type CreatedInvitation = {
  id: string;
  email: string;
  role: string;
  invitedBy?: string | null;
  expiresAt: string;
  emailSent: boolean;
  inviteUrl: string;
};
export type InvitationPreview = {
  teamName: string;
  email: string;
  role: string;
  expiresAt: string;
  valid: boolean;
};
export type AcceptedInvitation = { teamId: string; teamName: string; role: string };
export type ApiToken = { id: string; name: string; prefix: string; createdAt: string; lastUsedAt?: string | null };
export type AdminMe = { platformAdmin: boolean; email?: string | null; tokenAuth: boolean };
export type AdminTeam = {
  id: string;
  name: string;
  plan: string;
  suspended: boolean;
  customPlanName?: string | null;
  owners?: string | null;
  createdAt: string;
};
export type RuntimeNode = {
  id: string;
  name: string;
  kind?: string | null;
  kubeContext?: string | null;
  dockerHost?: string | null;
  tlsVerify: boolean;
  certPath?: string | null;
  cpuCapacity: number;
  memoryCapacityMb: number;
  state: string;
  lastHeartbeatAt?: string | null;
  lastError?: string | null;
  createdAt: string;
  updatedAt: string;
};
export type RuntimeNodeView = {
  node: RuntimeNode;
  allocatedCpu: number;
  allocatedMemoryMb: number;
  defaultNode: boolean;
};
export type PublicConfig = {
  signupEnabled: boolean;
  billingConfigured: boolean;
  passwordResetEnabled: boolean;
  emailVerificationRequired?: boolean;
  githubEnabled: boolean;
  googleEnabled: boolean;
};
export type GithubStatus = {
  configured: boolean;
  connected: boolean;
  repoAccess: boolean;
  login?: string | null;
  avatarUrl?: string | null;
};
export type GithubRepo = {
  id: number;
  name: string;
  fullName: string;
  visibilityPrivate: boolean;
  cloneUrl: string;
  htmlUrl: string;
  defaultBranch: string;
  language?: string | null;
  description?: string | null;
  updatedAt?: string | null;
  owner: string;
};
export type GithubBranch = { name: string; sha: string; protectedBranch: boolean };

const TEAM_KEY = 'dp.team';

export function activeTeam(): string | null {
  return localStorage.getItem(TEAM_KEY);
}
export function setActiveTeam(id: string) {
  localStorage.setItem(TEAM_KEY, id);
}

export function toast(message: string, kind: 'ok' | 'error' = 'ok') {
  window.dispatchEvent(new CustomEvent('dp:toast', { detail: { message, kind } }));
}

export function errMsg(e: unknown): string {
  return e instanceof Error ? e.message : String(e);
}

async function req<T>(path: string, init: RequestInit = {}): Promise<T> {
  const headers: Record<string, string> = { 'Content-Type': 'application/json' };
  const team = activeTeam();
  if (team) headers['X-Team-Id'] = team;
  const res = await fetch('/api/v1' + path, {
    credentials: 'include',
    ...init,
    headers: { ...headers, ...(init.headers as Record<string, string> | undefined) },
  });
  if (res.status === 401) {
    if (!path.startsWith('/auth/')) window.location.assign('/login');
    throw new Error('not authenticated');
  }
  if (!res.ok) {
    const payload = await res.json().catch(() => ({ error: res.statusText }));
    throw new Error(payload.error || res.statusText);
  }
  if (res.status === 204) return undefined as T;
  const text = await res.text();
  if (!text) return undefined as T;
  return JSON.parse(text) as T;
}

export const api = {
  publicConfig: () => req<PublicConfig>('/public/config'),
  me: () => req<Me>('/auth/me'),
  login: (email: string, password: string) =>
    req<Me>('/auth/login', { method: 'POST', body: JSON.stringify({ email, password }) }),
  signup: (name: string, email: string, password: string, teamName: string) =>
    req<Me>('/auth/signup', { method: 'POST', body: JSON.stringify({ name, email, password, teamName }) }),
  forgotPassword: (email: string) =>
    req<{ ok: boolean }>('/auth/forgot-password', { method: 'POST', body: JSON.stringify({ email }) }),
  resetPassword: (token: string, password: string) =>
    req<void>('/auth/reset-password', { method: 'POST', body: JSON.stringify({ token, password }) }),
  verifyEmail: (token: string) =>
    req<{ ok: boolean }>('/auth/verify-email', { method: 'POST', body: JSON.stringify({ token }) }),
  resendVerification: () =>
    req<{ ok: boolean; alreadyVerified?: boolean }>('/auth/resend-verification', { method: 'POST' }),
  logout: () => req<void>('/auth/logout', { method: 'POST' }),

  githubStatus: () => req<GithubStatus>('/github/status'),
  githubRepos: () => req<GithubRepo[]>('/github/repos'),
  githubBranches: (owner: string, repo: string) =>
    req<GithubBranch[]>(`/github/repos/${encodeURIComponent(owner)}/${encodeURIComponent(repo)}/branches`),
  disconnectGithub: () => req<void>('/github/connection', { method: 'DELETE' }),

  projects: () => req<{ project: Project; environments: Environment[] }[]>('/projects'),
  createProject: (name: string) => req<{ project: Project }>('/projects', { method: 'POST', body: JSON.stringify({ name }) }),
  deleteProject: (id: string) => req<void>(`/projects/${id}`, { method: 'DELETE' }),
  overview: (id: string) => req<Overview>(`/projects/${id}/overview`),
  createEnvironment: (projectId: string, name: string, kind: string) =>
    req<Environment>(`/projects/${projectId}/environments`, { method: 'POST', body: JSON.stringify({ name, kind }) }),

  storage: () => req<StorageConnection[]>('/storage'),
  createStorage: (body: Record<string, unknown>) =>
    req<StorageConnection>('/storage', { method: 'POST', body: JSON.stringify(body) }),
  deleteStorage: (id: string) => req<void>(`/storage/${id}`, { method: 'DELETE' }),
  linkStorage: (storageId: string, serviceId: string) =>
    req<void>(`/storage/${storageId}/link/${serviceId}`, { method: 'POST' }),
  unlinkStorage: (storageId: string, serviceId: string) =>
    req<void>(`/storage/${storageId}/link/${serviceId}`, { method: 'DELETE' }),

  createService: (body: Record<string, unknown>) =>
    req<{ service: Service; domains: Domain[] }>('/services', { method: 'POST', body: JSON.stringify(body) }),
  updateService: (id: string, body: Record<string, unknown>) =>
    req<{ service: Service; domains: Domain[] }>(`/services/${id}`, {
      method: 'PATCH',
      body: JSON.stringify(body),
    }),
  deleteService: (id: string) => req<void>(`/services/${id}`, { method: 'DELETE' }),
  env: (id: string) => req<Record<string, string>>(`/services/${id}/env`),
  setEnv: (id: string, values: Record<string, string>) =>
    req<Record<string, string>>(`/services/${id}/env`, { method: 'PUT', body: JSON.stringify(values) }),

  metrics: (serviceId: string, range: '1h' | '24h' | '7d' = '1h') =>
    req<MetricSeries>(`/services/${serviceId}/metrics?range=${range}`),
  alerts: (serviceId: string) => req<ServiceAlerts>(`/services/${serviceId}/alerts`),
  createAlert: (serviceId: string, body: Record<string, unknown>) =>
    req<AlertRule>(`/services/${serviceId}/alerts`, {
      method: 'POST',
      body: JSON.stringify(body),
    }),
  deleteAlert: (serviceId: string, ruleId: string) =>
    req<void>(`/services/${serviceId}/alerts/${ruleId}`, { method: 'DELETE' }),

  deploy: (serviceId: string, reason = 'manual deploy') =>
    req<Deployment>(`/services/${serviceId}/deployments`, { method: 'POST', body: JSON.stringify({ reason }) }),
  deployments: (serviceId: string) => req<Deployment[]>(`/services/${serviceId}/deployments?limit=25`),
  deployment: (id: string) => req<Deployment>(`/deployments/${id}`),
  stop: (id: string) => req<Deployment>(`/deployments/${id}/stop`, { method: 'POST' }),
  rollback: (id: string) => req<Deployment>(`/deployments/${id}/rollback`, { method: 'POST' }),

  domains: () => req<DomainList>('/domains'),
  addDomain: (serviceId: string, hostname: string) =>
    req<Domain>(`/services/${serviceId}/domains`, { method: 'POST', body: JSON.stringify({ hostname }) }),
  removeDomain: (id: string) => req<void>(`/domains/${id}`, { method: 'DELETE' }),
  verifyDomain: (id: string) => req<Domain>(`/domains/${id}/verify`, { method: 'POST' }),
  checkDomain: (id: string) => req<DnsCheck>(`/domains/${id}/check`, { method: 'POST' }),
  domainDns: (id: string) => req<Record<string, string>>(`/domains/${id}/dns`),

  team: (id: string) => req<{ team: Team; members: Member[]; usage: Usage; role: string }>(`/teams/${id}`),
  members: (id: string) => req<Member[]>(`/teams/${id}/members`),
  addMember: (id: string, email: string, role: string) =>
    req<Member[]>(`/teams/${id}/members`, { method: 'POST', body: JSON.stringify({ email, role }) }),
  removeMember: (id: string, userId: string) => req<void>(`/teams/${id}/members/${userId}`, { method: 'DELETE' }),
  invitations: (id: string) => req<TeamInvitation[]>(`/teams/${id}/invitations`),
  inviteMember: (id: string, email: string, role: string) =>
    req<CreatedInvitation>(`/teams/${id}/invitations`, {
      method: 'POST',
      body: JSON.stringify({ email, role }),
    }),
  cancelInvitation: (id: string, invitationId: string) =>
    req<void>(`/teams/${id}/invitations/${invitationId}`, { method: 'DELETE' }),
  invitationPreview: (token: string) =>
    req<InvitationPreview>(`/invitations/${encodeURIComponent(token)}`),
  acceptInvitation: (token: string) =>
    req<AcceptedInvitation>('/invitations/accept', {
      method: 'POST',
      body: JSON.stringify({ token }),
    }),
  usage: (id: string) => req<Usage>(`/teams/${id}/usage`),
  billing: () => req<Billing>('/billing'),
  startCheckout: (plan: string, interval: 'month' | 'year' = 'month') =>
    req<{ url: string }>(
      `/billing/checkout?plan=${encodeURIComponent(plan)}&interval=${interval}`,
      { method: 'POST' },
    ),
  billingPortal: () => req<{ url: string }>('/billing/portal', { method: 'POST' }),
  tokens: () => req<ApiToken[]>('/auth/tokens'),
  createToken: (name: string) => req<{ token: ApiToken; value: string }>('/auth/tokens', { method: 'POST', body: JSON.stringify({ name }) }),
  revokeToken: (id: string) => req<void>(`/auth/tokens/${id}`, { method: 'DELETE' }),

  adminMe: () => req<AdminMe>('/admin/me'),
  adminTeams: (query = '') =>
    req<AdminTeam[]>(`/admin/teams?query=${encodeURIComponent(query)}`),
  adminCustomPlan: (teamId: string) => req<CustomPlanInfo>(`/admin/teams/${teamId}/custom-plan`),
  adminSetCustomPlan: (teamId: string, body: Record<string, unknown>) =>
    req<CustomPlanInfo>(`/admin/teams/${teamId}/custom-plan`, {
      method: 'PUT',
      body: JSON.stringify(body),
    }),
  adminSuspendCustomPlan: (teamId: string) =>
    req<void>(`/admin/teams/${teamId}/custom-plan/suspend`, { method: 'POST' }),
  adminResumeCustomPlan: (teamId: string) =>
    req<void>(`/admin/teams/${teamId}/custom-plan/resume`, { method: 'POST' }),
  adminRemoveCustomPlan: (teamId: string) =>
    req<void>(`/admin/teams/${teamId}/custom-plan`, { method: 'DELETE' }),

  adminRuntimeNodes: () => req<RuntimeNodeView[]>('/admin/runtime-nodes'),
  adminCreateRuntimeNode: (body: Record<string, unknown>) =>
    req<RuntimeNodeView>('/admin/runtime-nodes', {
      method: 'POST',
      body: JSON.stringify(body),
    }),
  adminUpdateRuntimeNode: (id: string, body: Record<string, unknown>) =>
    req<RuntimeNodeView>(`/admin/runtime-nodes/${id}`, {
      method: 'PUT',
      body: JSON.stringify(body),
    }),
  adminDeleteRuntimeNode: (id: string) =>
    req<void>(`/admin/runtime-nodes/${id}`, { method: 'DELETE' }),
};

export function streamLogs(
  deploymentId: string,
  onLog: (line: string) => void,
  onStatus: (status: string) => void,
): () => void {
  const es = new EventSource(`/api/v1/deployments/${deploymentId}/logs/stream`);
  es.addEventListener('log', (e) => onLog((e as MessageEvent).data));
  es.addEventListener('status', (e) => {
    onStatus((e as MessageEvent).data);
    es.close();
  });
  es.onerror = () => es.close();
  return () => es.close();
}
