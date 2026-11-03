import { Fragment, useEffect, useRef, useState } from 'react'
import { useLocation, useNavigate } from 'react-router'

import { continueAfterInterestCheck, getInterestCheck, nextInterestQuestion, saveInterestResult } from '../api.js'
import { ErrorMessage, PrimaryButton, secondaryButtonClass } from '../components/ui.jsx'
import { describe } from '../errors.js'
import {
  CLEAR_HINT,
  ALL_DONE,
  BACK,
  CANCEL_EDIT,
  CHECK_HEADING,
  CONTINUE,
  DROP,
  DROPPED,
  EDIT,
  EDIT_LABEL,
  FINISH,
  FINISH_NOW,
  FLAT,
  FROM_ANSWERS,
  INTRO_PARAGRAPHS,
  KEEP,
  KEPT,
  LICENCE_PHRASE,
  LOADING,
  MAX_FACET,
  MAX_OWN_WORDS,
  NEXT,
  NO_FACETS,
  NOT_NOW,
  OWN_WORDS_LABEL,
  PART2_HEADING,
  PART2_LEAD,
  PILOT_LABEL,
  QUESTIONS_UNAVAILABLE,
  SAVE_EDIT,
  SAVING,
  SAYBACK_HEADING,
  SAYBACK_LEAD,
  SAYING_BACK,
  START,
  TAKE_AGAIN,
  TRY_AGAIN,
  WRITING,
  progress,
  questionProgress,
} from '../interestText.js'

// The interest check (Decisions 83 and 95; screen /interests). Part 1 is the O*NET Mini Interest Profiler's 30 activities, one at a
// time, with a progress line and Back. Part 2 is written by the language model: after the 30 the server asks it for a question, the
// student taps a choice or answers in their own words, and the next question builds on the answers, up to the server's limit or until
// the student presses Finish now. Then the model says back a few lines (facets), each shown with the questions and answers it came
// from, and the student keeps, edits or drops each. Nothing is kept until the student presses Finish, and then only the six sums, the
// date and the lines they kept, so leaving before the end saves nothing and everything is held in this screen's memory alone. If the
// questions cannot be had, the result is saved without them. The activities, the five answers and the licence's attribution are the
// server's, shown as sent; the introduction and the words of part 2 are Decisions 83(g)(2) and 95(g).
//
// It is reached from the exploration conversation (the router state names the conversation, and finishing or pressing Not now tells
// it, so the flow goes on there), from the Profile and Recommendations screens and from the Dashboard. The state also says where to
// go afterwards: `back` for Not now and `done` for a finished check.

