import { ConsoleLink } from '../components/ConsoleLink';
import { MarketingFooter, MarketingNav } from '../components/MarketingChrome';
import '../marketing.css';

function Code({ children }: { children: string }) {
  return (
    <pre className="mk-doc-code">
      <code>{children}</code>
    </pre>
  );
}

const SECTIONS = [
  {
    id: 'before-you-start',
    title: 'Before you start',
    body: (
      <>
        <p>
          You need a Ternzer account and a workspace. Sign in at the console, or ask a workspace
          owner to add you as a member. Your plan controls projects, services, and monthly
          outbound bandwidth. Custom domains are unlimited on every plan.
        </p>
        <ul>
          <li>7-day trial: 1 project, 3 services, 1 GB bandwidth/month, unlimited custom domains.</li>
          <li>Hobby: 10 projects, 7 services, 7 GB bandwidth/month, unlimited custom domains.</li>
          <li>Pro: 100 projects, 30 services, 25 GB bandwidth/month, unlimited custom domains.</li>
        </ul>
        <p>
          When the trial ends, services pause until you subscribe to Hobby, Pro, or a custom plan.
          Bandwidth resets on the 1st of each month (UTC). If a workspace reaches its monthly
          bandwidth cap, services pause until the reset or a plan upgrade. CPU and memory are
          platform runtime controls, not billing-plan limits.
        </p>
      </>
    ),
  },
  {
    id: 'create-project',
    title: 'Create a project',
    body: (
      <>
        <p>
          A project groups the services that belong together. Open the dashboard and choose{' '}
          <strong>Create project</strong>. A production environment is created for you
          automatically.
        </p>
        <p>
          Use one project per app or customer, then add services inside it. You can create more
          environments later for staging or previews.
        </p>
      </>
    ),
  },
  {
    id: 'add-service',
    title: 'Add a service',
    body: (
      <>
        <p>Open the project and choose <strong>New service</strong>. You can deploy:</p>
        <ul>
          <li><strong>Docker image</strong> — any image from a registry.</li>
          <li><strong>Git repository</strong> — Ternzer clones and builds the repo.</li>
          <li><strong>Database</strong> — a managed Postgres or MySQL preset.</li>
        </ul>
        <p>
          Give the service a name, choose the environment, and set its container port. A service is
          not live until you create a deployment.
        </p>
      </>
    ),
  },
  {
    id: 'deploy-image',
    title: 'Deploy a Docker image',
    body: (
      <>
        <p>
          Choose <strong>Docker image</strong> and enter an image reference. A simple way to test
          your setup is:
        </p>
        <Code>{`traefik/whoami`}</Code>
        <p>
          Set the container port to <strong>80</strong>. You can also deploy images such as{' '}
          <code>nginx:alpine</code>, your own registry image, or a worker image with no HTTP port.
        </p>
        <p>
          Click <strong>Deploy</strong>. Ternzer pulls the image, starts the container, waits for its
          health check, and then routes traffic.
        </p>
      </>
    ),
  },
  {
    id: 'deploy-git',
    title: 'Deploy from Git',
    body: (
      <>
        <p>
          Choose <strong>Git repository</strong>, then connect GitHub and select the repository and
          branch. You can also paste a public Git URL directly. Private GitHub repositories use
          your connected GitHub token.
        </p>
        <Code>{`https://github.com/your-user/your-app.git`}</Code>
        <p>Set these fields if your repo needs them:</p>
        <ul>
          <li><strong>Branch</strong> — usually <code>main</code> or <code>master</code>.</li>
          <li><strong>Dockerfile path</strong> — relative to the build context.</li>
          <li><strong>Root directory</strong> — the monorepo package to build.</li>
          <li><strong>Start command</strong> — optional override for the image command.</li>
        </ul>
        <p>
          If there is no Dockerfile, Ternzer detects Node, Maven, and Python projects and generates a
          build file automatically.
        </p>
      </>
    ),
  },
  {
    id: 'configure-port',
    title: 'Configure port and health',
    body: (
      <>
        <p>
          The container port is the port your app listens on inside the container. Set it explicitly
          when you know it:
        </p>
        <ul>
          <li>Next.js: <code>3000</code></li>
          <li>Spring Boot: <code>8080</code></li>
          <li>Nginx: <code>80</code></li>
        </ul>
        <p>
          Leave it blank to let Ternzer detect it from the image&apos;s <code>EXPOSE</code> line. The
          default health check path is <code>/</code>; change it to something like{' '}
          <code>/health</code> if your app exposes one.
        </p>
        <p>
          Slow-starting apps have a startup grace period. If the container needs longer, raise{' '}
          <code>DP_STARTUP_GRACE_SECONDS</code> on the server.
        </p>
      </>
    ),
  },
  {
    id: 'environment',
    title: 'Environment variables',
    body: (
      <>
        <p>
          Open the service and find <strong>Environment variables</strong>. Add one key per line,
          for example:
        </p>
        <Code>{`DATABASE_URL=postgres://user:password@db-host:5432/app
API_KEY=your-secret
NODE_ENV=production`}</Code>
        <p>
          Variables are encrypted with the server&apos;s <code>DP_SECRET_KEY</code> when that key is
          configured. After changing variables, create a new deployment so the container starts with
          the new values.
        </p>
      </>
    ),
  },
  {
    id: 'volumes',
    title: 'Persistent volumes',
    body: (
      <>
        <p>
          Use a volume when data must survive a redeploy. Add the mount path your app expects, such
          as:
        </p>
        <Code>{`/data`}</Code>
        <p>
          A volume is attached to the service and kept across deployments. Do not use a volume for
          temporary files or anything you can rebuild from source.
        </p>
      </>
    ),
  },
  {
    id: 'deploy',
    title: 'Deploy and watch logs',
    body: (
      <>
        <p>
          Click <strong>Deploy</strong>. The worker builds or pulls the image, starts a container,
          and health-checks it before moving traffic. The service page shows the build log and the
          deployment status.
        </p>
        <p>
          Use the <strong>Build</strong> and <strong>Runtime</strong> log tabs to follow a release.
          A failed health check keeps the previous release running. Once the new container is
          healthy, traffic switches to it.
        </p>
      </>
    ),
  },
  {
    id: 'domains',
    title: 'Add a domain',
    body: (
      <>
        <p>
          Every deployed web service gets a generated hostname under your apps domain. To use your
          own domain, open <strong>Domains</strong> and add the hostname.
        </p>
        <p>Ternzer shows the DNS records to create:</p>
        <ul>
          <li><strong>CNAME</strong> for a subdomain, pointing at your apps domain.</li>
          <li><strong>A</strong> for an apex domain, pointing at the server IP.</li>
          <li><strong>TXT</strong> for ownership verification.</li>
        </ul>
        <p>
          Add the records at your DNS provider, then click <strong>Check DNS</strong>. Traffic starts
          routing after verification and the certificate is issued.
        </p>
      </>
    ),
  },
  {
    id: 'rollback',
    title: 'Roll back a deployment',
    body: (
      <>
        <p>
          Every deployment is immutable and numbered. Open the service&apos;s deployment list and
          choose <strong>Rollback</strong> on a previous successful release.
        </p>
        <p>
          Rollback starts the older image again and health-checks it before routing traffic. It does
          not rebuild the old commit, so a rollback is fast.
        </p>
      </>
    ),
  },
  {
    id: 'databases',
    title: 'Create a database',
    body: (
      <>
        <p>
          Choose <strong>New service → Database</strong> and pick the Postgres or MySQL preset. The
          database is created with a private internal hostname and generated credentials.
        </p>
        <p>
          Add the connection details to your app&apos;s environment variables. Use the internal host
          shown on the database service page, not <code>localhost</code>. Databases are private by
          default.
        </p>
        <p>
          If you intentionally need external access, enable a TCP exposure and open only the
          allocated host port in your firewall. Keep <code>DP_TCP_BIND_IP=127.0.0.1</code> unless
          you really need public database access.
        </p>
      </>
    ),
  },
  {
    id: 'connect-database',
    title: 'Connect a database to your backend',
    body: (
      <>
        <p>
          Use the database&apos;s <strong>internal hostname</strong> and internal port. Open the
          database service page to copy them, then open its <strong>Environment variables</strong>{' '}
          to copy the generated database name, user, and password.
        </p>
        <p>PostgreSQL example:</p>
        <Code>{`DATABASE_URL=postgresql://ternzer:PASSWORD@dp-svc-xxxxxxxxxxxx:5432/app`}</Code>
        <p>MySQL example:</p>
        <Code>{`DATABASE_URL=mysql://ternzer:PASSWORD@dp-svc-xxxxxxxxxxxx:3306/app`}</Code>
        <p>
          Add that variable to your backend service under <strong>Environment variables</strong>,
          then redeploy the backend. Do not use <code>localhost</code>; that points at the backend
          container itself.
        </p>
        <p>Framework examples:</p>
        <ul>
          <li>
            <strong>Node.js / Prisma:</strong> read <code>process.env.DATABASE_URL</code>.
          </li>
          <li>
            <strong>Spring Boot:</strong> set <code>SPRING_DATASOURCE_URL</code>,{' '}
            <code>SPRING_DATASOURCE_USERNAME</code>, and <code>SPRING_DATASOURCE_PASSWORD</code>.
          </li>
          <li>
            <strong>Django:</strong> read <code>DB_HOST</code>, <code>DB_PORT</code>,{' '}
            <code>DB_NAME</code>, <code>DB_USER</code>, and <code>DB_PASSWORD</code>.
          </li>
          <li>
            <strong>Laravel:</strong> set <code>DB_HOST</code>, <code>DB_PORT</code>,{' '}
            <code>DB_DATABASE</code>, <code>DB_USERNAME</code>, and <code>DB_PASSWORD</code>.
          </li>
        </ul>
        <Code>{`# Spring Boot
SPRING_DATASOURCE_URL=jdbc:postgresql://dp-svc-xxxxxxxxxxxx:5432/app
SPRING_DATASOURCE_USERNAME=ternzer
SPRING_DATASOURCE_PASSWORD=your-password`}</Code>
        <p>
          If your backend runs outside Ternzer, it cannot resolve the internal hostname. Enable a
          TCP exposure for the database, use the VPS public IP and assigned port, and open that port
          in the firewall. Public database exposure is risky; prefer a backend on Ternzer, an SSH
          tunnel, or a private network.
        </p>
      </>
    ),
  },
  {
    id: 'connect-frontend',
    title: 'Connect your backend to your frontend',
    body: (
      <>
        <p>
          A browser cannot resolve Ternzer internal hostnames. The backend must have a public HTTPS
          URL before a frontend can call it. Deploy the backend as a public service, set its
          container port, add a domain, and copy the resulting URL.
        </p>
        <p>For a Vite or React frontend:</p>
        <Code>{`# .env
VITE_API_URL=https://api.example.com`}</Code>
        <Code>{`const apiUrl = import.meta.env.VITE_API_URL;
const response = await fetch(apiUrl + '/api/health');`}</Code>
        <p>
          For Next.js, use <code>NEXT_PUBLIC_API_URL</code>. For other frameworks, use the public
          backend URL in their environment configuration.
        </p>
        <p>
          If the frontend and backend are on different origins, the backend must allow the frontend
          origin with CORS. Do not use <code>*</code> when cookies are involved.
        </p>
        <Code>{`// Express
app.use(cors({
  origin: 'https://app.example.com',
  credentials: true,
}));`}</Code>
        <p>
          Same-origin is simpler and avoids CORS: serve the frontend and proxy <code>/api</code> to
          the backend from the same host. The Ternzer marketing site uses this pattern with a Vercel
          rewrite to the console API.
        </p>
        <p>
          If the backend is private, the browser cannot reach it. Make it public, or add a public
          backend/BFF that proxies the private service. Always use HTTPS for both sides; an HTTPS
          frontend cannot call an HTTP backend without a mixed-content error.
        </p>
      </>
    ),
  },
  {
    id: 'workers',
    title: 'Background workers',
    body: (
      <>
        <p>
          Workers are long-running services with no HTTP route. Create a service, choose the worker
          option, and set the <strong>start command</strong> if the image does not already run the
          consumer by default.
        </p>
        <Code>{`node dist/worker.js
# or
php artisan queue:work`}</Code>
        <p>
          Workers still get logs, environment variables, volumes, and resource limits. They do not
          need a container port or a public domain.
        </p>
      </>
    ),
  },
  {
    id: 'private-services',
    title: 'Private services',
    body: (
      <>
        <p>
          Enable <strong>Private service</strong> for internal APIs, caches, or anything that should
          not receive a public URL. The service gets an internal hostname that other services in the
          workspace can use.
        </p>
        <p>
          Private services are not exposed through Traefik. Use them with internal databases,
          workers, and service-to-service calls instead of opening a public route.
        </p>
      </>
    ),
  },
  {
    id: 'troubleshooting',
    title: 'Troubleshooting',
    body: (
      <>
        <ul>
          <li>
            <strong>Health check failed</strong> — confirm the container port and health check path.
            A Next.js app usually listens on 3000, Spring Boot on 8080.
          </li>
          <li>
            <strong>Build failed</strong> — check the Dockerfile path and root directory. For a
            monorepo, the root directory must contain the app you want to deploy.
          </li>
          <li>
            <strong>App starts slowly</strong> — increase the startup grace period or give the
            service more CPU and memory.
          </li>
          <li>
            <strong>Database connection refused</strong> — use the internal hostname and the
            credentials shown on the database page.
          </li>
          <li>
            <strong>Deployment stays queued</strong> — make sure the worker service is running and
            healthy.
          </li>
          <li>
            <strong>Domain not routing</strong> — recheck the CNAME/A and TXT records, then run the
            DNS check again.
          </li>
        </ul>
        <p>
          The <strong>Build</strong> and <strong>Runtime</strong> tabs usually show the exact error.
          Start there before changing configuration.
        </p>
      </>
    ),
  },
];

