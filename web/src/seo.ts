import raw from './seo-data.json';

type PageMeta = {
  title: string;
  description: string;
  changefreq: string;
  priority: string;
};

type SeoData = {
  siteUrl: string;
  siteName: string;
  image: string;
  pages: Record<string, PageMeta>;
};

const data = raw as SeoData;

export const SITE_URL = data.siteUrl.replace(/\/+$/, '');
export const SITE_NAME = data.siteName;
export const PUBLIC_PATHS = Object.keys(data.pages);

export type ResolvedSeo = {
  title: string;
  description: string;
  path: string;
  url: string | null;
  robots: string;
  image: string;
  jsonLd: Record<string, unknown>[];
};

type TagSpec = {
  tag: 'meta' | 'link' | 'script';
  attrs: Record<string, string>;
  text?: string;
};

export function normalizePath(pathname: string): string {
  if (!pathname) return '/';
  let path = pathname.split('?')[0].split('#')[0];
  if (!path.startsWith('/')) path = '/' + path;
  if (path.length > 1 && path.endsWith('/')) path = path.replace(/\/+$/, '');
  return path || '/';
}

function organization() {
  return {
    '@type': 'Organization',
    '@id': `${SITE_URL}/#organization`,
    name: SITE_NAME,
    url: `${SITE_URL}/`,
    logo: `${SITE_URL}/favicon.svg`,
    email: 'monotron@monotron.in',
  };
}

function website() {
  return {
    '@type': 'WebSite',
    '@id': `${SITE_URL}/#website`,
    url: `${SITE_URL}/`,
    name: SITE_NAME,
    publisher: { '@id': `${SITE_URL}/#organization` },
    inLanguage: 'en',
  };
}

function softwareApplication() {
  const description =
    'Ternzer is a hosted deployment platform for Git apps, Docker images, databases and background workers with push-to-deploy, custom domains, HTTPS, logs, health checks and rollbacks.';
  return {
    '@type': 'SoftwareApplication',
    '@id': `${SITE_URL}/#software`,
    name: SITE_NAME,
    applicationCategory: 'DeveloperApplication',
    operatingSystem: 'Web',
    description,
    url: `${SITE_URL}/`,
    offers: [
      {
        '@type': 'Offer',
        name: 'Free',
        price: '0',
        priceCurrency: 'INR',
        url: `${SITE_URL}/pricing`,
        description: 'Free plan with 3 projects, 3 services, 1 GB monthly bandwidth and 1 custom domain.',
      },
      {
        '@type': 'Offer',
        name: 'Hobby',
        price: '385',
        priceCurrency: 'INR',
        url: `${SITE_URL}/pricing`,
        description: 'Hobby plan with 10 projects, 7 services, 7 GB monthly bandwidth and 3 custom domains; monthly price shown, billed monthly or yearly.',
      },
      {
        '@type': 'Offer',
        name: 'Pro',
        price: '1795',
        priceCurrency: 'INR',
        url: `${SITE_URL}/pricing`,
        description: 'Pro plan with 100 projects, 30 services, 25 GB monthly bandwidth and 20 custom domains; monthly price shown, billed monthly or yearly.',
      },
    ],
  };
}

function faqPage(items: { question: string; answer: string }[]) {
  return {
    '@type': 'FAQPage',
    mainEntity: items.map((item) => ({
      '@type': 'Question',
      name: item.question,
      acceptedAnswer: {
        '@type': 'Answer',
        text: item.answer,
      },
    })),
  };
}

function breadcrumb(path: string, label: string) {
  return {
    '@type': 'BreadcrumbList',
    itemListElement: [
      { '@type': 'ListItem', position: 1, name: 'Home', item: `${SITE_URL}/` },
      { '@type': 'ListItem', position: 2, name: label, item: `${SITE_URL}${path}` },
    ],
  };
}

