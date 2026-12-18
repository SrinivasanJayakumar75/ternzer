const CUSTOM_FEATURES = [
  'Custom projects, services, domains, and bandwidth caps',
  'Higher project, service, and bandwidth limits',
  'Onboarding and support',
  'Invoice or annual billing',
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
        Need more services, bandwidth, annual invoicing, or a tailored contract? We will shape a
        plan around your workload.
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
