import { useState } from 'react'

import { LabelChip, buttonClass } from './controls.jsx'
import { FieldError, inputClass } from './ui.jsx'

/** A short look at an entry, so an error can say which one it is about without repeating a long text. */
function preview(entry) {
  return entry.length > 30 ? `${entry.slice(0, 30)}…` : entry
}

/**
 * One list of short entries in the student's own words (Figure 4.15): the entries as removable chips, then an input
 * with an Add button. Nothing here enforces a cap: the hint states the caps and the server enforces them, so a
 * broken cap is reported by the server, on the exact entry, and nothing is saved (FR-02; UC-02).
 *
 * @param error the server's message about the whole list (for example "at most 8 entries")
 * @param entryErrors the server's messages about single entries, by position
 * @param children shown above the chips (the programme, in Course history)
 * @param footer shown at the foot of the card (the section's own Save, T-14)
 * @param bare no card and no title of its own: the group sits inside an accordion that names it (the redesign's About you)
 */
export function EntryGroup({ id, title, entries, onChange, addLabel, hint, error, entryErrors, children, footer = null, bare = false }) {
  const [text, setText] = useState('')
  const problems = Object.entries(entryErrors ?? {})

  function add() {
    const value = text.trim()
    if (value === '') {
      setText('')
      return
    }
    onChange([...entries, value])
    setText('')
  }

  return (
    <Frame bare={bare} id={id} title={title}>
      {children}
      {entries.length > 0 && (
        <ul className="flex flex-wrap gap-2">
          {entries.map((entry, index) => (
            <LabelChip
              as="li"
              key={`${index}-${entry}`}
              error={Boolean(entryErrors?.[index])}
              removeLabel={`Remove ${entry}`}
              onRemove={() => onChange(entries.filter((_, i) => i !== index))}
            >
              {entry}
            </LabelChip>
          ))}
        </ul>
      )}
      <div className="flex gap-2">
        <label htmlFor={`${id}-input`} className="sr-only">
          {addLabel}
        </label>
        <input
          id={`${id}-input`}
          type="text"
          value={text}
          placeholder={`${addLabel}…`}
          aria-describedby={`${id}-hint`}
          onChange={(event) => setText(event.target.value)}
          onKeyDown={(event) => {
            // Enter adds the entry; it must not save the whole profile.
            if (event.key === 'Enter') {
              event.preventDefault()
              add()
            }
          }}
          className={inputClass}
        />
        <button
          type="button"
          onClick={add}
          className={buttonClass('secondary', 'shrink-0')}
        >
          Add
        </button>
      </div>
      <p id={`${id}-hint`} className="text-text-secondary">
        {hint}
      </p>
      <div aria-live="polite" className="flex flex-col gap-2">
        <FieldError>{error}</FieldError>
        {problems.map(([index, message]) => (
          <FieldError key={index}>{`“${preview(entries[index] ?? '')}”: ${message}`}</FieldError>
        ))}
      </div>
      {footer}
    </Frame>
  )
}

function Frame({ bare, id, title, children }) {
  if (bare) {
    return (
      <section aria-labelledby={`${id}-title`} className="flex flex-col gap-4">
        {children}
      </section>
    )
  }
  return (
    <section aria-labelledby={`${id}-title`} className="flex flex-col gap-4 rounded-card bg-grouped p-6">
      <h2 id={`${id}-title`} className="text-title-2">
        {title}
      </h2>
      {children}
    </section>
  )
}
