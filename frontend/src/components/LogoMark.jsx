/**
 * The mark (Phase 6 of the redesign): a sprout rising from a baseline, on a rounded tile that takes the accent. Tunza is Swahili for
 * nurture; the baseline is the first line of a page. Drawn in the tokens, so a student's accent colours it. `tile={false}` is the leaf
 * alone, in the colour of the text around it (the assistant's avatar draws it on its own round tile).
 */
/** The name beside the mark: Tunza, then CV in the accent. */
export function Wordmark({ size = 22, className = '' }) {
  return (
    <span style={{ fontSize: size }} className={`font-bold ${className}`}>
      Tunza<span className="text-action">CV</span>
    </span>
  )
}

export function LogoMark({ size = 28, tile = true, className = '' }) {
  const fg = tile ? 'var(--color-on-action)' : 'currentColor'
  return (
    <svg viewBox="0 0 64 64" width={size} height={size} aria-hidden="true" focusable="false" className={`shrink-0 ${className}`}>
      {tile && <rect width="64" height="64" rx="17.6" fill="var(--color-action)" />}
      <path d="M18 50h28" stroke={fg} strokeWidth="4.5" strokeLinecap="round" />
      <path d="M32 50V33" stroke={fg} strokeWidth="5" strokeLinecap="round" />
      <path d="M32 36c0-10-7-16-18-16 0 10 6 17 18 16z" fill={fg} />
      <path d="M32 31c1-11 9-18 20-18 0 11-8 18-20 18z" fill={fg} opacity=".78" />
    </svg>
  )
}