function structuredData(path: string): Record<string, unknown>[] {
  if (!data.pages[path]) return [];
  const graph: Record<string, unknown>[] = [organization(), website()];
  if (path === '/' || path === '/pricing') {
    graph.push(softwareApplication());
  }
  if (path === '/') {
    graph.push(
      faqPage([
        {
          question: 'What happens after the trial?',
          answer:
            'After 7 days, the trial services stop. Subscribe to Hobby at ₹385/month or ₹4,620/year, or Pro at ₹1,795/month or ₹21,540/year, billed through Polar. Subscriptions renew monthly or yearly and can be cancelled from the customer portal.',
        },
        {
          question: 'Can I bring my own domain?',
          answer:
            'Yes. Ternzer generates the CNAME or apex A record, verifies ownership with a TXT record, and checks propagation before routing traffic.',
        },
        {
          question: 'Does it support rollbacks and zero downtime?',
          answer:
            'Every deployment is immutable and numbered. Ternzer health-checks the new container before switching traffic, and keeps previous releases ready to roll back.',
        },
        {
          question: 'How does monthly bandwidth work?',
          answer:
            'Hobby includes 7 GB and Pro includes 25 GB of outbound bandwidth each calendar month (UTC), resetting on the 1st. Free and trial workspaces include 1 GB. If a workspace reaches its cap, services pause until the next monthly reset or a plan upgrade. There are no metered overage charges.',
        },
        {
          question: 'How is my workspace isolated?',
          answer:
            'Ternzer isolates workspaces at the application layer: projects, services, deployments, environment variables, domains, API tokens, and audit events are scoped to your team and enforced by the API. Databases, workers, and private services do not receive public routes and communicate over internal DNS. Production builds run in rootless BuildKit on a separate build network with CPU and memory limits. On the shared single-host runtime, customer containers still share the host Docker runtime; a separate runtime host is supported for deployments that require stronger infrastructure isolation.',
        },
        {
          question: 'Where can I read the privacy policy and terms?',
          answer: 'They are published separately at /privacy and /terms.',
        },
      ]),
    );
  }
  if (path === '/pricing') {
    graph.push(
      faqPage([
        {
          question: 'How does the 7-day trial work?',
          answer:
            'New workspaces get a 7-day trial with up to 3 services and 1 GB of monthly bandwidth. When the trial ends, the services stop until you subscribe. Subscribing charges the selected plan immediately, then renews monthly or yearly depending on the interval you choose. There is no second trial.',
        },
        {
          question: 'What happens when I hit a plan limit?',
          answer:
            'Ternzer blocks the action that would exceed a project or service cap and shows the current usage. If monthly bandwidth runs out, services pause until the next monthly reset or a plan upgrade. There are no metered overage bills.',
        },
        {
          question: 'Can I change plans later?',
          answer:
            'Yes. If you already have a subscription, use the billing page to open the Polar portal and switch plans. Downgrades may require bringing usage under the smaller plan’s caps first.',
        },
        {
          question: 'Do you charge per team member?',
          answer:
            'No. Pricing is based on the workspace plan and its resource caps, not on the number of teammates. Team roles and scoped API tokens are included.',
        },
        {
          question: 'Which payment methods are supported?',
          answer:
            'Payments, taxes, and invoices are handled by Polar. Available payment methods depend on your region and are shown during checkout.',
        },
        {
          question: 'Is there a free plan?',
          answer:
            'Yes. The Free plan is always available with 3 projects, 3 services, 1 GB monthly bandwidth, and 1 custom domain.',
        },
        {
          question: 'How does monthly bandwidth work?',
          answer:
            'Free and trial workspaces include 1 GB, Hobby includes 7 GB, and Pro includes 25 GB of outbound bandwidth per calendar month (UTC). Allowances reset on the 1st. When a workspace reaches its cap, services pause until the reset or a plan upgrade.',
        },
        {
          question: 'How is my workspace isolated?',
          answer:
            'Projects, services, environment variables, domains, API tokens, and audit events are scoped to your team and enforced by the API. Databases, workers, and private services get no public route and use internal DNS. Production builds run in rootless BuildKit on a separate build network. The shared single-host runtime still shares the host Docker runtime; a separate runtime host is supported for stronger infrastructure isolation.',
        },
      ]),
    );
  }
  const label = data.pages[path]?.title.split(' — ')[0]?.split(' | ')[0] ?? 'Page';
  if (path !== '/') graph.push(breadcrumb(path, label));
  return [
    {
      '@context': 'https://schema.org',
      '@graph': graph,
    },
  ];
}

