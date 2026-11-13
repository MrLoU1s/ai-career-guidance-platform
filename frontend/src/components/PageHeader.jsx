import { ChevronLeft, Menu, Settings } from 'lucide-react'
import { Link, useLocation, useNavigate } from 'react-router'

import { IconButton, IconLink } from './controls.jsx'
import { LogoMark } from './LogoMark.jsx'

/** The progress ring and count of a live task (a practice in progress): "2/6". */
function Ring({ done, total }) {
  const circumference = 56.5
  const fraction = total > 0 ? Math.min(1, done / total) : 0
  return (
    <span
      role="img"
      aria-label={`${done} of ${total}`}
      className="inline-flex shrink-0 items-center gap-2 rounded-full bg-grouped py-1 pr-3 pl-2 text-footnote font-semibold text-text-secondary"
    >
      <svg viewBox="0 0 24 24" className="size-[1.125rem]" aria-hidden="true">
        <circle cx="12" cy="12" r="9" fill="none" stroke="var(--color-fill)" strokeWidth="3" />
        <circle
          cx="12"
          cy="12"
          r="9"
          fill="none"
          stroke="var(--color-action)"
          strokeWidth="3"
          strokeDasharray={circumference}
          strokeDashoffset={circumference * (1 - fraction)}
          transform="rotate(-90 12 12)"
        />
      </svg>
      <span aria-hidden="true">
        {done}/{total}
      </span>
    </span>
  )
}

/**
 * Back, in the same 44 px spot on every pushed screen (second-redesign-plan.md, 8E.1): it returns to the screen the student came from, so
 * the phone's own back gesture and this arrow do the same thing. A screen opened directly (no earlier screen in the app) falls back to its
 * parent, as a real link.
 */
function BackButton({ to, label }) {
  const location = useLocation()
  const navigate = useNavigate()
  if (location.key !== 'default') {
    return <IconButton label={label} icon={ChevronLeft} onClick={() => navigate(-1)} className="text-action" />
  }
  return <IconLink to={to} label={label} icon={ChevronLeft} className="text-action" />
}

/** The mark that ends every bar: it opens the Assistant. */
function Mark() {
  return (
    <Link
      to="/assistant"
      aria-label="TunzaCV: go to the assistant"
      title="TunzaCV: go to the assistant"
      className="inline-flex h-11 w-11 shrink-0 items-center justify-center rounded-card transition-colors duration-(--duration-fast) ease-standard active:bg-fill active:duration-0"
    >
      <LogoMark size={26} />
    </Link>
  )
}

/**
 * The one bar of the student's shell, the same on every screen (Sprint 8E.1; second-redesign-plan.md): 52 px, a leading control, a title of
 * 17 px semibold, at most two actions, then the mark, which opens the Assistant. In three variants:
 *  - root: a tab's own screen. The leading control is the history menu where the tab has a history (on a phone: from 1024 px the sidebar
 *    shows it) and nothing where it has none. The screen's own heading stays in the page for assistive technology; this title is its sight.
 *  - pushed: every other screen. Back on the left, always 44 px in the same place; the title and one line of context.
 *  - live: a pushed bar that also shows the ring and count of a task under way.
 * `slotRef` is where a screen's actions land (HeaderActions) and where the assistant draws its own title and actions (ShellBar).
 * `history` is `{ label, onOpen }` when a tab's root has a history to open; `always` when the button is to show on a wide screen too
 * (the sidebar is collapsed, Decision 145), else it is the phone's.
 */
export function PageHeader({ variant, title, subtitle, progress, back, settingsTo, history, showDefault, slotRef }) {
  const isRoot = variant === 'root'
  return (
    <div className="mx-auto flex min-h-13 w-full max-w-wide items-center gap-1 px-2 md:px-4">
      {isRoot && history && <IconButton id={history.id} label={history.label} icon={Menu} aria-haspopup="dialog" onClick={history.onOpen} className={history.always ? '' : 'lg:hidden'} />}
      {isRoot && !history && showDefault && <span aria-hidden="true" className="w-2 shrink-0" />}
      {showDefault && isRoot && (
        <p aria-hidden="true" className="min-w-0 grow truncate px-2 text-bar-title font-semibold lg:px-4">
          {title}
        </p>
      )}
      {showDefault && !isRoot && (
        <>
          {back && <BackButton {...back} />}
          <div className="flex min-w-0 grow flex-col px-2">
            <p className="truncate text-bar-title font-semibold">{title}</p>
            {subtitle && <p className="truncate text-footnote text-text-secondary">{subtitle}</p>}
          </div>
          {variant === 'live' && progress && <Ring done={progress.done} total={progress.total} />}
        </>
      )}
      {/* what a screen draws into the bar lands here, among its own items */}
      <div ref={slotRef} className="contents" />
      {showDefault && isRoot && settingsTo && <IconLink to={settingsTo} label="Settings" icon={Settings} className="text-text-secondary lg:hidden" />}
      <Mark />
    </div>
  )
}
