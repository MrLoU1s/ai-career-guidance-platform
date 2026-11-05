import { useEffect, useState } from 'react'
import { Link } from 'react-router'

import { usePlatformDown } from '../platformStatus.js'
import { Button, buttonClass } from './controls.jsx'
import { ErrorMessage } from './ui.jsx'

// The states a screen is in when it has nothing to show yet, or nothing to show at all (T-15, T-32; design-system.md §20): a skeleton in
// the shape of what is coming, a failed load with its own "Try again", an empty place that ends in the button it names. Every value is a
// token; nothing shimmers (the banned list, item 12) and no spinner stands alone.

/** After this long with nothing to show, a loading place says that it is slower than usual (T-32: "when slow, a blank page with one sentence"). */
export const SLOW_AFTER_MS = 8_000
export const SLOW = 'This is taking longer than usual. It is still loading.'

/** One placeholder shape: `fill`, the radius of a control, no animation. The size comes from the classes it is given. */
export function Skeleton({ className = '' }) {
  return <span aria-hidden="true" className={`block rounded-control bg-fill ${className}`} />
}

const LINE_WIDTHS = ['w-full', 'w-11/12', 'w-3/4', 'w-5/6', 'w-2/3']

/** Lines of text still to come: the last one shorter, as a paragraph ends. */
export function SkeletonText({ lines = 3, className = '' }) {
  return (
    <span aria-hidden="true" className={`flex max-w-reading flex-col gap-2 ${className}`}>
      {Array.from({ length: lines }, (_, index) => (
        <Skeleton key={index} className={`h-4 ${index === lines - 1 && lines > 1 ? 'w-2/3' : LINE_WIDTHS[index % LINE_WIDTHS.length]}`} />
      ))}
    </span>
  )
}

/**
 * A conversation still to come: the student's turn, a compact bubble on the right as it will sit, then the answer's lines on the page, with
 * no bubble, as the answer will be (design-system.md §8). No shape moves when the thread arrives into its place.
 */
export function SkeletonThread() {
  return (
    <span aria-hidden="true" className="flex flex-col gap-8">
      <span className="flex justify-end">
        <Skeleton className="h-11 w-2/3 rounded-card sm:w-1/3" />
      </span>
      <SkeletonText lines={4} />
    </span>
  )
}

/** A card still to come: a title and a few lines, on the grouped surface, as a loaded card sits. */
export function SkeletonCard({ lines = 2 }) {
  return (
    <span aria-hidden="true" className="flex flex-col gap-3 rounded-card bg-grouped p-6">
      <Skeleton className="h-5 w-1/3" />
      <SkeletonText lines={lines} />
    </span>
  )
}

/** Rows of a list still to come, each a title and a shorter line under it, with the hairlines the loaded rows have. */
export function SkeletonRows({ rows = 3 }) {
  return (
    <span aria-hidden="true" className="flex flex-col">
      {Array.from({ length: rows }, (_, index) => (
        <span key={index} className="flex flex-col gap-2 border-t border-separator py-3 first:border-t-0">
          <Skeleton className="h-4 w-2/3" />
          <Skeleton className="h-3 w-1/3" />
        </span>
      ))}
    </span>
  )
}

/**
 * A place that is still loading (T-15; `loading.md › Best practices`: "show something as soon as possible"): the skeleton the screen gives
 * it, hidden from assistive technology, and the words that say what is loading, read out politely, never seen unless the wait is long.
 * After `SLOW_AFTER_MS` the words are seen as well, with a sentence that says the wait is longer than usual.
 *
 * @param what the words for what is loading ("Loading your profile…")
 */
export function Loading({ what, children, className = '' }) {
  const [slow, setSlow] = useState(false)
  useEffect(() => {
    const timer = setTimeout(() => setSlow(true), SLOW_AFTER_MS)
    return () => clearTimeout(timer)
  }, [])
  return (
    <div role="status" aria-busy="true" className={`flex flex-col gap-4 ${className}`}>
      <span className={slow ? 'text-subhead text-text-secondary' : 'sr-only'}>{slow ? `${what} ${SLOW}` : what}</span>
      {children}
    </div>
  )
}

/**
 * A failed load (T-32): the reason in the error's red, and its own "Try again". While the platform is not answering at all, the shell
 * has already said so once, so the place does not say it again in red: it says it is not loaded, with the same "Try again".
 *
 * @param children the reason, as the screen's `describe` made it
 * @param onRetry reads it again; may return a promise, which holds the button busy until it settles
 */
export function LoadFailed({ children, onRetry, what = 'This', className = '' }) {
  const down = usePlatformDown()
  return (
    <div className={`flex flex-col items-start gap-3 ${className}`}>
      {down ? <p className="text-text-secondary">{`${what} has not loaded.`}</p> : <ErrorMessage>{children}</ErrorMessage>}
      <Button onClick={onRetry}>Try again</Button>
    </div>
  )
}

/**
 * A place with nothing in it yet (T-15; `writing.md › Best practices`: "provide clear next steps on any blank screens"): what is missing,
 * and the button or link that does what the words say.
 */
export function EmptyState({ children, action = null, className = '' }) {
  return (
    <div className={`flex flex-col items-start gap-3 ${className}`}>
      <p className="text-text-secondary">{children}</p>
      {action}
    </div>
  )
}

/** The link an empty place ends in, drawn as the secondary button. */
export function EmptyAction({ to, state, onClick, children }) {
  return (
    <Link to={to} state={state} onClick={onClick} className={buttonClass('secondary')}>
      {children}
    </Link>
  )
}
