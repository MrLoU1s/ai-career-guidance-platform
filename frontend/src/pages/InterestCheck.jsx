import { useEffect, useRef, useState } from 'react'
import { useLocation, useNavigate } from 'react-router'

import { continueAfterInterestCheck, nextInterestQuestion, saveInterestResult } from '../api.js'
import { Radio } from '../components/controls.jsx'
import { MissingNote, useMissing } from '../components/missing.jsx'
import { ErrorMessage, PrimaryButton, inputClass, secondaryButtonClass } from '../components/ui.jsx'
import { describe } from '../errors.js'
import {
  ACTIVITY_LEAD,
  ALL_DONE,
  BACK,
  CANCEL_EDIT,
  CHECK_HEADING,
  CLEAR_HINT,
  FINISH_EDIT_FIRST,
  NEEDS_ANSWER,
  NEEDS_LINE,
  CONTINUE,
  DROP,
  DROPPED,
  EDIT,
  EDIT_LABEL,
  FINISH,
  FINISH_NOW,
  FLAT,
  FLIP,
  FROM_ANSWERS,
  INTRO_PARAGRAPHS,
  KEEP,
  KEPT,
  LEANING_HEADING,
  LEAVE_OUT,
  MAX_FACET,
  MAX_OWN_WORDS,
  MILD,
  NEXT,
  NO_FACETS,
  NOT_NOW,
  NOT_SURE,
  OWN_WORDS_LABEL,
  QUESTIONS_UNAVAILABLE,
  SAVE_EDIT,
  SAVING,
  SAYBACK_HEADING,
  SAYBACK_LEAD,
  SAYING_BACK,
  START,
  STRONG,
  TAKE_AGAIN,
  TRY_AGAIN,
  WRITING,
  lineText,
  questionProgress,
} from '../interestText.js'

// The interest check (Decision 102, R-5; screen /interests), the platform's own adaptive check in place of the Mini-IP (R-6). The
// server chooses every question from what the student has told the platform and the answers so far: the opener (work with people,
// things, ideas or data), then activities from the platform's question bank, each answered "I'd enjoy it", "Not sure" or "I'd rather
// not", and near the end up to two scenarios the model writes. Any question can be answered in the student's own words instead. At
// the end the say-back offers lines, each a kind of work the answers were for or against, with the answers it came from; the student
// keeps, flips, edits or drops each. Nothing is kept until the student presses Finish, and then only the lines they kept and what the
// answers leaned towards, so leaving before the end saves nothing and everything is held in this screen's memory alone.
//
// It is reached from the exploration conversation (the router state names the conversation, and finishing or pressing Not now tells
// it, so the flow goes on there), from the Profile and Recommendations screens and from the Dashboard. The state also says where to
// go afterwards: `back` for Not now and `done` for a finished check.

const ACTIVITY_ANSWERS = ['enjoy', 'unsure', 'avoid']

/** The answer the student gave to one question, in words, for the say-back's "From your answers to". */
function said(entry, question) {
  const parts = []
  if (question.type === 'activity' && entry.answer) {
    parts.push(question.choices[ACTIVITY_ANSWERS.indexOf(entry.answer)])
  } else if (entry.choice != null) {
    parts.push(question.choices[entry.choice])
  } else if (entry.answer === 'unsure') {
    parts.push(NOT_SURE)
  }
  if (entry.ownWords) {
    parts.push(entry.ownWords)
  }
  return parts.join('; ')
}