export function seoForPath(pathname: string): ResolvedSeo {
  const path = normalizePath(pathname);
  const page = data.pages[path];
  if (!page) {
    return {
      title: 'Ternzer Console',
      description: 'Sign in to manage your Ternzer workspaces, deployments and billing.',
      path,
      url: null,
      robots: 'noindex, nofollow',
      image: `${SITE_URL}${data.image}`,
      jsonLd: [],
    };
  }
  const url = path === '/' ? `${SITE_URL}/` : `${SITE_URL}${path}`;
  return {
    title: page.title,
    description: page.description,
    path,
    url,
    robots: 'index, follow',
    image: `${SITE_URL}${data.image}`,
    jsonLd: structuredData(path),
  };
}

function tagSpecs(meta: ResolvedSeo): TagSpec[] {
  const specs: TagSpec[] = [
    { tag: 'meta', attrs: { name: 'description', content: meta.description } },
    { tag: 'meta', attrs: { name: 'robots', content: meta.robots } },
    { tag: 'meta', attrs: { property: 'og:type', content: 'website' } },
    { tag: 'meta', attrs: { property: 'og:site_name', content: SITE_NAME } },
    { tag: 'meta', attrs: { property: 'og:title', content: meta.title } },
    { tag: 'meta', attrs: { property: 'og:description', content: meta.description } },
    { tag: 'meta', attrs: { property: 'og:image', content: meta.image } },
    { tag: 'meta', attrs: { property: 'og:image:width', content: '1200' } },
    { tag: 'meta', attrs: { property: 'og:image:height', content: '630' } },
    { tag: 'meta', attrs: { name: 'twitter:card', content: 'summary_large_image' } },
    { tag: 'meta', attrs: { name: 'twitter:title', content: meta.title } },
    { tag: 'meta', attrs: { name: 'twitter:description', content: meta.description } },
    { tag: 'meta', attrs: { name: 'twitter:image', content: meta.image } },
  ];
  if (meta.url) {
    specs.push(
      { tag: 'link', attrs: { rel: 'canonical', href: meta.url } },
      { tag: 'meta', attrs: { property: 'og:url', content: meta.url } },
    );
  }
  for (const block of meta.jsonLd) {
    specs.push({
      tag: 'script',
      attrs: { type: 'application/ld+json', id: 'dp-jsonld' },
      text: JSON.stringify(block).replace(/</g, '\\u003c'),
    });
  }
  return specs;
}

function escapeHtml(value: string) {
  return value
    .replace(/&/g, '&amp;')
    .replace(/"/g, '&quot;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;');
}

function renderTag(spec: TagSpec): string {
  const attrs = Object.entries(spec.attrs)
    .map(([key, value]) => ` ${key}="${escapeHtml(value)}"`)
    .join('');
  if (spec.tag === 'meta' || spec.tag === 'link') {
    return `<${spec.tag}${attrs} data-dp-seo="true" />`;
  }
  return `<script${attrs} data-dp-seo="true">${spec.text ?? ''}</script>`;
}

export function headFor(pathname: string): string {
  const meta = seoForPath(pathname);
  return [
    `<title>${escapeHtml(meta.title)}</title>`,
    ...tagSpecs(meta).map(renderTag),
  ].join('\n    ');
}

export function applySeo(pathname: string) {
  if (typeof document === 'undefined') return;
  const meta = seoForPath(pathname);
  document.title = meta.title;
  document.head.querySelectorAll('[data-dp-seo="true"]').forEach((el) => el.remove());
  for (const spec of tagSpecs(meta)) {
    let el: HTMLElement;
    if (spec.tag === 'meta') el = document.createElement('meta');
    else if (spec.tag === 'link') el = document.createElement('link');
    else el = document.createElement('script');
    for (const [key, value] of Object.entries(spec.attrs)) el.setAttribute(key, value);
    el.setAttribute('data-dp-seo', 'true');
    if (spec.tag === 'script' && spec.text) el.textContent = spec.text;
    document.head.appendChild(el);
  }
}
