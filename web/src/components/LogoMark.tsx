import { useId } from 'react';

const T_PATH = 'M5.4 6.8h13.9v5.2h-4.6v13.7h-4.6V12H5.4z';
const BOLT_PATH = 'M24.9 5.6 15.4 18.2h5.5l-3.1 8.6 9.3-13.4h-5.9z';

/**
 * Ternzer monogram: a geometric T with a lightning bolt struck through it.
 * The bolt is cut out of the T with a transparent gap, so the mark works on
 * both light and dark badges without needing a second background colour.
 */
export function LogoMark({ className }: { className?: string }) {
  const maskId = `ternzer-logo-${useId().replace(/[^a-zA-Z0-9_-]/g, '')}`;

  return (
    <svg
      className={className}
      viewBox="0 0 32 32"
      role="img"
      aria-label="Ternzer"
      focusable="false"
    >
      <defs>
        <mask id={maskId} maskUnits="userSpaceOnUse" x="0" y="0" width="32" height="32">
          <rect width="32" height="32" fill="white" />
          <path
            d={BOLT_PATH}
            fill="black"
            stroke="black"
            strokeWidth="2.4"
            strokeLinejoin="round"
          />
        </mask>
      </defs>
      <path d={T_PATH} fill="currentColor" mask={`url(#${maskId})`} />
      <path d={BOLT_PATH} fill="currentColor" />
    </svg>
  );
}
