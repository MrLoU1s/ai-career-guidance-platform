import { Fragment, useEffect, useRef, useState } from 'react'
import { useLocation, useNavigate } from 'react-router'

import { continueAfterInterestCheck, getInterestCheck, nextInterestCard, saveInterestResult } from '../api.js'
import { ErrorMessage, PrimaryButton, secondaryButtonClass } from '../components/ui.jsx'
import { describe } from '../errors.js'
import {
  ALL_DONE,
  BACK,
  CARD_QUESTION,
  CHECK_HEADING,
  CHOOSING,
  CONTINUE,
  FINISH,
  FINISH_NOW,
  FLAT,
  INTRO_PARAGRAPHS,
  LICENCE_PHRASE,
  LOADING,
  MAX_TASK_CARDS,
  NEXT,
  NO,
  NOT_NOW,
  NOT_SURE,
  PART2_HEADING,
  PART2_LEAD,
  PILOT_LABEL,
  SAVING,
  START,
  TAKE_AGAIN,
  TITLE_QUESTION,
  YES,
  progress,
  taskProgress,
} from '../interestText.js'

// The interest check (Decisions 83 and 89; screen /interests). Part 1 is the O*NET Mini Interest Profiler's 30 activities, one at a time,
// with a progress line and Back. Part 2 is the task cards: after the 30 the server says which card comes next (its words come from
// KeSCO-2022), the student says Yes, Not sure or No, and a title card follows for work they said yes to that KeSCO lists for several
// careers. Back goes across both parts, and Finish now ends the task cards at any point, also before the first. Nothing is kept until
// the student presses Finish, and then only six sums, the card answers and the date, so leaving before the end saves nothing and
// everything is held in this screen's memory alone. The activities, the five answers, the cards and the licence's attribution are the
// server's, shown as sent; the introduction, the lead of part 2 and the sentences of the cards are Decisions 83(g)(2) and 89(e).
//
// It is reached from the exploration conversation (the router state names the conversation, and finishing or pressing Not now tells
// it, so the flow goes on there), from the Profile and Recommendations screens and from the Dashboard. The state also says where to
// go afterwards: `back` for Not now and `done` for a finished check.

/** The cards the server has been told about, as the server wants them. */
const cardsOf = (steps) => steps.filter((step) => step.kind === 'task').map((step) => ({ id: step.id, answer: step.answer }))
const titlesOf = (steps) =>
  steps.filter((step) => step.kind === 'title').map((step) => ({ unitGroup: step.unitGroup, careers: step.ticked }))