export default function Docs() {
  return (
    <div className="mk-page">
      <MarketingNav />

      <main>
        <section className="mk-legal-hero mk-docs-hero">
          <span className="mk-eyebrow">
            <span className="mk-eyebrow-dot" />
            Documentation
          </span>
          <h1>Deploy your first app.</h1>
          <p>
            A practical guide to projects, services, databases, domains, logs, and rollbacks on
            Ternzer.
          </p>
          <div className="mk-page-hero-actions">
            <ConsoleLink className="mk-btn mk-btn-primary mk-btn-lg" to="/register?plan=hobby">
              Start deploying
            </ConsoleLink>
            <a className="mk-btn mk-btn-secondary mk-btn-lg" href="#create-project">
              Quick start
            </a>
          </div>
        </section>

        <section className="mk-legal-wrap">
          <aside className="mk-legal-toc" aria-label="Documentation sections">
            <b>On this page</b>
            {SECTIONS.map((section) => (
              <a key={section.id} href={`#${section.id}`}>
                {section.title}
              </a>
            ))}
          </aside>

          <article className="mk-legal-content">
            {SECTIONS.map((section, index) => (
              <section key={section.id} id={section.id} className="mk-legal-section">
                <span className="mk-legal-number">{String(index + 1).padStart(2, '0')}</span>
                <h2>{section.title}</h2>
                {section.body}
              </section>
            ))}

            <div className="mk-legal-note">
              <strong>Tip:</strong> after changing environment variables, volumes, or the start
              command, create a new deployment so the container starts with the new configuration.
            </div>

            <div className="mk-legal-help">
              <div>
                <h3>Need a hand?</h3>
                <p>Tell us what you are deploying and where it is getting stuck.</p>
              </div>
              <a className="mk-btn mk-btn-secondary" href="mailto:contact@ternzer.com">
                contact@ternzer.com
              </a>
            </div>
          </article>
        </section>
      </main>

      <MarketingFooter />
    </div>
  );
}
