import fs from 'node:fs/promises';
import path from 'node:path';
import { fileURLToPath, pathToFileURL } from 'node:url';
import { build } from 'vite';

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
const dist = path.join(root, 'dist');
const ssrDir = path.join(root, 'dist-ssr');

await build({
  root,
  configFile: path.join(root, 'vite.config.ts'),
  logLevel: 'warn',
  build: {
    ssr: path.join(root, 'src/prerenderEntry.tsx'),
    outDir: ssrDir,
    emptyOutDir: true,
    copyPublicDir: false,
    rollupOptions: {
      output: { entryFileNames: 'entry.mjs' },
    },
  },
});

const entryUrl = pathToFileURL(path.join(ssrDir, 'entry.mjs')).href;
const mod = await import(entryUrl);
const seoData = JSON.parse(await fs.readFile(path.join(root, 'src/seo-data.json'), 'utf8'));
const routes = Object.keys(seoData.pages);
const template = await fs.readFile(path.join(dist, 'index.html'), 'utf8');

for (const route of routes) {
  const appHtml = mod.render(route);
  const head = mod.headFor(route);
  let html = template
    .replace(/<title>[\s\S]*?<\/title>\s*/, '')
    .replace(/<meta\s+name="description"[^>]*>\s*/i, '')
    .replace('</head>', `    ${head}\n  </head>`)
    .replace('<div id="root"></div>', `<div id="root">${appHtml}</div>`);
  const outFile = route === '/' ? path.join(dist, 'index.html') : path.join(dist, `${route.slice(1)}.html`);
  await fs.mkdir(path.dirname(outFile), { recursive: true });
  await fs.writeFile(outFile, html, 'utf8');
  console.log(`prerendered ${route} -> ${path.relative(root, outFile)}`);
}

await fs.rm(ssrDir, { recursive: true, force: true });
