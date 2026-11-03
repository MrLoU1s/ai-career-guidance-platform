import { useCallback, useEffect, useState } from 'react'

import { changePictureEntry, getPicture, removePictureEntry } from '../api.js'
import { describe } from '../errors.js'
import {
  AVOIDED_HEADING,
  BRINGS_HEADING,
  FLIP_TO_AVOID,
  FLIP_TO_WANT,
  MAKE_MILD,
  MAKE_STRONG,
  MILD,
  PICTURE_EMPTY,
  PICTURE_INTRO,
  PICTURE_LOADING,
  PICTURE_READING,
  PICTURE_TITLE,
  REMOVE,
  STRONG,
  WANTED_HEADING,
  sourceOf,
} from '../pictureText.js'
import { ErrorMessage, secondaryButtonClass } from './ui.jsx'

/** One kind of work in the picture, with what it came from and the controls that change or remove it. */
function WorkEntry({ entry, direction, busy, onChange, onRemove }) {
  const other = direction === 'for' ? 'against' : 'for'
  return (
    <li className="flex flex-col gap-2 rounded-xl border border-border-tint bg-tint px-4 py-3">
      <div className="flex flex-wrap items-baseline justify-between gap-2">
        <span className="font-semibold">{entry.label}</span>
        <span className="text-sm text-muted-ink">{entry.strength === 'strong' ? STRONG : MILD}</span>
      </div>
      <p className="text-sm text-muted-ink">
        {sourceOf(entry.source, entry.origin)}
        {entry.words ? `: “${entry.words}”` : ''}
      </p>
      <div className="flex flex-wrap gap-2">
        <button type="button" disabled={busy} className={secondaryButtonClass} onClick={() => onChange(entry, other, entry.strength)}>
          {direction === 'for' ? FLIP_TO_AVOID : FLIP_TO_WANT}
        </button>
        <button
          type="button"
          disabled={busy}
          className={secondaryButtonClass}
          onClick={() => onChange(entry, direction, entry.strength === 'strong' ? 'mild' : 'strong')}
        >
          {entry.strength === 'strong' ? MAKE_MILD : MAKE_STRONG}
        </button>
        <button type="button" disabled={busy} className={secondaryButtonClass} onClick={() => onRemove(entry.id)}>
          {REMOVE}
        </button>
      </div>
    </li>
  )
}

function WorkList({ heading, entries, direction, busy, onChange, onRemove }) {
  if (entries.length === 0) {
    return null
  }
  return (
    <div className="flex flex-col gap-2">
      <h3 className="text-sm font-semibold uppercase tracking-wide text-muted-ink">{heading}</h3>
      <ul aria-label={heading} className="flex flex-col gap-2">
        {entries.map((entry) => (
          <WorkEntry key={entry.id} entry={entry} direction={direction} busy={busy} onChange={onChange} onRemove={onRemove} />
        ))}
      </ul>
    </div>
  )
}

/**
 * "The work I want" on the Profile screen (Decision 102(c), R-3; item 6B.3): the kinds of work the student wants and would rather
 * avoid, each with where it came from and the words it came from, which they can turn round, make stronger or milder, or remove; and
 * what they bring, read from their own words, which they can remove. Nothing is added here: the picture is fed only by what the
 * student saves and keeps elsewhere. No score, number or fit label is shown.
 */
export function PicturePanel() {
  const [picture, setPicture] = useState({ state: 'loading', data: null })
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState(null)

  const load = useCallback(() => {
    getPicture()
      .then((data) => setPicture({ state: 'ready', data }))
      .catch((failure) => {
        setPicture({ state: 'failed', data: null })
        setError(describe(failure))
      })
  }, [])

  useEffect(load, [load])

  async function act(work) {
    setBusy(true)
    setError(null)
    try {
      await work()
      load()
    } catch (failure) {
      setError(describe(failure))
    } finally {
      setBusy(false)
    }
  }

  const change = (entry, direction, strength) => act(() => changePictureEntry(entry.id, direction, strength))
  const remove = (id) => act(() => removePictureEntry(id))
  const data = picture.data
  const empty = data && data.wanted.length === 0 && data.avoided.length === 0 && data.brings.length === 0

  return (
    <section
      id="the-work-i-want"
      aria-labelledby="the-work-i-want-title"
      className="flex flex-col gap-4 rounded-2xl border border-border-tint bg-surface p-6 shadow-soft"
    >
      <h2 id="the-work-i-want-title" className="text-xl">
        {PICTURE_TITLE}
      </h2>
      <p className="text-muted-ink">{PICTURE_INTRO}</p>
      {picture.state === 'loading' && (
        <p role="status" className="text-muted-ink">
          {PICTURE_LOADING}
        </p>
      )}
      {picture.state === 'ready' && (
        <>
          {empty && <p>{PICTURE_EMPTY}</p>}
          {data.reading && <p role="status">{PICTURE_READING}</p>}
          <WorkList heading={WANTED_HEADING} entries={data.wanted} direction="for" busy={busy} onChange={change} onRemove={remove} />
          <WorkList heading={AVOIDED_HEADING} entries={data.avoided} direction="against" busy={busy} onChange={change} onRemove={remove} />
          {data.brings.length > 0 && (
            <div className="flex flex-col gap-2">
              <h3 className="text-sm font-semibold uppercase tracking-wide text-muted-ink">{BRINGS_HEADING}</h3>
              <ul aria-label={BRINGS_HEADING} className="flex flex-col gap-2">
                {data.brings.map((fact) => (
                  <li
                    key={fact.id}
                    className="flex flex-wrap items-center justify-between gap-4 rounded-xl border border-border-tint bg-tint px-4 py-2"
                  >
                    <span className="min-w-0 break-words">{fact.content}</span>
                    <button type="button" disabled={busy} onClick={() => remove(fact.id)} className={secondaryButtonClass}>
                      {REMOVE}
                    </button>
                  </li>
                ))}
              </ul>
            </div>
          )}
        </>
      )}
      <ErrorMessage>{error}</ErrorMessage>
    </section>
  )
}
