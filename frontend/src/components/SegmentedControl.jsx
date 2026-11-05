import { useRef } from 'react'

/**
 * A segmented control (design-system.md §7 and §17; T-09, T-20): two to five mutually exclusive segments of one or two words. The track
 * is `grouped` (the page's white inside a grouped card, §2.3 rule 5), `radius-control`, with a 2 px inset (a clear border, as the switch's); the chosen segment is `page`
 * with the control's edge and a 600 label; the others are text on the track, `fill` while pressed. Every segment is at least 44 px tall
 * and the segments share the width equally; when text grows (200 %) a segment keeps at least 5.5 rem, so the row wraps onto a second line of segments and a word is never broken in the middle (the look pass).
 *
 * Two kinds, by what the segments do:
 * - `choice` (the default): one value among a few, a radio group (Keep, Flip, Drop on a line of the say-back);
 * - `views`: which part of one screen is shown, tabs (Contents, Preview, Download on a CV version); `panelId(value)` names the part
 *   each tab shows, which the screen renders with `role="tabpanel"` and `aria-labelledby={tabId(value)}`.
 *
 * Either way it is one stop in the Tab order (the chosen segment); the arrow keys, Home and End move the choice, as a native radio
 * group does; nothing waits for a second key.
 *
 * @param options each `{ value, label }`
 */
export function SegmentedControl({ label, options, value, onChange, kind = 'choice', idPrefix, panelId, disabled = false, className = '' }) {
  const track = useRef(null)
  const views = kind === 'views'
  // with nothing chosen yet (a line the student has not decided) the first segment is the one Tab stop, so the control can still be reached
  const anyChosen = options.some((option) => option.value === value)

  function move(event, index) {
    const keys = { ArrowRight: index + 1, ArrowDown: index + 1, ArrowLeft: index - 1, ArrowUp: index - 1, Home: 0, End: options.length - 1 }
    if (!(event.key in keys)) {
      return
    }
    event.preventDefault()
    const next = (keys[event.key] + options.length) % options.length
    onChange(options[next].value)
    track.current?.querySelectorAll('button')[next]?.focus()
  }

  return (
    <div
      ref={track}
      role={views ? 'tablist' : 'radiogroup'}
      aria-label={label}
      className={`flex w-full flex-wrap gap-1 rounded-control border-2 border-transparent bg-grouped in-[.bg-grouped]:bg-page ${className}`}
    >
      {options.map((option, index) => {
        const chosen = option.value === value
        return (
          <button
            key={option.value}
            type="button"
            id={idPrefix ? tabId(idPrefix, option.value) : undefined}
            role={views ? 'tab' : 'radio'}
            aria-selected={views ? chosen : undefined}
            aria-checked={views ? undefined : chosen}
            aria-controls={views && panelId ? panelId(option.value) : undefined}
            tabIndex={chosen || (!anyChosen && index === 0) ? 0 : -1}
            disabled={disabled}
            onClick={() => onChange(option.value)}
            onKeyDown={(event) => move(event, index)}
            className={
              'min-h-11 min-w-0 shrink grow basis-[5.5rem] rounded-control border px-2 py-1 text-center wrap-break-word hyphens-none transition-colors ' +
              'duration-(--duration-fast) ease-standard active:duration-0 disabled:cursor-not-allowed disabled:opacity-40 ' +
              (chosen ? 'border-edge bg-page font-semibold text-text' : 'border-transparent text-text active:bg-fill')
            }
          >
            {option.label}
          </button>
        )
      })}
    </div>
  )
}

/** The id of a tab of a `views` segmented control, for its panel's `aria-labelledby`. */
export function tabId(prefix, value) {
  return `${prefix}-tab-${value}`
}
