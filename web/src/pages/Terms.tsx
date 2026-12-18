import { Link } from 'react-router-dom';
import { LegalPage } from '../components/LegalPage';
import '../marketing.css';

export default function Terms() {
  return (
    <LegalPage
      eyebrow="Legal"
      title="Terms of Service"
      intro="These terms govern your use of Ternzer, including the website, dashboard, API, CLI, and deployment platform. By creating an account or using the service, you agree to them."
      updated="17 December 2026"
      sections={[
        {
          id: 'agreement',
          title: 'Agreement',
          body: (
            <>
              <p>
                These Terms of Service form an agreement between you and Ternzer. If you use Ternzer on
                behalf of an organisation, you represent that you have authority to bind that
                organisation, and “you” refers to both you and the organisation.
              </p>
              <p>
                If you do not agree to these terms, do not create an account or use the service.
              </p>
            </>
          ),
        },
        {
          id: 'accounts',
          title: 'Accounts and workspace security',
          body: (
            <>
              <p>You are responsible for:</p>
              <ul>
                <li>Providing accurate account information and keeping it up to date.</li>
                <li>Keeping passwords, API tokens, and GitHub credentials confidential.</li>
                <li>All activity under your account, teams, and API tokens.</li>
                <li>Removing access for teammates who should no longer have it.</li>
                <li>Promptly notifying us of suspected unauthorised access or security incidents.</li>
              </ul>
              <p>
                You must be at least 16 years old to use Ternzer. We may suspend accounts that appear
                compromised or that violate these terms.
              </p>
            </>
          ),
        },
        {
          id: 'billing',
          title: 'Plans, trials, and billing',
          body: (
            <>
              <p>
                Ternzer offers a one-time 7-day free trial, paid Hobby and Pro plans, and custom
                arrangements for higher limits and invoice billing. New workspaces receive the trial
                with up to 3 services and 1 GB of monthly bandwidth. When the trial ends, services
                stop until a paid subscription is active.
                Subscriptions are charged immediately when started and renew monthly at the listed
                price unless you cancel before renewal.
              </p>
              <ul>
                <li>Prices are displayed in INR by default and may be localized to your currency at checkout. Applicable taxes may apply.</li>
                <li>Payments, invoices, taxes, and the customer portal are handled by Polar.</li>
                <li>Plans renew automatically until cancelled.</li>
                <li>Cancellation stops future renewals; access continues until the end of the paid period.</li>
                <li>Failed payments may result in suspension or expiration of access to services.</li>
                <li>Plan limits are hard caps; exceeding a project or service cap blocks the action rather than creating metered overages.</li>
                <li>Monthly bandwidth allowances reset on the 1st of each calendar month (UTC). Reaching the cap pauses services until the reset or a plan upgrade; no overage charges apply.</li>
              </ul>
              <p>
                We may change plan prices or features with reasonable notice. Changes do not apply
                retroactively to a period you have already paid for.
              </p>
            </>
          ),
        },
        {
          id: 'acceptable-use',
          title: 'Acceptable use',
          body: (
            <>
              <p>You may not use Ternzer to:</p>
              <ul>
                <li>Violate laws, regulations, or the rights of others.</li>
                <li>Distribute malware, phishing, spam, or fraudulent content.</li>
                <li>Attack, scan, or disrupt systems without authorisation.</li>
                <li>Mine cryptocurrency or consume resources in a way that is clearly abusive.</li>
                <li>Store or distribute illegal content, including material that exploits minors.</li>
                <li>Infringe intellectual property, privacy, or confidentiality rights.</li>
                <li>Attempt to bypass plan limits, authentication, or tenant isolation.</li>
                <li>Resell the service in a misleading way or misrepresent your relationship with Ternzer.</li>
              </ul>
              <p>
                We may investigate suspected abuse and take reasonable action, including suspending
                workloads or removing content.
              </p>
            </>
          ),
        },
        {
          id: 'customer-content',
          title: 'Customer content and deployments',
          body: (
            <>
              <p>
                You retain ownership of the code, images, data, and other content you deploy through
                Ternzer. You grant us the limited rights needed to host, build, copy, transmit, and
                display that content solely to provide the service.
              </p>
              <p>
                You are responsible for having the rights and permissions needed to deploy your
                content, including licences for third-party code and authority to process any personal
                data in your applications.
              </p>
              <p>
                You are also responsible for configuring backups, access controls, environment
                variables, and database security appropriate for your workload.
              </p>
            </>
          ),
        },
        {
          id: 'third-party-services',
          title: 'Third-party services',
          body: (
            <>
              <p>
                Ternzer integrates with third parties such as GitHub, Docker registries, Polar, and
                email providers. Their services are governed by their own terms and privacy policies.
                We are not responsible for third-party services, outages, or changes.
              </p>
              <p>
                If you connect GitHub, you authorise Ternzer to access the repositories you select and
                to receive webhooks for auto-deploy. You can revoke access at any time.
              </p>
            </>
          ),
        },
        {
          id: 'availability',
          title: 'Availability and support',
          body: (
            <>
              <p>
                We work to keep Ternzer reliable, but the service is provided without a guaranteed
                service-level agreement unless a separate written agreement says otherwise. Maintenance,
                upgrades, upstream provider issues, and security events may cause interruptions.
              </p>
              <p>
                Support is provided on a reasonable-effort basis through the contact channels we
                publish.
              </p>
            </>
          ),
        },
        {
          id: 'intellectual-property',
          title: 'Intellectual property',
          body: (
            <>
              <p>
                Ternzer and its software, design, documentation, and branding are owned by us or our
                licensors and are protected by intellectual property laws. These terms do not transfer
                ownership of Ternzer to you.
              </p>
              <p>
                You may not copy, modify, distribute, or create derivative works of the hosted service
                except as allowed by applicable law or a separate licence. Open-source components are
                governed by their own licences.
              </p>
            </>
          ),
        },
        {
          id: 'confidentiality',
          title: 'Confidentiality',
          body: (
            <>
              <p>
                Each party may receive information that the other treats as confidential. The receiving
                party will use that information only to perform under these terms and will protect it
                with reasonable care. This does not apply to information that is public, independently
                developed, or lawfully received from another source.
              </p>
              <p>
                We may disclose confidential information if required by law, provided we give reasonable
                notice where legally permitted.
              </p>
            </>
          ),
        },
        {
          id: 'termination',
          title: 'Suspension and termination',
          body: (
            <>
              <p>
                You may stop using Ternzer at any time and may cancel a paid subscription through the
                Polar customer portal. We may suspend or terminate access if you materially breach
                these terms, fail to pay, create a security risk, or use the service unlawfully.
              </p>
              <p>
                Where reasonable, we will give notice and an opportunity to resolve the issue. After
                termination, your right to use the service ends. We may delete workspace data after a
                reasonable retention period, subject to legal obligations and backups.
              </p>
            </>
          ),
        },
        {
          id: 'disclaimers',
          title: 'Disclaimers',
          body: (
            <>
              <p>
                To the maximum extent permitted by law, Ternzer is provided “as is” and “as available.”
                We disclaim warranties of merchantability, fitness for a particular purpose,
                non-infringement, and uninterrupted or error-free operation.
              </p>
              <p>
                You are responsible for testing your applications, maintaining backups, and deciding
                whether Ternzer is appropriate for your workload. We do not warrant that deployments
                will be free of defects or that data will never be lost.
              </p>
            </>
          ),
        },
        {
          id: 'liability',
          title: 'Limitation of liability',
          body: (
            <>
              <p>
                To the maximum extent permitted by law, neither party will be liable for indirect,
                incidental, special, consequential, or punitive damages, or for lost profits, revenue,
                goodwill, or data, even if advised of the possibility.
              </p>
              <p>
                Our aggregate liability arising out of or relating to these terms will not exceed the
                greater of the amounts you paid to us for the service in the 12 months before the claim
                or ₹10,000. Some jurisdictions do not allow certain limitations, so parts of this
                section may not apply to you.
              </p>
            </>
          ),
        },
        {
          id: 'indemnity',
          title: 'Indemnity',
          body: (
            <>
              <p>
                You will defend and indemnify Ternzer against claims, damages, liabilities, and costs
                arising from your content, your applications, your use of the service in violation of
                these terms, or your infringement of another party&apos;s rights. We will promptly
                notify you of any covered claim and reasonably cooperate in the defence.
              </p>
            </>
          ),
        },
        {
          id: 'governing-law',
          title: 'Governing law',
          body: (
            <>
              <p>
                These terms are governed by the laws of India, without regard to conflict-of-law rules.
                Courts located in India will have exclusive jurisdiction, except where applicable law
                requires otherwise.
              </p>
              <p>
                Before filing a claim, both parties agree to try in good faith to resolve the dispute
                informally by contacting <a href="mailto:monotron@monotron.in">monotron@monotron.in</a>.
              </p>
            </>
          ),
        },
        {
          id: 'changes',
          title: 'Changes to these terms',
          body: (
            <>
              <p>
                We may update these terms as the product or legal requirements change. We will post the
                revised version with a new effective date. For material changes, we will provide
                reasonable notice through the product or by email where appropriate. Continued use
                after the effective date means you accept the updated terms.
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
                Questions about these terms can be sent to{' '}
                <a href="mailto:monotron@monotron.in">monotron@monotron.in</a>. For security issues, contact{' '}
                <a href="mailto:monotron@monotron.in">monotron@monotron.in</a>.
              </p>
              <p>
                Ternzer is based in Chennai, Tamil Nadu, India. See also our{' '}
                <Link to="/privacy">Privacy Policy</Link> and <Link to="/pricing">Pricing</Link>.
              </p>
            </>
          ),
        },
      ]}
      note={
        <>
          <strong>Plain-language summary.</strong> Use Ternzer lawfully, keep your credentials and
          deployments secure, pay for the plan you choose, and do not abuse the platform. You own your
          code and data; we provide the deployment software and service.
        </>
      }
    />
  );
}
