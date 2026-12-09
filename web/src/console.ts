const DEFAULT_CONSOLE_ORIGIN = 'https://console.ternzer.com';
const LOCAL_HOSTS = new Set(['localhost', '127.0.0.1', '::1']);

/**
 * Marketing pages can live on ternzer.com while the authenticated app lives on
 * console.ternzer.com. Keep SPA routing on the console and localhost, but send
 * auth/dashboard links from every other host to the console.
 */
export function consoleUrl(path: string): string {
  if (typeof window === 'undefined') return path;

  const host = window.location.hostname.toLowerCase();
  if (LOCAL_HOSTS.has(host)) return path;

  const configured = (import.meta.env.VITE_CONSOLE_URL as string | undefined)?.replace(/\/+$/, '');
  const origin = configured || DEFAULT_CONSOLE_ORIGIN;

  try {
    if (new URL(origin).hostname.toLowerCase() === host) return path;
  } catch {
    // Fall through to the absolute URL if the override is malformed.
  }

  return origin + path;
}
