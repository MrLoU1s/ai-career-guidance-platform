import { ChevronLeft, Settings } from 'lucide-react'
import { Link, useLocation, useNavigate } from 'react-router'

import { IconButton, IconLink } from './controls.jsx'
import { LogoMark } from './LogoMark.jsx'
import { UserAvatar } from './UserAvatar.jsx'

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

/** Back, in the same 44 px spot on every pushed screen: to its parent, or, for a reference page, to wherever the student came from. */
function BackButton({ to, history, label }) {
  const location = useLocation()
  const navigate = useNavigate()
  if (history && location.key !== 'default') {
    return <IconButton label={label} icon={ChevronLeft} onClick={() => navigate(-1)} className="text-action" />
  }
  return <IconLink to={to} label={label} icon={ChevronLeft} className="text-action" />
}

/**
 * The one header of the student's shell, in three variants (the redesign, phase 1):
 *  - root: the five areas. The mark on the left, the large title, and the student's face on the right (the gear on the "You" screen, where
 *    the face would point at itself). The screen's own heading stays in the page for assistive technology; this title is its sight.
 *  - pushed: every other screen. Back on the left, always 44 px in the same place; the title and one line of context; up to two actions.
 *  - live: a pushed header that also shows the ring and count of a task under way.
 * `slotRef` is where a screen's actions land (HeaderActions) and where the assistant draws its own controls (ShellBar).
 */
export function PageHeader({ variant, title, subtitle, progress, back, settingsTo, profileTo, showDefault, slotRef }) {
  const isRoot = variant === 'root'
  return (
    <div className="mx-auto flex min-h-14 w-full max-w-wide items-center gap-1 px-2 md:px-4">
      {showDefault && isRoot && (
        <>
          <LogoMark size={28} className="ml-2 lg:hidden" />
          <p aria-hidden="true" className="min-w-0 grow truncate px-2 text-title-1 lg:px-0">
            {title}
          </p>
        </>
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
      {/* what a screen draws into the header lands here, among its own items */}
      <div ref={slotRef} className="contents" />
      {showDefault && isRoot && settingsTo && (
        <IconLink to={settingsTo} label="Settings" icon={Settings} className="text-text-secondary" />
      )}
      {showDefault && isRoot && profileTo && (
        <Link to={profileTo} aria-label="You" className="inline-flex size-11 shrink-0 items-center justify-center rounded-full active:bg-fill lg:hidden">
          <UserAvatar size="md" />
        </Link>
      )}
    </div>
  )
}
