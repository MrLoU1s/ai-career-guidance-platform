import { useRef } from 'react'
import { Check } from 'lucide-react'

/**
 * Choice cards (design-system.md §24): one choice among a few that need more than a word each to be told apart, a palette shown in its own
 * colours, a typeface set in its own face. A radio group, as the segmented control is: one stop in the Tab order (the chosen card), the arrow
 * keys, Home and End move the choice, nothing waits for a second key. Each card is at least 44 px, has the control's edge in `edge` and,
 * when chosen, a 2 px edge in the action colour with a tick, so the choice is not carried by colour alone (`color.md`: "nothing is conveyed
 * by colour alone").
 *
 * @param options each `{ value, label, note, face, look }`: `face` is a class that sets the label in its typeface; `look` is `{ palette, mode }`,
 *   which makes the card draw itself in that look (palettes.css lets any element carry the two attributes)
 * @param columns how many cards stand side by side from 480 px (1 or 2)
 */
export function ChoiceCards({ label, options, value, onChange, columns = 1, className = '' }) {
  const group = useRef(null)

  function move(event, index) {
    const keys = { ArrowRight: index + 1, ArrowDown: index + 1, ArrowLeft: index - 1, ArrowUp: index - 1, Home: 0, End: options.length - 1 }
    if (!(event.key in keys)) {
      return
    }
    event.preventDefault()
    const next = (keys[event.key] + options.length) % options.length
    onChange(options[next].value)
    group.current?.querySelectorAll('[role="radio"]')[next]?.focus()
  }

  return (
    <div
      ref={group}
      role="radiogroup"
      aria-label={label}
      className={`grid grid-cols-1 gap-2 ${columns === 2 ? 'min-[30rem]:grid-cols-2' : ''} ${className}`}
    >
      {options.map((option, index) => {
        const chosen = option.value === value
        return (
          <button
            key={option.value}
            type="button"
            role="radio"
            aria-checked={chosen}
            tabIndex={chosen ? 0 : -1}
            data-palette={option.look?.palette}
            data-mode={option.look?.mode}
            onClick={() => onChange(option.value)}
            onKeyDown={(event) => move(event, index)}
            className={
              'flex min-h-11 min-w-0 flex-col gap-2 rounded-card border-2 bg-page p-3 text-left text-text transition-colors ' +
              'duration-(--duration-fast) ease-standard active:duration-0 ' +
              (chosen ? 'border-action' : 'border-edge')
            }
          >
            {option.look !== undefined && <LookSample />}
            <span className="flex items-start gap-2">
              <span className="flex min-w-0 grow flex-col">
                <span className={`font-semibold ${option.face ?? ''}`}>{option.label}</span>
                {option.note && <span className={`text-subhead text-text-secondary ${option.face ?? ''}`}>{option.note}</span>}
              </span>
              {chosen && <Check aria-hidden="true" strokeWidth={2} className="size-[1.25em] shrink-0 text-action" />}
            </span>
          </button>
        )
      })}
    </div>
  )
}

/** A card's small picture of a look: the page, a message of the student's, one of the assistant's and the colour of what can be pressed. */
function LookSample() {
  return (
    <span aria-hidden="true" className="flex flex-col gap-1 rounded-control bg-page p-2">
      <span className="h-3 w-3/5 self-end rounded-full bg-fill" />
      <span className="h-3 w-4/5 rounded-full bg-grouped" />
      <span className="mt-1 flex items-center gap-1">
        <span className="h-3 w-8 rounded-full bg-action" />
        <span className="h-3 w-6 rounded-full bg-separator" />
      </span>
    </span>
  )
}
