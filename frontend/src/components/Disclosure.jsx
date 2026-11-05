import { ChevronDown } from 'lucide-react'

import { recalledOpen, rememberOpen } from '../historyState.js'

/**
 * A section that opens and closes (T-09; design-system.md §19; `layout.md › Visual hierarchy`: "use progressive disclosure to make layouts
 * cleaner and easier to interact with"): the native `details`, so the keyboard, assistive technology and a page without scripts all work as
 * they always do. Its summary row is at least 44 px, holds the title (a heading) and, under it, one line that says what is inside, and a
 * chevron that turns when it is open. It sits on `grouped`, as a card; what is inside it is rows, never boxes (§2.3 rule 6).
 *
 * @param titleId the id of the heading, which the screen's section can label itself by
 * @param status the line under the title, saying what is inside or what is happening
 * @param titleClass the title's text style: a section's (`title-3`) or a row's (`headline`)
 * @param open whether it starts open; the student's own opening and closing is never undone by a re-render
 * @param memoryKey what the browser's history calls this part (the title when none is given): a part the student opened or closed is
 *   opened or closed again when they come Back to the screen (T-22)
 */
export function Disclosure({
  titleId,
  title,
  status = null,
  open = false,
  memoryKey = null,
  level: Heading = 'h3',
  titleClass = 'text-title-3',
  className = '',
  children,
}) {
  const key = `d:${memoryKey ?? title}`
  return (
    <details
      open={recalledOpen(key) ?? open}
      onToggle={(event) => rememberOpen(key, event.currentTarget.open)}
      className={`group rounded-card bg-grouped ${className}`}
    >
      <summary className="flex min-h-11 cursor-pointer list-none items-center gap-3 rounded-card px-6 py-3 transition-colors duration-(--duration-fast) ease-standard active:bg-fill active:duration-0 [&::-webkit-details-marker]:hidden">
        <span className="flex min-w-0 grow flex-col">
          <Heading id={titleId} className={`${titleClass} wrap-anywhere`}>
            {title}
          </Heading>
          {status && <span className="text-subhead text-text-secondary">{status}</span>}
        </span>
        <ChevronDown
          aria-hidden="true"
          strokeWidth={1.75}
          className="size-[1.25em] shrink-0 text-text-secondary transition-transform duration-(--duration-fast) ease-standard group-open:rotate-180"
        />
      </summary>
      <div className="flex flex-col gap-4 px-6 pb-6">{children}</div>
    </details>
  )
}
