import { useState } from 'react'
import { X } from 'lucide-react'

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
      className="flex flex-col gap-4 rounded-2xl border border-border-tint bg-surface p-6 shadow-soft"
    >
      <h2 id={`${id}-title`} className="text-xl">
        {title}
      </h2>
      {children}
      {entries.length > 0 && (
        <ul className="flex flex-wrap gap-2">
          {entries.map((entry, index) => (
            <li
              key={`${index}-${entry}`}
              className={`flex items-center gap-2 rounded-lg border bg-tint py-1 pl-4 pr-2 ${
                entryErrors?.[index] ? 'border-destructive' : 'border-primary'
              }`}
            >
              <span className="break-all">{entry}</span>
              <button
                type="button"
                aria-label={`Remove ${entry}`}
                onClick={() => onChange(entries.filter((_, i) => i !== index))}
                className="rounded p-1 transition duration-150 hover:bg-muted-bg"
              >
                <X aria-hidden="true" className="size-4" />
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
          className="shrink-0 rounded-lg border border-primary px-4 py-2 font-semibold text-ink transition duration-150 hover:bg-muted-bg"
        >
          Add
        </button>
      </div>
      <p id={`${id}-hint`} className="text-muted-ink">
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
