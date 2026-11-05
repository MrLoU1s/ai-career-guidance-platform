import { useState } from 'react'
import { X } from 'lucide-react'

import { buttonClass } from './controls.jsx'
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
 */
export function EntryGroup({ id, title, entries, onChange, addLabel, hint, error, entryErrors, children }) {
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
    <section
      aria-labelledby={`${id}-title`}
      className="flex flex-col gap-4 rounded-card bg-grouped p-6"
    >
      <h2 id={`${id}-title`} className="text-title-2">
        {title}
      </h2>
      {children}
      {entries.length > 0 && (
        <ul className="flex flex-wrap gap-2">
          {entries.map((entry, index) => (
            <li
              key={`${index}-${entry}`}
              className={`flex items-center gap-2 rounded-full bg-page py-1 pr-2 pl-4 ${
                entryErrors?.[index] ? 'border border-danger' : ''
              }`}
            >
              <span className="break-all">{entry}</span>
              <button
                type="button"
                aria-label={`Remove ${entry}`}
                onClick={() => onChange(entries.filter((_, i) => i !== index))}
                className="rounded-control p-1 transition-colors duration-(--duration-fast) ease-standard hover:bg-fill"
              >
                <X aria-hidden="true" strokeWidth={1.75} className="size-[1.25em]" />
              </button>
            </li>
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
    </section>
  )
}
