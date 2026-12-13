import { ConsoleLink } from '../components/ConsoleLink';
import { MarketingFooter, MarketingNav } from '../components/MarketingChrome';
import '../marketing.css';

const FACTS = [
  {
    label: 'Launched',
    value: 'December 10, 2026',
    detail: 'Ternzer is live and shipping from day one.',
  },
  {
    label: 'CEO',
    value: 'Srinivasan Jayakumar',
    detail: 'Leading the product, engineering, and customer experience.',
  },
  {
    label: 'Headquarters',
    value: 'Chennai, Tamil Nadu, India',
    detail: 'Built in Chennai for teams deploying all over the world.',
  },
  {
    label: 'Focus',
    value: 'Self-hosted deployment',
    detail: 'Apps, databases, workers, and domains on infrastructure you control.',
  },
];

const VALUES = [
  {
    title: 'Control stays with you',
    body:
      'Ternzer runs on your infrastructure. Your code, data, database volumes, and network stay under your control.',
  },
  {
    title: 'Predictable by default',
    body:
      'Flat monthly or yearly plans and hard resource caps. No metered surprise bills when a container uses more CPU than expected.',
  },
  {
    title: 'One place for the whole stack',
    body:
      'Apps, databases, background workers, private services, logs, domains, and rollbacks live in the same calm workspace.',
  },
];

export default function About() {
  return (
    <div className="mk-page">
      <MarketingNav />

      <main>
        <section className="mk-page-hero mk-about-hero">
          <span className="mk-eyebrow">
            <span className="mk-eyebrow-dot" />
            About Ternzer
          </span>
          <h1>
            Built to make deploying
            <span>feel simple.</span>
          </h1>
          <p>
            Ternzer is a self-hosted deployment platform for apps, databases, and background
            workers. We started with one goal: make shipping software feel calm, predictable, and
            yours.
          </p>
          <div className="mk-page-hero-actions">
            <ConsoleLink className="mk-btn mk-btn-primary mk-btn-lg" to="/register?plan=hobby">
              Start free trial
            </ConsoleLink>
            <a className="mk-btn mk-btn-secondary mk-btn-lg" href="#company">
              Company details
            </a>
          </div>
        </section>

        <section className="mk-section mk-about-section" id="company">
          <div className="mk-about-grid">
            {FACTS.map((fact) => (
              <article className="mk-about-card" key={fact.label}>
                <span>{fact.label}</span>
                <b>{fact.value}</b>
                <p>{fact.detail}</p>
              </article>
            ))}
          </div>
        </section>

        <section className="mk-section mk-about-story">
          <div className="mk-section-head">
            <span className="mk-kicker">Our story</span>
            <h2>Deployment should not feel like a second job.</h2>
            <p>
              Getting an app live should not require a platform team, a pile of YAML, or a surprise
              bill at the end of the month. Ternzer brings the pieces you actually need into one
              place: build, deploy, health checks, databases, workers, logs, domains, and rollbacks.
            </p>
          </div>

          <div className="mk-about-values">
            {VALUES.map((value) => (
              <article className="mk-about-value" key={value.title}>
                <h3>{value.title}</h3>
                <p>{value.body}</p>
              </article>
            ))}
          </div>
        </section>

        <section className="mk-cta-section">
          <div className="mk-cta">
            <div className="mk-cta-dots" />
            <div>
              <span className="mk-kicker mk-kicker-dark">Made in Chennai</span>
              <h2>Your infrastructure. Your call.</h2>
              <p>Start with a project, connect a source, and ship your first release today.</p>
            </div>
            <ConsoleLink className="mk-btn mk-btn-warm mk-btn-lg" to="/register?plan=hobby">
              Start free trial
              <span aria-hidden="true">→</span>
            </ConsoleLink>
          </div>
        </section>
      </main>

      <MarketingFooter />
    </div>
  );
}
