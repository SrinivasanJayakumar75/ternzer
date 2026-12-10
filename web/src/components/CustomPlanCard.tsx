const CUSTOM_FEATURES = [
  'Custom projects, services, and compute',
  'Dedicated onboarding and support',
  'Invoice or annual billing',
  'Security and compliance review',
];

export function CustomPlanCard() {
  return (
    <article className="mk-plan mk-plan-custom">
      <div className="mk-plan-head">
        <span className="mk-plan-name">Custom</span>
        <span className="mk-plan-badge">Let&apos;s talk</span>
      </div>
      <div className="mk-plan-price">
        Custom <span>/ scope</span>
      </div>
      <p>
        Need dedicated capacity, higher limits, or an invoice? We will shape a plan around your
        workload.
      </p>
      <ul className="mk-plan-list">
        {CUSTOM_FEATURES.map((feature) => (
          <li key={feature}>{feature}</li>
        ))}
      </ul>
      <a
        className="mk-btn mk-btn-secondary mk-btn-block"
        href="mailto:monotron@monotron.in?subject=Ternzer%20Custom%20plan"
      >
        Contact us
      </a>
      <div className="mk-plan-note">Tell us your workload and we will put together a plan.</div>
    </article>
  );
}