export function InterestCheck() {
  const location = useLocation()
  const navigate = useNavigate()
  const origin = location.state ?? {}
  const [check, setCheck] = useState({ state: 'loading', data: null, error: null })
  // intro, items (part 1), lead (the words before the first question), question, sayback, distress, done (Finish), flat
  const [phase, setPhase] = useState('intro')
  // Waiting for the server: for a question, for the say-back, or for the result to be saved.
  const [busy, setBusy] = useState(null)
  const [index, setIndex] = useState(0)
  const [answers, setAnswers] = useState([])
  // The questions answered so far, in order: {question, choices, choice, ownWords}.
  const [asked, setAsked] = useState([])
  // The question on the screen, from the server, and the student's answer to it so far.
  const [pending, setPending] = useState(null)
  const [choice, setChoice] = useState(null)
  const [ownWords, setOwnWords] = useState('')
  // The say-back's lines: {text, from, status: 'open' | 'kept' | 'dropped', edited}; null until there is a say-back.
  const [facets, setFacets] = useState(null)
  const [editing, setEditing] = useState(null)
  const [draft, setDraft] = useState('')
  // The last request for a question that failed, so Try again can repeat it.
  const [failed, setFailed] = useState(null)
  const [message, setMessage] = useState(null)
  const [pilot, setPilot] = useState(false)
  const [error, setError] = useState(null)
  const heading = useRef(null)

  useEffect(() => {
    let current = true
    getInterestCheck()
      .then((data) => current && setCheck({ state: 'ready', data, error: null }))
      .catch((failure) => current && setCheck({ state: 'failed', data: null, error: describe(failure) }))
    return () => {
      current = false
    }
  }, [])

  // A new activity or question takes the keyboard focus, so a screen reader announces it and the keyboard starts at its choices.
  useEffect(() => {
    if (['items', 'lead', 'question', 'sayback', 'distress', 'done'].includes(phase)) {
      heading.current?.focus()
    }
  }, [phase, index, pending])

  const items = check.data?.items ?? []
  const choices = check.data?.answers ?? []
  const item = items[index]
  const chosen = answers[index]
  const waiting = busy !== null

  async function leave(outcome, destination) {
    if (origin.conversationId != null) {
      try {
        await continueAfterInterestCheck(origin.conversationId, outcome)
      } catch {
        // The conversation is shown as it is; the student can press the triage button again.
      }
      navigate(`/guidance/${origin.conversationId}`)
      return
    }
    navigate(destination)
  }

  function start() {
    setAnswers([])
    setIndex(0)
    setAsked([])
    setPending(null)
    setFacets(null)
    setFailed(null)
    setMessage(null)
    setPilot(false)
    setError(null)
    setPhase('items')
  }

  /** Shows a question the server sent, with the answer the student gave it before if they came back to it. */
  function show(question, previous = null) {
    setPending(question)
    setChoice(previous?.choice ?? null)
    setOwnWords(previous?.ownWords ?? '')
    setPhase('question')
  }

  /**
   * Asks the server what follows these answers: the next question, the say-back, or the fixed message for an answer suggesting
   * distress. On a failure the screen offers Try again and Finish now.
   */
  async function ask(nextAsked, finish) {
    setError(null)
    setFailed(null)
    setBusy(finish ? 'sayback' : 'question')
    try {
      const next = await nextInterestQuestion({ answers, asked: nextAsked, finish })
      setAsked(nextAsked)
      if (next.next === 'question') {
        show(next.question)
      } else if (next.next === 'distress') {
        setMessage(next.message)
        setPhase('distress')
      } else if (next.facets.length === 0) {
        // nothing to say back: the result is saved as the check's first part alone, and earlier lines are left as they were
        setFacets(null)
        setMessage(NO_FACETS)
        setPhase('done')
      } else {
        setFacets(next.facets.map((facet) => ({ ...facet, status: 'open', edited: false })))
        setPhase('sayback')
      }
    } catch (failure) {
      setFailed({ asked: nextAsked, finish })
      setError(failure?.status == null || failure.status >= 500 ? QUESTIONS_UNAVAILABLE : describe(failure))
    } finally {
      setBusy(null)
    }
  }

  async function advance(event) {
    event.preventDefault()
    if (chosen === undefined || waiting) {
      return
    }
    if (index < items.length - 1) {
      setIndex(index + 1)
      return
    }
    setPhase('lead')
  }

  async function answer(event) {
    event.preventDefault()
    const words = ownWords.trim()
    if (waiting || (choice === null && words === '')) {
      return
    }
    await ask([...asked, { question: pending.text, choices: pending.choices, choice, ownWords: words === '' ? null : words }], false)
  }

  /** Ends the questions here: with none answered the result is saved without them, otherwise the model says back what it has. */
  async function finishNow() {
    if (asked.length === 0) {
      setFacets(null)
      setMessage(null)
      setError(null)
      setPhase('done')
      return
    }
    await ask(asked, true)
  }

  /** Back across both parts: from a question to the one before it, from the first question to the lead, from the lead to the 30th. */
  function back() {
    setError(null)
    setFailed(null)
    if (phase === 'lead') {
      setIndex(items.length - 1)
      setPhase('items')
      return
    }
    if (asked.length === 0) {
      setPhase('lead')
      return
    }
    const previous = asked[asked.length - 1]
    setAsked(asked.slice(0, -1))
    setFacets(null)
    show({ number: asked.length, of: check.data.maxQuestions, text: previous.question, choices: previous.choices }, previous)
  }

  function decide(position, status) {
    setFacets((current) => current.map((facet, i) => (i === position ? { ...facet, status } : facet)))
  }

  function saveEdit(position) {
    const text = draft.trim()
    if (text === '' || text.length > MAX_FACET) {
      return
    }
    setFacets((current) =>
      current.map((facet, i) => (i === position ? { ...facet, text, edited: facet.edited || text !== facet.text, status: 'kept' } : facet)),
    )
    setEditing(null)
  }

  async function finish() {
    setBusy('saving')
    setError(null)
    try {
      // Decision 102(a): a line kept in the model's own words carries the direction and strength the model gave it; an edited one
      // is sent without them, and the server has it labelled again from the student's words.
      const kept =
        facets === null
          ? null
          : facets
              .filter((f) => f.status === 'kept')
              .map((f) =>
                f.edited ? { text: f.text, edited: true } : { text: f.text, edited: false, direction: f.direction, strength: f.strength },
              )
      const saved = await saveInterestResult({ answers, facets: kept, pilot: check.data.pilotEnabled && pilot })
      if (saved?.saved === false) {
        setPhase('flat')
        return
      }
      await leave('done', origin.done ?? '/recommendations')
    } catch (failure) {
      setError(describe(failure))
    } finally {
      setBusy(null)
    }
  }

  const status = (
    <div aria-live="polite">
      <ErrorMessage>{error}</ErrorMessage>
      {busy === 'question' && (
        <p role="status" className="text-muted-ink">
          {WRITING}
        </p>
      )}
      {busy === 'sayback' && (
        <p role="status" className="text-muted-ink">
          {SAYING_BACK}
        </p>
      )}
      {busy === 'saving' && (
        <p role="status" className="text-muted-ink">
          {SAVING}
        </p>
      )}
    </div>
  )

  const retry = failed && (
    <button type="button" className={secondaryButtonClass} disabled={waiting} onClick={() => ask(failed.asked, failed.finish)}>
      {TRY_AGAIN}
    </button>
  )

  return (
    <div className="flex max-w-2xl flex-col gap-6">
      <h1 className="text-3xl">{CHECK_HEADING}</h1>

      {check.state === 'loading' && (
        <p role="status" className="text-muted-ink">
          {LOADING}
        </p>
      )}
      {check.state === 'failed' && <ErrorMessage>{check.error}</ErrorMessage>}

      {check.state === 'ready' && phase === 'intro' && (
        <section aria-label="Introduction" className="flex flex-col gap-4">
          {INTRO_PARAGRAPHS.map((paragraph) => (
            <p key={paragraph}>{paragraph}</p>
          ))}
          <div className="flex flex-wrap items-center gap-4">
            <PrimaryButton type="button" onClick={start}>
              {START}
            </PrimaryButton>
            <button type="button" className={secondaryButtonClass} onClick={() => leave('declined', origin.back ?? '/dashboard')}>
              {NOT_NOW}
            </button>
          </div>
        </section>
      )}

      {check.state === 'ready' && phase === 'items' && item !== undefined && (
        <form onSubmit={advance} className="flex flex-col gap-6">
          <div className="flex flex-col gap-2">
            <p role="status" className="text-muted-ink">
              {progress(index + 1, items.length)}
            </p>
            <div aria-hidden="true" className="h-2 rounded-full bg-muted-bg">
              <div className="h-2 rounded-full bg-primary" style={{ width: `${((index + 1) / items.length) * 100}%` }} />
            </div>
          </div>
          <fieldset className="flex flex-col gap-2" disabled={waiting} aria-describedby="clear-hint">
            <legend ref={heading} tabIndex={-1} className="mb-4 rounded font-heading text-2xl font-semibold">
              {item.text}
            </legend>
            {choices.map((option) => (
              <label
                key={option.score}
                className={`flex cursor-pointer items-center gap-4 rounded-xl border px-4 py-2 transition duration-150 hover:bg-muted-bg ${
                  chosen === option.score ? 'border-primary bg-tint' : 'border-border-tint bg-surface'
                }`}
              >
                <input
                  type="radio"
                  name="answer"
                  value={option.score}
                  checked={chosen === option.score}
                  onChange={() => {}}
                  onClick={() =>
                    setAnswers((current) =>
                      Object.assign([...current], { [index]: current[index] === option.score ? undefined : option.score }),
                    )
                  }
                  className="size-4 shrink-0 accent-primary"
                />
                {option.label}
              </label>
            ))}
            <p id="clear-hint" className="text-muted-ink">
              {CLEAR_HINT}
            </p>
          </fieldset>
          {status}
          <div className="flex flex-wrap items-center gap-4">
            <button type="button" className={secondaryButtonClass} disabled={index === 0 || waiting} onClick={() => setIndex(index - 1)}>
              {BACK}
            </button>
            <PrimaryButton type="submit" disabled={chosen === undefined || waiting}>
              {NEXT}
            </PrimaryButton>
          </div>
        </form>
      )}

      {check.state === 'ready' && phase === 'lead' && (
        <section aria-label="Part 2" className="flex flex-col gap-6">
          <p ref={heading} tabIndex={-1} className="rounded">
            <strong>{PART2_HEADING}</strong> {PART2_LEAD}
          </p>
          {status}
          <div className="flex flex-wrap items-center gap-4">
            <button type="button" className={secondaryButtonClass} disabled={waiting} onClick={back}>
              {BACK}
            </button>
            <button type="button" className={secondaryButtonClass} disabled={waiting} onClick={finishNow}>
              {FINISH_NOW}
            </button>
            {retry}
            <PrimaryButton type="button" disabled={waiting} onClick={() => ask([], false)}>
              {CONTINUE}
            </PrimaryButton>
          </div>
        </section>
      )}

      {check.state === 'ready' && phase === 'question' && pending !== null && (
        <form onSubmit={answer} aria-label="Question" className="flex flex-col gap-6">
          <div className="flex flex-col gap-2">
            <p role="status" className="text-muted-ink">
              {questionProgress(pending.number, pending.of)}
            </p>
            <div aria-hidden="true" className="h-2 rounded-full bg-muted-bg">
              <div className="h-2 rounded-full bg-primary" style={{ width: `${(pending.number / pending.of) * 100}%` }} />
            </div>
          </div>
          <fieldset className="flex flex-col gap-2" disabled={waiting} aria-describedby="clear-hint">
            <legend ref={heading} tabIndex={-1} className="mb-4 rounded font-heading text-2xl font-semibold">
              {pending.text}
            </legend>
            {pending.choices.map((option, position) => (
              <label
                key={option}
                className={`flex cursor-pointer items-center gap-4 rounded-xl border px-4 py-2 transition duration-150 hover:bg-muted-bg ${
                  choice === position ? 'border-primary bg-tint' : 'border-border-tint bg-surface'
                }`}
              >
                <input
                  type="radio"
                  name="choice"
                  checked={choice === position}
                  onChange={() => {}}
                  onClick={() => setChoice((current) => (current === position ? null : position))}
                  className="size-4 shrink-0 accent-primary"
                />
                {option}
              </label>
            ))}
            <p id="clear-hint" className="text-muted-ink">
              {CLEAR_HINT}
            </p>
            <label className="mt-2 flex flex-col gap-2">
              <span className="text-muted-ink">{OWN_WORDS_LABEL}</span>
              <textarea
                value={ownWords}
                maxLength={MAX_OWN_WORDS}
                rows={2}
                onChange={(event) => setOwnWords(event.target.value)}
                className="rounded-xl border border-border-tint bg-surface px-4 py-2"
              />
            </label>
          </fieldset>
          {status}
          <div className="flex flex-wrap items-center gap-4">
            <button type="button" className={secondaryButtonClass} disabled={waiting} onClick={back}>
              {BACK}
            </button>
            <button type="button" className={secondaryButtonClass} disabled={waiting} onClick={finishNow}>
              {FINISH_NOW}
            </button>
            {retry}
            <PrimaryButton type="submit" disabled={waiting || (choice === null && ownWords.trim() === '')}>
              {NEXT}
            </PrimaryButton>
          </div>
        </form>
      )}

      {check.state === 'ready' && phase === 'sayback' && facets !== null && (
        <section aria-label={SAYBACK_HEADING} className="flex flex-col gap-6">
          <div className="flex flex-col gap-2">
            <h2 ref={heading} tabIndex={-1} className="rounded text-xl">
              {SAYBACK_HEADING}
            </h2>
            <p>{SAYBACK_LEAD}</p>
          </div>
          <ul className="flex flex-col gap-4">
            {facets.map((facet, position) => (
              <li
                key={position}
                className={`flex flex-col gap-2 rounded-xl border px-4 py-4 ${
                  facet.status === 'kept' ? 'border-primary bg-tint' : 'border-border-tint bg-surface'
                }`}
              >
                {editing === position ? (
                  <label className="flex flex-col gap-2">
                    <span className="text-muted-ink">{EDIT_LABEL}</span>
                    <textarea
                      value={draft}
                      maxLength={MAX_FACET}
                      rows={2}
                      onChange={(event) => setDraft(event.target.value)}
                      className="rounded-xl border border-border-tint bg-surface px-4 py-2"
                    />
                  </label>
                ) : (
                  <p className={`font-semibold ${facet.status === 'dropped' ? 'text-muted-ink line-through' : ''}`}>{facet.text}</p>
                )}
                <div className="text-sm text-muted-ink">
                  <p>{FROM_ANSWERS}</p>
                  <ul className="list-disc pl-6">
                    {facet.from
                      .filter((number) => asked[number - 1] !== undefined)
                      .map((number) => {
                        const one = asked[number - 1]
                        const said = [one.choice === null ? null : one.choices[one.choice], one.ownWords].filter(Boolean).join('; ')
                        return (
                          <li key={number}>
                            {one.question} <span className="text-ink">{said}</span>
                          </li>
                        )
                      })}
                  </ul>
                </div>
                <div className="flex flex-wrap items-center gap-2">
                  {editing === position ? (
                    <>
                      <button type="button" className={secondaryButtonClass} disabled={draft.trim() === ''} onClick={() => saveEdit(position)}>
                        {SAVE_EDIT}
                      </button>
                      <button type="button" className={secondaryButtonClass} onClick={() => setEditing(null)}>
                        {CANCEL_EDIT}
                      </button>
                    </>
                  ) : (
                    <>
                      <button
                        type="button"
                        aria-pressed={facet.status === 'kept'}
                        className={secondaryButtonClass}
                        onClick={() => decide(position, 'kept')}
                      >
                        {facet.status === 'kept' ? KEPT : KEEP}
                      </button>
                      <button
                        type="button"
                        className={secondaryButtonClass}
                        onClick={() => {
                          setDraft(facet.text)
                          setEditing(position)
                        }}
                      >
                        {EDIT}
                      </button>
                      <button
                        type="button"
                        aria-pressed={facet.status === 'dropped'}
                        className={secondaryButtonClass}
                        onClick={() => decide(position, 'dropped')}
                      >
                        {facet.status === 'dropped' ? DROPPED : DROP}
                      </button>
                    </>
                  )}
                </div>
              </li>
            ))}
          </ul>
          {status}
          <div className="flex flex-wrap items-center gap-4">
            <button type="button" className={secondaryButtonClass} disabled={waiting} onClick={back}>
              {BACK}
            </button>
            <PrimaryButton type="button" disabled={waiting || editing !== null} onClick={() => setPhase('done')}>
              {CONTINUE}
            </PrimaryButton>
          </div>
        </section>
      )}

      {check.state === 'ready' && phase === 'distress' && (
        <section aria-label="Support" className="flex flex-col gap-6">
          <p ref={heading} tabIndex={-1} role="alert" className="rounded">
            {message}
          </p>
          {status}
          <div className="flex flex-wrap items-center gap-4">
            <button type="button" className={secondaryButtonClass} disabled={waiting} onClick={back}>
              {BACK}
            </button>
            <PrimaryButton
              type="button"
              disabled={waiting}
              onClick={() => {
                setFacets(null)
                setMessage(null)
                setPhase('done')
              }}
            >
              {CONTINUE}
            </PrimaryButton>
          </div>
        </section>
      )}

      {check.state === 'ready' && phase === 'done' && (
        <section aria-label="Finish" className="flex flex-col gap-6">
          {message && <p>{message}</p>}
          <p ref={heading} tabIndex={-1} className="rounded">
            {ALL_DONE}
          </p>
          {check.data.pilotEnabled && (
            <label className="flex cursor-pointer items-start gap-4 rounded-xl border border-border-tint bg-surface px-4 py-2">
              <input
                type="checkbox"
                checked={pilot}
                disabled={waiting}
                onChange={(event) => setPilot(event.target.checked)}
                className="mt-1 size-4 shrink-0 accent-primary"
              />
              {PILOT_LABEL}
            </label>
          )}
          {status}
          <div className="flex flex-wrap items-center gap-4">
            <button
              type="button"
              className={secondaryButtonClass}
              disabled={waiting}
              onClick={() => {
                setMessage(null)
                if (facets !== null) {
                  setPhase('sayback')
                } else {
                  back()
                }
              }}
            >
              {BACK}
            </button>
            <PrimaryButton type="button" disabled={waiting} onClick={finish}>
              {FINISH}
            </PrimaryButton>
          </div>
        </section>
      )}

      {check.state === 'ready' && phase === 'flat' && (
        <section aria-label="Result" className="flex flex-col gap-4">
          <p>{FLAT}</p>
          <div className="flex flex-wrap items-center gap-4">
            <PrimaryButton type="button" onClick={start}>
              {TAKE_AGAIN}
            </PrimaryButton>
            <button type="button" className={secondaryButtonClass} onClick={() => leave('declined', origin.back ?? '/dashboard')}>
              {NOT_NOW}
            </button>
          </div>
        </section>
      )}

      {check.state === 'ready' && <Attribution text={check.data.attribution} licenceUrl={check.data.licenceUrl} />}
    </div>
  )
}

/** The licence's attribution, verbatim from the server, with the licence's name linked to the licence. */
export function Attribution({ text, licenceUrl }) {
  const parts = text.split(LICENCE_PHRASE)
  return (
    <p className="border-t border-border-tint pt-4 text-sm text-muted-ink">
      {parts.map((part, position) => (
        <Fragment key={position}>
          {position > 0 && (
            <a href={licenceUrl} target="_blank" rel="noreferrer" className="rounded font-semibold text-ink underline underline-offset-2">
              {LICENCE_PHRASE}
            </a>
          )}
          {part}
        </Fragment>
      ))}
    </p>
  )
}
