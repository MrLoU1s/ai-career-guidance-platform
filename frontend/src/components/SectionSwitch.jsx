import { Link } from 'react-router'

/**
 * The sections of one area, as links drawn like a segmented control (T-04; design-system.md §19): the CV tab's "Coaching" and "My record
 * and CVs". Each section is an address of its own, so a reload and a saved link keep the place, which is why these are links and not the
 * control's buttons; the look is the same (the `grouped` track, the chosen section `page` with an `edge` boundary and a 600 label) and
 * each is at least 44 px tall. The current one says so (`aria-current`).
 *
 * @param items each `{ to, label }`
 * @param current the `to` of the section being shown
 */
export function SectionSwitch({ label, items, current }) {
  return (
    <nav aria-label={label} className="pt-2">
      <ul className="flex w-full flex-wrap gap-1 rounded-control border-2 border-transparent bg-grouped">
        {items.map((item) => {
          const chosen = item.to === current
          return (
            <li key={item.to} className="min-w-0 shrink grow basis-[5.5rem]">
              <Link
                to={item.to}
                aria-current={chosen ? 'page' : undefined}
                className={
                  'flex min-h-11 items-center justify-center rounded-control border px-2 py-1 text-center wrap-break-word hyphens-none transition-colors ' +
                  'duration-(--duration-fast) ease-standard active:duration-0 ' +
                  (chosen ? 'border-edge bg-page font-semibold text-text' : 'border-transparent text-text active:bg-fill')
                }
              >
                {item.label}
              </Link>
            </li>
          )
        })}
      </ul>
    </nav>
  )
}