export function InterestCheck() {
  const location = useLocation()
  const navigate = useNavigate()
  const origin = location.state ?? {}
  // intro, question, sayback, distress, done (Finish), flat
  const [phase, setPhase] = useState('intro')
  // Waiting for the server: for a question, for the say-back, or for the result to be saved.
  const [busy, setBusy] = useState(null)
  // What has been answered so far, in order: {question (as the server sent it), entry (what goes back to the server)}.
  const [history, setHistory] = useState([])
  // The question on the screen, and the student's answer to it so far: an activity's 'enjoy' | 'unsure' | 'avoid', or a choice's
  // position, or 'unsure'.
  const [pending, setPending] = useState(null)
  const [picked, setPicked] = useState(null)
  const [ownWords, setOwnWords] = useState('')
  // The say-back's lines: {kind, text, label, direction, strength, from, status: 'open' | 'kept' | 'dropped', edited}.
  const [lines, setLines] = useState(null)
  const [leaning, setLeaning] = useState([])
  const [editing, setEditing] = useState(null)
  const [draft, setDraft] = useState('')
  // The last request that failed, so Try again can repeat it.
  const [failed, setFailed] = useState(null)
  const [message, setMessage] = useState(null)
  const [error, setError] = useState(null)
  const heading = useRef(null)

  // A new question or step takes the keyboard focus, so a screen reader announces it and the keyboard starts at its choices.
  useEffect(() => {
    if (['question', 'sayback', 'distress', 'done'].includes(phase)) {
      heading.current?.focus()
    }
  }, [phase, pending])

  const waiting = busy !== null
  // what each press needs, said beside its field when pressed without it (T-03)
  const toAnswer = useMissing([
    { field: 'choice', missing: picked === null && ownWords.trim() === '', say: NEEDS_ANSWER, focus: 'choice-0' },
  ])
  const toContinue = useMissing([{ field: 'sayback-edit', missing: editing !== null, say: FINISH_EDIT_FIRST }])
  const toKeepLine = useMissing([{ field: 'sayback-line', missing: draft.trim() === '', say: NEEDS_LINE, focus: 'sayback-edit' }])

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

  /** Shows a question the server sent, with the answer the student gave it before if they came back to it. */
  function show(question, entry = null) {
    setPending(question)
    if (entry == null) {
      setPicked(null)
    } else if (question.type === 'activity') {
      setPicked(entry.answer ?? null)
    } else {
      setPicked(entry.choice ?? (entry.answer === 'unsure' ? 'unsure' : null))
    }
    setOwnWords(entry?.ownWords ?? '')
    setPhase('question')
  }

  /**
   * Asks the server what follows these answers: the next question, the say-back, or the fixed message for an answer suggesting
   * distress. What the server read the student's own words as is kept with each answer, so it is not read again.
   */
  async function ask(nextHistory, finish) {
    setError(null)
    setFailed(null)
    setBusy(finish ? 'sayback' : 'question')
    try {
      const next = await nextInterestQuestion({ asked: nextHistory.map((h) => h.entry), finish })
      const merged = nextHistory.map((h, i) => {
        const read = next.read?.[String(i + 1)]
        return read ? { ...h, entry: { ...h.entry, read } } : h
      })
      setHistory(merged)
      if (next.next === 'question') {
        show(next.question)
      } else if (next.next === 'distress') {
        setMessage(next.message)
        setPhase('distress')
      } else {
        setLeaning(next.leaning ?? [])
        if (next.lines.length === 0 && (next.leaning ?? []).length === 0) {
          setLines(null)
          setMessage(NO_FACETS)
          setPhase('sayback')
        } else {
          setMessage(null)
          setLines(next.lines.map((line) => ({ ...line, status: 'open', edited: false })))
          setPhase('sayback')
        }
      }
    } catch (failure) {
      setFailed({ history: nextHistory, finish })
      setError(failure?.status == null || failure.status >= 500 ? QUESTIONS_UNAVAILABLE : describe(failure))
    } finally {
      setBusy(null)
    }
  }

  function start() {
    setHistory([])
    setPending(null)
    setLines(null)
    setLeaning([])
    setFailed(null)
    setMessage(null)
    setError(null)
    ask([], false)
  }

  async function answer(event) {
    event.preventDefault()
    const words = ownWords.trim()
    if (waiting || toAnswer.check()) {
      return
    }
    const entry = { id: pending.id }
    if (pending.type === 'activity') {
      if (picked !== null) {
        entry.answer = picked
      }
    } else {
      if (picked === 'unsure') {
        entry.answer = 'unsure'
      } else if (picked !== null) {
        entry.choice = picked
      }
      if (pending.kinds?.length) {
        entry.question = pending.text
        entry.choices = pending.choices.map((text, i) => ({ text, kinds: pending.kinds[i] }))
      }
    }
    if (words !== '') {
      entry.ownWords = words
    }
    await ask([...history, { question: pending, entry }], false)
  }

  /** Ends the questions here: with none answered there is nothing to say back, otherwise the server says back what it has. */
  async function finishNow() {
    if (history.length === 0) {
      await leave('declined', origin.back ?? '/dashboard')
      return
    }
    await ask(history, true)
  }

  /** Back to the question before, with its answer as it was. */
  function back() {
    setError(null)
    setFailed(null)
    if (history.length === 0) {
      setPhase('intro')
      return
    }
    const previous = history[history.length - 1]
    setHistory(history.slice(0, -1))
    setLines(null)
    setMessage(null)
    show(previous.question, previous.entry)
  }

  /** After an answer suggesting distress: the student goes on without that answer, to the say-back of what is left. */
  async function leaveOut() {
    const rest = history.slice(0, -1)
    setMessage(null)
    if (rest.length === 0) {
      setHistory([])
      setPhase('intro')
      return
    }
    await ask(rest, true)
  }

  function decide(position, status) {
    setLines((current) => current.map((line, i) => (i === position ? { ...line, status } : line)))
  }

  function flip(position) {
    setLines((current) =>
      current.map((line, i) => {
        if (i !== position || line.edited) {
          return line
        }
        const direction = line.direction === 'for' ? 'against' : 'for'
        return { ...line, direction, text: lineText(line.label, direction), status: 'kept' }
      }),
    )
  }

  function saveEdit(position) {
    const text = draft.trim()
    if (toKeepLine.check() || text.length > MAX_FACET) {
      return
    }
    setLines((current) =>
      current.map((line, i) => (i === position ? { ...line, text, edited: line.edited || text !== line.text, status: 'kept' } : line)),
    )
    setEditing(null)
  }

  async function finish() {
    setBusy('saving')
    setError(null)
    try {
      // a line kept as offered (or flipped) goes back as its kind and direction; an edited one as the student's own words, which the
      // server has labelled afterwards (Decision 102(a))
      const kept = (lines ?? [])
        .filter((line) => line.status === 'kept')
        .map((line) => (line.edited ? { text: line.text, edited: true } : { kind: line.kind, direction: line.direction, edited: false }))
      const saved = await saveInterestResult({ asked: history.map((h) => h.entry), lines: kept })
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
        <p role="status" className="text-text-secondary">
          {WRITING}
        </p>
      )}
      {busy === 'sayback' && (
        <p role="status" className="text-text-secondary">
          {SAYING_BACK}
        </p>
      )}
      {busy === 'saving' && (
        <p role="status" className="text-text-secondary">
          {SAVING}
        </p>
      )}
    </div>
  )

  const retry = failed && (
    <button type="button" className={secondaryButtonClass} disabled={waiting} onClick={() => ask(failed.history, failed.finish)}>
      {TRY_AGAIN}
    </button>
  )

  const options =
    pending === null
      ? []
      : pending.type === 'activity'
        ? pending.choices.map((label, i) => ({ value: ACTIVITY_ANSWERS[i], label }))
        : [...pending.choices.map((label, i) => ({ value: i, label })), { value: 'unsure', label: NOT_SURE }]

  return (
    <div className="flex max-w-content flex-col gap-6">
      <h1 className="text-title-1">{CHECK_HEADING}</h1>

      {phase === 'intro' && (
        <section aria-label="Introduction" className="flex flex-col gap-4">
          {INTRO_PARAGRAPHS.map((paragraph) => (
            <p key={paragraph}>{paragraph}</p>
          ))}
          {status}
          <div className="flex flex-wrap items-center gap-4">
            <PrimaryButton type="button" busy={waiting} onClick={start}>
              {START}
            </PrimaryButton>
            {retry}
            <button type="button" className={secondaryButtonClass} onClick={() => leave('declined', origin.back ?? '/dashboard')}>
              {NOT_NOW}
            </button>
          </div>
        </section>
      )}

      {phase === 'question' && pending !== null && (
        <form onSubmit={answer} aria-label="Question" className="flex flex-col gap-6">
          <div className="flex flex-col gap-2">
            <p role="status" className="text-text-secondary">
              {questionProgress(pending.number, pending.of)}
            </p>
            <div aria-hidden="true" className="h-2 rounded-full bg-fill">
              <div className="h-2 rounded-full bg-text-secondary" style={{ width: `${(pending.number / pending.of) * 100}%` }} />
            </div>
          </div>
          <fieldset className="flex flex-col gap-2" disabled={waiting} aria-describedby={toAnswer.field('choice', 'clear-hint')['aria-describedby']}>
            <legend ref={heading} tabIndex={-1} className="mb-4 rounded-card text-title-2">
              {pending.type === 'activity' && <span className="block text-body font-normal text-text-secondary">{ACTIVITY_LEAD}</span>}
              {pending.text}
            </legend>
            {options.map((option, index) => (
              <label
                key={String(option.value)}
                className={`flex min-h-11 cursor-pointer items-center gap-4 rounded-card px-4 py-2 transition-colors duration-(--duration-fast) ease-standard ${
                  picked === option.value ? 'bg-fill font-semibold' : 'bg-grouped active:bg-fill'
                }`}
              >
                <Radio
                  id={`choice-${index}`}
                  name="choice"
                  checked={picked === option.value}
                  onChange={() => {}}
                  onClick={() => setPicked((current) => (current === option.value ? null : option.value))}
                />
                {option.label}
              </label>
            ))}
            <p id="clear-hint" className="text-text-secondary">
              {CLEAR_HINT}
            </p>
            <MissingNote need={toAnswer} field="choice" />
            <label className="mt-2 flex flex-col gap-2">
              <span className="text-text-secondary">{OWN_WORDS_LABEL}</span>
              <textarea
                value={ownWords}
                maxLength={MAX_OWN_WORDS}
                rows={2}
                onChange={(event) => setOwnWords(event.target.value)}
                className={inputClass}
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
            <PrimaryButton type="submit" busy={waiting}>
              {NEXT}
            </PrimaryButton>
          </div>
        </form>
      )}

      {phase === 'sayback' && (
        <section aria-label={SAYBACK_HEADING} className="flex flex-col gap-6">
          <div className="flex flex-col gap-2">
            <h2 ref={heading} tabIndex={-1} className="rounded-card text-title-2">
              {SAYBACK_HEADING}
            </h2>
            {lines !== null && <p>{SAYBACK_LEAD}</p>}
            {message && <p>{message}</p>}
          </div>
          {lines !== null && (
            <ul className="flex flex-col gap-4">
              {lines.map((line, position) => (
                <li
                  key={line.kind}
                  className={`flex flex-col gap-2 rounded-card px-4 py-4 ${line.status === 'kept' ? 'bg-fill' : 'bg-grouped'}`}
                >
                  {editing === position ? (
                    <>
                    <label className="flex flex-col gap-2">
                      <span className="text-text-secondary">{EDIT_LABEL}</span>
                      <textarea
                        id="sayback-edit"
                        value={draft}
                        maxLength={MAX_FACET}
                        rows={2}
                        onChange={(event) => setDraft(event.target.value)}
                        aria-invalid={toContinue.say('sayback-edit') !== null || toKeepLine.say('sayback-line') !== null || undefined}
                        aria-describedby={
                          [toContinue.field('sayback-edit')['aria-describedby'], toKeepLine.field('sayback-line')['aria-describedby']]
                            .filter(Boolean)
                            .join(' ') || undefined
                        }
                        className={inputClass}
                      />
                    </label>
                    <MissingNote need={toKeepLine} field="sayback-line" />
                    <MissingNote need={toContinue} field="sayback-edit" />
                    </>
                  ) : (
                    <p className={`font-semibold ${line.status === 'dropped' ? 'text-text-secondary line-through' : ''}`}>
                      {line.text}
                      {!line.edited && <span className="font-normal text-text-secondary"> ({line.strength === 'strong' ? STRONG : MILD})</span>}
                    </p>
                  )}
                  <div className="text-subhead text-text-secondary">
                    <p>{FROM_ANSWERS}</p>
                    <ul className="list-disc pl-6">
                      {line.from
                        .filter((number) => history[number - 1] !== undefined)
                        .map((number) => {
                          const one = history[number - 1]
                          return (
                            <li key={number}>
                              {one.question.text} <span className="text-text">{said(one.entry, one.question)}</span>
                            </li>
                          )
                        })}
                    </ul>
                  </div>
                  <div className="flex flex-wrap items-center gap-2">
                    {editing === position ? (
                      <>
                        <button type="button" className={secondaryButtonClass} onClick={() => saveEdit(position)}>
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
                          aria-pressed={line.status === 'kept'}
                          className={secondaryButtonClass}
                          onClick={() => decide(position, 'kept')}
                        >
                          {line.status === 'kept' ? KEPT : KEEP}
                        </button>
                        {!line.edited && (
                          <button type="button" className={secondaryButtonClass} onClick={() => flip(position)}>
                            {FLIP}
                          </button>
                        )}
                        <button
                          type="button"
                          className={secondaryButtonClass}
                          onClick={() => {
                            setDraft(line.text)
                            setEditing(position)
                          }}
                        >
                          {EDIT}
                        </button>
                        <button
                          type="button"
                          aria-pressed={line.status === 'dropped'}
                          className={secondaryButtonClass}
                          onClick={() => decide(position, 'dropped')}
                        >
                          {line.status === 'dropped' ? DROPPED : DROP}
                        </button>
                      </>
                    )}
                  </div>
                </li>
              ))}
            </ul>
          )}
          {leaning.length > 0 && (
            <div className="flex flex-col gap-2">
              <h3 className="text-title-3">{LEANING_HEADING}</h3>
              <ul className="list-disc pl-6">
                {leaning.map((kind) => (
                  <li key={kind}>{kind}</li>
                ))}
              </ul>
            </div>
          )}
          {status}
          <div className="flex flex-wrap items-center gap-4">
            <button type="button" className={secondaryButtonClass} disabled={waiting} onClick={back}>
              {BACK}
            </button>
            {(lines !== null || leaning.length > 0) && (
              <PrimaryButton type="button" busy={waiting} onClick={() => !toContinue.check() && setPhase('done')}>
                {CONTINUE}
              </PrimaryButton>
            )}
          </div>
        </section>
      )}

      {phase === 'distress' && (
        <section aria-label="Support" className="flex flex-col gap-6">
          <p ref={heading} tabIndex={-1} role="alert" className="rounded-card">
            {message}
          </p>
          {status}
          <div className="flex flex-wrap items-center gap-4">
            <button type="button" className={secondaryButtonClass} disabled={waiting} onClick={back}>
              {BACK}
            </button>
            <PrimaryButton type="button" busy={waiting} onClick={leaveOut}>
              {LEAVE_OUT}
            </PrimaryButton>
          </div>
        </section>
      )}

      {phase === 'done' && (
        <section aria-label="Finish" className="flex flex-col gap-6">
          <p ref={heading} tabIndex={-1} className="rounded-card">
            {ALL_DONE}
          </p>
          {status}
          <div className="flex flex-wrap items-center gap-4">
            <button type="button" className={secondaryButtonClass} disabled={waiting} onClick={() => setPhase('sayback')}>
              {BACK}
            </button>
            <PrimaryButton type="button" busy={waiting} onClick={finish}>
              {FINISH}
            </PrimaryButton>
          </div>
        </section>
      )}

      {phase === 'flat' && (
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
    </div>
  )
}
