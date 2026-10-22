import { Fragment, useEffect, useRef, useState } from 'react'
import { useLocation, useNavigate } from 'react-router'

import { continueAfterInterestCheck, getInterestCheck, saveInterestResult } from '../api.js'
import { ErrorMessage, PrimaryButton, secondaryButtonClass } from '../components/ui.jsx'
import { describe } from '../errors.js'
import {
  BACK,
  CHECK_HEADING,
  FINISH,
  FLAT,
  INTRO_PARAGRAPHS,
  LICENCE_PHRASE,
  LOADING,
  NEXT,
  NOT_NOW,
  SAVING,
  START,
  TAKE_AGAIN,
  progress,
} from '../interestText.js'

// The interest check (Decision 83; screen /interests): the O*NET Mini Interest Profiler's 30 activities, one at a time, with a
// progress line and Back. Nothing is kept until the student presses Finish, and then only six sums and the date, so leaving before the
// end saves nothing and the answers are held in this screen's memory alone. The activities, the five answers and the licence's
// attribution are the server's, shown as sent; the introduction and the flat-profile sentence are Decision 83(g)(2).
//
// It is reached from the exploration conversation (the router state names the conversation, and finishing or pressing Not now tells
// it, so the flow goes on there), from the Profile and Recommendations screens and from the Dashboard. The state also says where to
// go afterwards: `back` for Not now and `done` for a finished check.
export function InterestCheck() {
  const location = useLocation()
  const navigate = useNavigate()
  const origin = location.state ?? {}
  const [check, setCheck] = useState({ state: 'loading', data: null, error: null })
  const [phase, setPhase] = useState('intro') // intro, asking, saving, flat
  const [index, setIndex] = useState(0)
  const [answers, setAnswers] = useState([])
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

  // A new activity takes the keyboard focus, so a screen reader announces it and the keyboard starts at its choices.
  useEffect(() => {
    if (phase === 'asking') {
      heading.current?.focus()
    }
  }, [phase, index])

  const items = check.data?.items ?? []
  const choices = check.data?.answers ?? []
  const item = items[index]
  const last = index === items.length - 1
  const chosen = answers[index]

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
    setError(null)
    setPhase('asking')
  }

  async function advance(event) {
    event.preventDefault()
    if (chosen === undefined) {
      return
    }
    if (!last) {
      setIndex(index + 1)
      return
    }
    setPhase('saving')
    setError(null)
    try {
      const saved = await saveInterestResult(answers)
      if (saved?.saved === false) {
        setPhase('flat')
        return
      }
      await leave('done', origin.done ?? '/recommendations')
    } catch (failure) {
      setError(describe(failure))
      setPhase('asking')
    }
  }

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

      {check.state === 'ready' && (phase === 'asking' || phase === 'saving') && item !== undefined && (
        <form onSubmit={advance} className="flex flex-col gap-6">
          <div className="flex flex-col gap-2">
            <p role="status" className="text-muted-ink">
              {progress(index + 1, items.length)}
            </p>
            <div aria-hidden="true" className="h-2 rounded-full bg-muted-bg">
              <div className="h-2 rounded-full bg-primary" style={{ width: `${((index + 1) / items.length) * 100}%` }} />
            </div>
          </div>
          <fieldset className="flex flex-col gap-2" disabled={phase === 'saving'}>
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
          <div aria-live="polite">
            <ErrorMessage>{error}</ErrorMessage>
            {phase === 'saving' && (
              <p role="status" className="text-muted-ink">
                {SAVING}
              </p>
            )}
          </div>
          <div className="flex flex-wrap items-center gap-4">
            <button type="button" className={secondaryButtonClass} disabled={index === 0 || phase === 'saving'} onClick={() => setIndex(index - 1)}>
              {BACK}
            </button>
            <PrimaryButton type="submit" disabled={chosen === undefined || phase === 'saving'}>
              {last ? FINISH : NEXT}
            </PrimaryButton>
          </div>
        </form>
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
