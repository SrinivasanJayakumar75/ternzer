export const BYTES_PER_GB = 1024 * 1024 * 1024;

export function formatBandwidth(bytes: number): string {
  if (!Number.isFinite(bytes) || bytes <= 0) return '0 MB';
  const gb = bytes / BYTES_PER_GB;
  if (gb >= 1) return `${Number.isInteger(gb) ? gb : gb.toFixed(2)} GB`;
  const mb = bytes / (1024 * 1024);
  if (mb >= 1) return `${mb >= 10 ? Math.round(mb) : mb.toFixed(1)} MB`;
  return `${Math.round(bytes / 1024)} KB`;
}