export function InterestCheck() {
  const location = useLocation()
  const navigate = useNavigate()
  const origin = location.state ?? {}
  const [check, setCheck] = useState({ state: 'loading', data: null, error: null })
  // intro, items (part 1), lead (the words before the first card), card, title, done (Finish), flat
  const [phase, setPhase] = useState('intro')
  // Waiting for the server: for the next card, or for the result to be saved.
  const [busy, setBusy] = useState(null)
  const [index, setIndex] = useState(0)
  const [answers, setAnswers] = useState([])
  // The cards answered so far, in order: {kind: 'task', id, text, answer} and {kind: 'title', unitGroup, careers, ticked}.
  const [steps, setSteps] = useState([])
  // The card on the screen, from the server: {kind: 'task', id, text} or {kind: 'title', unitGroup, careers}.
  const [pending, setPending] = useState(null)
  // Whether Finish now was pressed: the server is then asked for no more task cards.
  const [early, setEarly] = useState(false)
  // What the student chose on a card before going back to it, so that Back shows the choice again.
  const [remembered, setRemembered] = useState({})
  const [ticked, setTicked] = useState([])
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

  // A new activity or card takes the keyboard focus, so a screen reader announces it and the keyboard starts at its choices.
  useEffect(() => {
    if (['items', 'lead', 'card', 'title', 'done'].includes(phase)) {
      heading.current?.focus()
    }
  }, [phase, index, pending])

  const items = check.data?.items ?? []
  const choices = check.data?.answers ?? []
  const item = items[index]
  const chosen = answers[index]
  const taskNumber = steps.filter((step) => step.kind === 'task').length + 1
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
    setSteps([])
    setPending(null)
    setEarly(false)
    setRemembered({})
    setPilot(false)
    setError(null)
    setPhase('items')
  }

  /**
   * Asks the server for the card that follows these steps and shows it. `first` is the card after the 30th activity, which comes
   * after the lead. On a failure the screen stays as it was, with the server's reason.
   */
  async function showNext(nextSteps, finish, first = false) {
    setError(null)
    setBusy('card')
    try {
      const next = await nextInterestCard({ answers, cards: cardsOf(nextSteps), titles: titlesOf(nextSteps), finish })
      setSteps(nextSteps)
      setEarly(finish)
      if (next.next === 'task') {
        setPending({ kind: 'task', id: next.card.id, text: next.card.text })
        setPhase(first ? 'lead' : 'card')
      } else if (next.next === 'title') {
        setPending({ kind: 'title', unitGroup: next.title.unitGroup, careers: next.title.careers })
        setTicked(remembered[`title:${next.title.unitGroup}`] ?? [])
        setPhase('title')
      } else {
        setPending(null)
        setPhase('done')
      }
    } catch (failure) {
      setError(describe(failure))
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
    await showNext([], false, true)
  }

  async function answerTask(answer) {
    setRemembered((current) => ({ ...current, [pending.id]: answer }))
    await showNext([...steps, { kind: 'task', id: pending.id, text: pending.text, answer }], early)
  }

  async function continueTitle() {
    setRemembered((current) => ({ ...current, [`title:${pending.unitGroup}`]: ticked }))
    await showNext([...steps, { kind: 'title', unitGroup: pending.unitGroup, careers: pending.careers, ticked }], early)
  }

  /** Ends the task cards here. The card on the screen, if any, is left unanswered. */
  async function finishNow() {
    await showNext(steps, true)
  }

  /** Back across both parts: from a card to the one before it, from the first card to the lead, from the lead to the 30th activity. */
  async function back() {
    setError(null)
    if (phase === 'lead' || (phase === 'done' && steps.length === 0 && early === false)) {
      setIndex(items.length - 1)
      setPhase('items')
      return
    }
    if (phase === 'card' && steps.length === 0) {
      setPhase('lead')
      return
    }
    if (phase === 'done' && steps.length === 0) {
      // Finish now was pressed before any card: the first card comes back, after the lead
      await showNext([], false, true)
      return
    }
    const previous = steps[steps.length - 1]
    setSteps(steps.slice(0, -1))
    setEarly(false)
    if (previous.kind === 'task') {
      setPending({ kind: 'task', id: previous.id, text: previous.text })
      setPhase('card')
    } else {
      setPending({ kind: 'title', unitGroup: previous.unitGroup, careers: previous.careers })
      setTicked(previous.ticked)
      setPhase('title')
    }
  }

  async function finish() {
    setBusy('saving')
    setError(null)
    try {
      const saved = await saveInterestResult({
        answers,
        cards: cardsOf(steps),
        titles: titlesOf(steps),
        pilot: check.data.pilotEnabled && pilot,
      })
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
      {busy === 'card' && (
        <p role="status" className="text-muted-ink">
          {CHOOSING}
        </p>
      )}
      {busy === 'saving' && (
        <p role="status" className="text-muted-ink">
          {SAVING}
        </p>
      )}
    </div>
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
          <fieldset className="flex flex-col gap-2" disabled={waiting}>
            <legend ref={heading} tabIndex={-1} className="mb-4 rounded font-heading text-2xl font-semibold">
              {item.text}
            </legend>
            {choices.map((choice) => (
              <label
                key={choice.score}
                className={`flex cursor-pointer items-center gap-4 rounded-xl border px-4 py-2 transition duration-150 hover:bg-muted-bg ${
                  chosen === choice.score ? 'border-primary bg-tint' : 'border-border-tint bg-surface'
                }`}
              >
                <input
                  type="radio"
                  name="answer"
                  value={choice.score}
                  checked={chosen === choice.score}
                  onChange={() => setAnswers((current) => Object.assign([...current], { [index]: choice.score }))}
                  className="size-4 shrink-0 accent-primary"
                />
                {choice.label}
              </label>
            ))}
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
            <PrimaryButton type="button" disabled={waiting} onClick={() => setPhase('card')}>
              {CONTINUE}
            </PrimaryButton>
          </div>
        </section>
      )}

      {check.state === 'ready' && phase === 'card' && pending?.kind === 'task' && (
        <section aria-label="Task" className="flex flex-col gap-6">
          <div className="flex flex-col gap-2">
            <p role="status" className="text-muted-ink">
              {taskProgress(taskNumber)}
            </p>
            <div aria-hidden="true" className="h-2 rounded-full bg-muted-bg">
              <div className="h-2 rounded-full bg-primary" style={{ width: `${(taskNumber / MAX_TASK_CARDS) * 100}%` }} />
            </div>
          </div>
          <div className="flex flex-col gap-4">
            <h2 ref={heading} tabIndex={-1} className="rounded text-xl">
              {CARD_QUESTION}
            </h2>
            <p className="font-heading text-2xl font-semibold">{pending.text}</p>
          </div>
          <div className="flex flex-wrap items-center gap-4">
            {[
              [YES, 1],
              [NOT_SURE, 0],
              [NO, -1],
            ].map(([label, value]) => (
              <button
                key={label}
                type="button"
                disabled={waiting}
                aria-pressed={remembered[pending.id] === value}
                className={`${secondaryButtonClass} ${remembered[pending.id] === value ? 'bg-tint' : ''}`}
                onClick={() => answerTask(value)}
              >
                {label}
              </button>
            ))}
          </div>
          {status}
          <div className="flex flex-wrap items-center gap-4">
            <button type="button" className={secondaryButtonClass} disabled={waiting} onClick={back}>
              {BACK}
            </button>
            <button type="button" className={secondaryButtonClass} disabled={waiting} onClick={finishNow}>
              {FINISH_NOW}
            </button>
          </div>
        </section>
      )}

      {check.state === 'ready' && phase === 'title' && pending?.kind === 'title' && (
        <section aria-label="Careers" className="flex flex-col gap-6">
          <fieldset className="flex flex-col gap-2" disabled={waiting}>
            <legend ref={heading} tabIndex={-1} className="mb-4 rounded font-heading text-2xl font-semibold">
              {TITLE_QUESTION}
            </legend>
            {pending.careers.map((career) => (
              <label
                key={career.careerId}
                className={`flex cursor-pointer items-center gap-4 rounded-xl border px-4 py-2 transition duration-150 hover:bg-muted-bg ${
                  ticked.includes(career.careerId) ? 'border-primary bg-tint' : 'border-border-tint bg-surface'
                }`}
              >
                <input
                  type="checkbox"
                  checked={ticked.includes(career.careerId)}
                  onChange={() =>
                    setTicked((current) =>
                      current.includes(career.careerId) ? current.filter((id) => id !== career.careerId) : [...current, career.careerId],
                    )
                  }
                  className="size-4 shrink-0 accent-primary"
                />
                {career.title}
              </label>
            ))}
          </fieldset>
          {status}
          <div className="flex flex-wrap items-center gap-4">
            <button type="button" className={secondaryButtonClass} disabled={waiting} onClick={back}>
              {BACK}
            </button>
            <PrimaryButton type="button" disabled={waiting} onClick={continueTitle}>
              {CONTINUE}
            </PrimaryButton>
          </div>
        </section>
      )}

      {check.state === 'ready' && phase === 'done' && (
        <section aria-label="Finish" className="flex flex-col gap-6">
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
            <button type="button" className={secondaryButtonClass} disabled={waiting} onClick={back}>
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
