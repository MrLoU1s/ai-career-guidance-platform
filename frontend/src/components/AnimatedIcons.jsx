// The two icons that move (design-system.md §26; Decision 131): a trash can whose lid lifts and a pen that tilts and underlines. They draw
// on the same 24 px grid and at the same stroke as lucide's icons (they are given to `IconButton` as its `icon`), and they move when the
// button that holds them is hovered with a pointer, focused with a keyboard or pressed, which is how a phone, with no hover, sees them.
// The motion is index.css's (`.icon-lid`, `.icon-pen`, `.icon-scribble`), a transition of `--duration-standard`, and stands still under
// reduced motion. They carry no meaning of their own: the button's spoken name does.

/** A trash can with a lid that lifts. */
export function TrashIcon({ className = '', strokeWidth = 1.75, fill: _fill, ...props }) {
  return (
    <svg
      viewBox="0 0 24 24"
      fill="none"
      stroke="currentColor"
      strokeWidth={strokeWidth}
      strokeLinecap="round"
      strokeLinejoin="round"
      className={className}
      {...props}
    >
      <g className="icon-lid">
        <path d="M4.5 7h15" />
        <path d="M9.5 7V5.3c0-.7.5-1.3 1.2-1.3h2.6c.7 0 1.2.6 1.2 1.3V7" />
      </g>
      <path d="M6.3 10l.8 8.4c.1 1 .8 1.6 1.7 1.6h6.4c.9 0 1.6-.6 1.7-1.6l.8-8.4" />
      <path className="icon-bars" d="M10.2 12.5v4.5M13.8 12.5v4.5" />
    </svg>
  )
}

/** A pen that tilts and underlines what it writes. */
export function PenIcon({ className = '', strokeWidth = 1.75, fill: _fill, ...props }) {
  return (
    <svg
      viewBox="0 0 24 24"
      fill="none"
      stroke="currentColor"
      strokeWidth={strokeWidth}
      strokeLinecap="round"
      strokeLinejoin="round"
      className={className}
      {...props}
    >
      <g className="icon-pen">
        <path d="M15.2 5.3l3.5 3.5" />
        <path d="M4.5 19.5l.9-4 10-10a2.1 2.1 0 013 3l-10 10-3.9 1z" />
      </g>
      <path className="icon-scribble" d="M13.5 20h6.5" />
    </svg>
  )
}
