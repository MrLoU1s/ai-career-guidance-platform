import { useState } from 'react'

import { FieldError } from './ui.jsx'

/**
 * What a control needs before it can act, said when it is pressed (T-03, V-44a; design-system.md §7 and §9; Decision 111(a)(10)). The
 * control stays enabled: a control is disabled only while a request is in flight. Pressing it with something missing names what is
 * missing beside that field, marks the field invalid, and moves focus there; the words go as soon as the field is filled. It is the
 * pattern Set password and a CV version already had (K-09, K-10), made one component.
 *
 * @param rules each `{ field, missing, say, focus }`: the id of the field the words sit beside (and are named by, `${field}-missing`),
 *   whether it is missing now, the words, and the id to move focus to when that is not the field itself (the first radio of a group)
 * @returns `check()`, called first in the press's handler: true when something is missing (the handler then stops); `say(field)`, the
 *   words for a field while shown; `field(field, describedBy)`, the props that tie a field to its words
 */
export function useMissing(rules) {
  const [asked, setAsked] = useState(() => new Set())

  function check() {
    const missing = rules.filter((rule) => rule.missing)
    setAsked(new Set(missing.map((rule) => rule.field)))
    if (missing.length === 0) {
      return false
    }
    const first = missing[0]
    document.getElementById(first.focus ?? first.field)?.focus()
    return true
  }

  function say(field) {
    const rule = rules.find((r) => r.field === field)
    return rule?.missing && asked.has(field) ? rule.say : null
  }

  function field(name, describedBy) {
    const shown = say(name) !== null
    const ids = [describedBy, shown ? `${name}-missing` : null].filter(Boolean).join(' ')
    return { 'aria-invalid': shown || undefined, 'aria-describedby': ids || undefined }
  }

  return { check, say, field }
}

/** The words beside a field naming what its control needs, in the error's red with its icon (design-system.md §2.2). */
export function MissingNote({ need, field }) {
  return <FieldError id={`${field}-missing`}>{need.say(field)}</FieldError>
}
