import { LegalPage } from '../components/LegalPage';
import { Link } from 'react-router-dom';
import '../marketing.css';

export default function Privacy() {
  return (
    <LegalPage
      eyebrow="Legal"
      title="Privacy Policy"
      intro="This policy explains what information Ternzer collects, why we collect it, and the choices you have. It applies to the Ternzer website, dashboard, API, and hosted deployment platform."
      updated="17 December 2026"
      sections={[
        {
          id: 'overview',
          title: 'Overview',
          body: (
            <>
              <p>
                Ternzer is a hosted deployment platform operated by Ternzer. We process account,
                workspace, billing, and usage data to provide the service. You control the code,
                data, and content you deploy; we process that content on your instructions to build,
                host, and run your services.
              </p>
              <p>
                This policy explains what information we collect, why we collect it, and the choices
                you have when you use the Ternzer website, dashboard, API, CLI, and deployment
                platform.
              </p>
            </>
          ),
        },
        {
          id: 'information-we-collect',
          title: 'Information we collect',
          body: (
            <>
              <p>Depending on how you use Ternzer, we may process:</p>
              <ul>
                <li>
                  <strong>Account information:</strong> name, email address, password hash, session
                  records, team membership, roles, and authentication provider identifiers.
                </li>
                <li>
                  <strong>GitHub information:</strong> if you connect GitHub, your GitHub user ID,
                  login, avatar, email addresses returned by GitHub, repository names, branches, and
                  an encrypted access token used to clone repositories you choose.
                </li>
                <li>
                  <strong>Workspace and deployment data:</strong> project names, service
                  configuration, environment variable keys and values, deployment history, logs,
                  domains, health-check results, resource settings, and usage totals.
                </li>
                <li>
                  <strong>Billing information:</strong> plan, subscription status, trial dates,
                  invoice identifiers, and customer portal identifiers. Card details are handled by
                  Polar and are not stored by Ternzer.
                </li>
                <li>
                  <strong>Technical information:</strong> IP address, browser and device information,
                  request timestamps, error diagnostics, and security events such as failed sign-ins.
                </li>
                <li>
                  <strong>Communications:</strong> messages you send to support or legal contacts and
                  related correspondence.
                </li>
              </ul>
            </>
          ),
        },
        {
          id: 'how-we-use-information',
          title: 'How we use information',
          body: (
            <>
              <p>We use information to:</p>
              <ul>
                <li>Create and secure accounts, teams, and sessions.</li>
                <li>Build, deploy, route, monitor, and roll back your services.</li>
                <li>Enforce plan limits, calculate usage, and manage subscriptions.</li>
                <li>Provide logs, health checks, domains, SSL, and support.</li>
                <li>Detect abuse, investigate security incidents, and protect the platform.</li>
                <li>Send transactional messages such as password resets, invites, and billing notices.</li>
                <li>Improve reliability and understand aggregate product usage.</li>
                <li>Comply with legal obligations and enforce our agreements.</li>
              </ul>
              <p>
                We do not sell personal information, and we do not use customer application data for
                advertising.
              </p>
            </>
          ),
        },
        {
          id: 'legal-bases',
          title: 'Legal bases for processing',
          body: (
            <>
              <p>
                Where data protection law requires a legal basis, we rely on one or more of the
                following:
              </p>
              <ul>
                <li>
                  <strong>Contract:</strong> processing needed to provide the service you or your
                  organisation requested.
                </li>
                <li>
                  <strong>Legitimate interests:</strong> securing, operating, and improving the
                  platform in ways that do not override your rights.
                </li>
                <li>
                  <strong>Consent:</strong> where we ask for permission, such as optional product
                  communications. You can withdraw consent at any time.
                </li>
                <li>
                  <strong>Legal obligation:</strong> processing needed to comply with applicable law,
                  tax, accounting, or valid legal requests.
                </li>
              </ul>
            </>
          ),
        },
        {
          id: 'sharing',
          title: 'Sharing and third parties',
          body: (
            <>
              <p>
                We share information only as needed to operate Ternzer, with appropriate safeguards:
              </p>
              <ul>
                <li>
                  <strong>GitHub:</strong> for OAuth sign-in, repository access, and webhooks you
                  configure.
                </li>
                <li>
                  <strong>Polar:</strong> for checkout, subscriptions, taxes, invoices, and the
                  customer billing portal.
                </li>
                <li>
                  <strong>Email providers:</strong> for transactional email such as password resets,
                  invitations, and billing notices.
                </li>
                <li>
                  <strong>Infrastructure providers:</strong> for hosting, storage, backups, logging,
                  and security if you use our hosted service.
                </li>
                <li>
                  <strong>Professional advisers and authorities:</strong> where required by law, valid
                  legal process, or to protect rights and safety.
                </li>
                <li>
                  <strong>Successors:</strong> in connection with a merger, acquisition, or transfer of
                  the service, subject to this policy.
                </li>
              </ul>
              <p>
                We require service providers to process data only for the purposes described in this
                policy and to protect it with appropriate safeguards.
              </p>
            </>
          ),
        },
        {
          id: 'retention',
          title: 'Data retention',
          body: (
            <>
              <p>
                We retain information for as long as needed to provide the service, meet legal
                obligations, resolve disputes, and enforce agreements. Retention periods vary by data
                type:
              </p>
              <ul>
                <li>Account and team records are kept while the account is active and for a reasonable period afterward.</li>
                <li>Deployment logs and build records are kept according to the workspace&apos;s retention settings and operational needs.</li>
                <li>Billing records are kept as required by tax and accounting law.</li>
                <li>Security and audit logs may be kept longer to investigate abuse or incidents.</li>
              </ul>
              <p>
                When data is no longer needed, we delete it or aggregate it so it can no longer identify
                you. Backups may retain copies for a limited period before rotation.
              </p>
            </>
          ),
        },
        {
          id: 'security',
          title: 'Security',
          body: (
            <>
              <p>
                We use technical and organisational measures designed to protect information, including
                encrypted GitHub tokens, hashed passwords, signed sessions, access controls, and
                rate-limited authentication. No system is completely secure, and we cannot guarantee
                absolute security.
              </p>
              <p>
                You are responsible for keeping account credentials and API tokens confidential, using
                strong passwords, and promptly removing access for people who should no longer have it.
              </p>
            </>
          ),
        },
        {
          id: 'your-rights',
          title: 'Your rights',
          body: (
            <>
              <p>
                Depending on your location, you may have the right to access, correct, delete, restrict,
                or object to processing of your personal information, and to request portability. You
                may also withdraw consent where processing is based on consent.
              </p>
              <p>
                To make a request, contact <a href="mailto:monotron@monotron.in">monotron@monotron.in</a>.
                We may need to verify your identity before completing the request.
              </p>
              <p>
                You may also lodge a complaint with your local data protection authority.
              </p>
            </>
          ),
        },
        {
          id: 'cookies',
          title: 'Cookies and local storage',
          body: (
            <>
              <p>
                Ternzer uses essential cookies and local storage to keep you signed in, protect forms,
                remember your active team, and store interface preferences. We do not use advertising
                cookies.
              </p>
              <p>
                GitHub OAuth uses a short-lived, HttpOnly state cookie to prevent cross-site request
                forgery. Session cookies are required for the dashboard and API.
              </p>
            </>
          ),
        },
        {
          id: 'transfers',
          title: 'International transfers',
          body: (
            <>
              <p>
                Your information may be processed in countries other than your own. Where required, we
                use appropriate safeguards such as standard contractual clauses or equivalent
                mechanisms. We use infrastructure providers to host and back up the service, and data
                may be processed in the regions where those providers operate.
              </p>
            </>
          ),
        },
        {
          id: 'children',
          title: 'Children',
          body: (
            <>
              <p>
                Ternzer is not intended for children under 16, and we do not knowingly collect personal
                information from them. If you believe a child has provided information, contact us and
                we will take appropriate steps.
              </p>
            </>
          ),
        },
        {
          id: 'changes',
          title: 'Changes to this policy',
          body: (
            <>
              <p>
                We may update this policy as the product or legal requirements change. We will post the
                revised version with a new effective date. For material changes, we will provide
                reasonable notice through the product or by email where appropriate.
              </p>
            </>
          ),
        },
        {
          id: 'contact',
          title: 'Contact',
          body: (
            <>
              <p>
                Questions, requests, or concerns about privacy can be sent to{' '}
                <a href="mailto:monotron@monotron.in">monotron@monotron.in</a>. For security issues, contact{' '}
                <a href="mailto:monotron@monotron.in">monotron@monotron.in</a>.
              </p>
              <p>
                See also our <Link to="/terms">Terms of Service</Link>.
              </p>
            </>
          ),
        },
      ]}
      note={
        <>
          <strong>A note about customer data.</strong> You are responsible for the lawfulness of the
          applications and data you deploy, including any privacy notices, consents, and retention
          obligations that apply to your users. Contact us at monotron@monotron.in for privacy
          requests or questions. Ternzer is based in Chennai, Tamil Nadu, India.
        </>
      }
    />
  );
}
