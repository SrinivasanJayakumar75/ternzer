import { ReactNode } from 'react';
import { Link } from 'react-router-dom';
import { MarketingFooter, MarketingNav } from './MarketingChrome';

export type LegalSection = {
  id: string;
  title: string;
  body: ReactNode;
};

export function LegalPage({
  eyebrow,
  title,
  intro,
  updated,
  sections,
  note,
}: {
  eyebrow: string;
  title: string;
  intro: string;
  updated: string;
  sections: LegalSection[];
  note?: ReactNode;
}) {
  return (
    <div className="mk-page">
      <MarketingNav />

      <main>
        <section className="mk-legal-hero">
          <span className="mk-eyebrow">
            <span className="mk-eyebrow-dot" />
            {eyebrow}
          </span>
          <h1>{title}</h1>
          <p>{intro}</p>
          <div className="mk-legal-meta">
            <span>Last updated {updated}</span>
            <span>·</span>
            <Link to="/terms">Terms of Service</Link>
            <span>·</span>
            <Link to="/privacy">Privacy Policy</Link>
          </div>
        </section>

        <section className="mk-legal-wrap">
          <aside className="mk-legal-toc" aria-label="On this page">
            <b>On this page</b>
            {sections.map((section) => (
              <a key={section.id} href={`#${section.id}`}>
                {section.title}
              </a>
            ))}
          </aside>

          <article className="mk-legal-content">
            {sections.map((section, index) => (
              <section key={section.id} id={section.id} className="mk-legal-section">
                <span className="mk-legal-number">{String(index + 1).padStart(2, '0')}</span>
                <h2>{section.title}</h2>
                {section.body}
              </section>
            ))}

            {note && <div className="mk-legal-note">{note}</div>}

            <div className="mk-legal-help">
              <div>
                <h3>Questions about this document?</h3>
                <p>We are happy to clarify anything before you create an account.</p>
              </div>
              <a className="mk-btn mk-btn-secondary" href="mailto:monotron@monotron.in">
                monotron@monotron.in
              </a>
            </div>
          </article>
        </section>
      </main>

      <MarketingFooter />
    </div>
  );
}
