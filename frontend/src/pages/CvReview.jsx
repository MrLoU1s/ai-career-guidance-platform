import { useEffect, useRef, useState } from 'react'
import { FileText } from 'lucide-react'
import { useLocation, useNavigate } from 'react-router'

import { getAnswerStatus, listCareers, listCvReviews } from '../api.js'
import { STATUS_POLL_MS } from '../chat/timing.js'
import { ProgressIndicator } from '../components/AnswerProgress.jsx'
import { CvReviewResult } from '../components/CvReviewResult.jsx'
import { ErrorMessage, PrimaryButton, TextLink, inputClass, secondaryButtonClass } from '../components/ui.jsx'
import {
  CAREER_HELP,
  CAREER_LABEL,
  CHOOSE_FILE,
  FILE_HELP,
  FILE_LABEL,
  HEADING,
  LOADING_CAREERS,
  LOADING_PAST_REVIEWS,
  MAX_FILE_BYTES,
  NEXT_IN_LINE,
  NO_FILE,
  NO_PAST_REVIEWS,
  NO_TARGET_CAREER,
  PAST_REVIEWS,
  PROGRESS,
  SLOW,
  SUBMIT,
  TOO_LARGE,
  formatSize,
  pastReviewLabel,
} from '../cvReviewText.js'
import { describe } from '../errors.js'
import { useReview } from '../review/ReviewContext.jsx'
import { REVIEW_SLOW_AFTER_MS } from '../review/timing.js'

const WORDS = { progress: PROGRESS, slow: SLOW, nextInLine: NEXT_IN_LINE }

// FR-05 / UC-05 (specification Part 6, CR1). The student chooses a file and, if they like, a target career, and presses
// the one button. The file goes to the server as the raw request body and is read there in memory and not kept; this
// screen holds it only to send it. What comes back is shown as sent: the suggestions in three fixed panels, and with a
// career a panel about its required skills. There is no grade, verdict, rewrite, progress figure, or control to
// delete, export, share or run a review again (G-b point 7; G-h point 6). Below the result are the student's past
// reviews, each a link to the read-only screen of that review (Stage 3).
export function CvReview() {
  const { pending, result, failure, submit } = useReview()
  const location = useLocation()
  const navigate = useNavigate()
  const [file, setFile] = useState(null)
  // "Review my CV for this career" on a recommendation arrives with that career in router state, as "Ask in chat"
  // arrives with its draft: not in the address, and dropped below so that a reload does not choose it again. It is
  // only a request to choose that career: it is checked against the active careers once they are loaded.
  const [requestedCareer] = useState(() => location.state?.careerId ?? null)
  const [careerId, setCareerId] = useState('')
  const [careers, setCareers] = useState({ state: 'loading', items: [], error: null })
  const [past, setPast] = useState({ state: 'loading', items: [], error: null })
  const [tooLarge, setTooLarge] = useState(false)
  const [waiting, setWaiting] = useState(false)
  const fileInput = useRef(null)

  useEffect(() => {
    if (location.state?.careerId !== undefined) {
      navigate(location.pathname, { replace: true, state: null })
    }
  }, [location.state, location.pathname, navigate])

  // The active careers the target is chosen from. A list that cannot be read leaves "No target career", which still works.
  // A career asked for by a recommendation that is not on the list (unknown, or retired since) leaves it chosen.
  useEffect(() => {
    let current = true
    listCareers()
      .then((items) => {
        if (!current) {
          return
        }
        setCareers({ state: 'ready', items, error: null })
        if (requestedCareer !== null && items.some((career) => career.careerId === requestedCareer)) {
          setCareerId(requestedCareer)
        }
      })
      .catch((error) => current && setCareers({ state: 'failed', items: [], error: describe(error) }))
    return () => {
      current = false
    }
  }, [requestedCareer])

  // The student's own past reviews, newest first; read again when a review has just been added (a read: it stores nothing).
  const latestReviewId = result?.cvReviewId ?? null
  useEffect(() => {
    let current = true
    listCvReviews()
      .then((items) => current && setPast({ state: 'ready', items, error: null }))
      .catch((error) => current && setPast((previous) => ({ ...previous, state: 'failed', error: describe(error) })))
    return () => {
      current = false
    }
  }, [latestReviewId])

  // While this review is in flight, ask now and then whether it is queued behind another student's (R2(g)). Never otherwise.
  useEffect(() => {
    if (pending === null) {
      setWaiting(false)
      return undefined
    }
    let current = true
    const timer = setInterval(async () => {
      try {
        const status = await getAnswerStatus()
        if (current) {
          setWaiting(status.state === 'WAITING')
        }
      } catch {
        // A failed status call changes nothing: the progress text stays and the review is unaffected.
      }
    }, STATUS_POLL_MS)
    return () => {
      current = false
      clearInterval(timer)
    }
  }, [pending])

  function choose(event) {
    setFile(event.target.files?.[0] ?? null)
    setTooLarge(false)
  }

  function onSubmit(event) {
    event.preventDefault()
    if (file === null || pending !== null) {
      return
    }
    // A file the server would refuse is not sent at all (the same 5 MB, the server's own words). The file stays chosen.
    if (file.size > MAX_FILE_BYTES) {
      setTooLarge(true)
      return
    }
    setTooLarge(false)
    submit(file, careerId === '' ? null : careerId)
  }

  const busy = pending !== null
  const alert = tooLarge ? TOO_LARGE : failure

  return (
    <div className="flex flex-col gap-6">
      <h1 className="text-3xl">{HEADING}</h1>

      <form
        onSubmit={onSubmit}
        className="flex max-w-2xl flex-col gap-6 rounded-2xl border border-border-tint bg-surface p-6 shadow-soft"
      >
        <ErrorMessage>{alert}</ErrorMessage>

        <div className="flex flex-col gap-2">
          <label htmlFor="cv-file" className="font-semibold">
            {FILE_LABEL}
          </label>
          {/* The real input is visually hidden but stays in the tab order, so the keyboard opens the file picker;
              the visible button and the name and size beside it only repeat what it holds. */}
          <input
            ref={fileInput}
            id="cv-file"
            type="file"
            accept=".pdf,.docx,application/pdf,application/vnd.openxmlformats-officedocument.wordprocessingml.document"
            aria-describedby="cv-file-help"
            disabled={busy}
            onChange={choose}
            className="peer sr-only"
          />
          <div className="flex flex-wrap items-center gap-4 rounded-lg peer-focus-visible:outline-2 peer-focus-visible:outline-offset-2 peer-focus-visible:outline-primary">
            <span
              aria-hidden="true"
              onClick={() => !busy && fileInput.current?.click()}
              className={`${secondaryButtonClass} flex items-center gap-2 ${busy ? 'opacity-60' : ''}`}
            >
              <FileText className="size-5 text-primary" />
              {CHOOSE_FILE}
            </span>
            <span className="min-w-0 break-words text-muted-ink">
              {file === null ? NO_FILE : `${file.name} · ${formatSize(file.size)}`}
            </span>
          </div>
          <p id="cv-file-help" className="text-muted-ink">
            {FILE_HELP}
          </p>
        </div>

        <div className="flex flex-col gap-2">
          <label htmlFor="cv-career" className="font-semibold">
            {CAREER_LABEL}
          </label>
          <select
            id="cv-career"
            value={careerId}
            disabled={busy || careers.state === 'loading'}
            aria-describedby="cv-career-help"
            onChange={(event) => setCareerId(event.target.value)}
            className={inputClass}
          >
            <option value="">{NO_TARGET_CAREER}</option>
            {careers.items.map((career) => (
              <option key={career.careerId} value={career.careerId}>
                {career.title}
              </option>
            ))}
          </select>
          {careers.state === 'loading' && (
            <p role="status" className="text-muted-ink">
              {LOADING_CAREERS}
            </p>
          )}
          {careers.state === 'failed' && <ErrorMessage>{careers.error}</ErrorMessage>}
          <p id="cv-career-help" className="text-muted-ink">
            {CAREER_HELP}
          </p>
        </div>

        <div>
          <PrimaryButton type="submit" disabled={file === null || busy}>
            {SUBMIT}
          </PrimaryButton>
        </div>
      </form>

      {busy && (
        <ProgressIndicator
          startedAt={pending.startedAt}
          waiting={waiting}
          slowAfterMs={REVIEW_SLOW_AFTER_MS}
          words={WORDS}
        />
      )}

      {result !== null && <CvReviewResult review={result} />}

      <section aria-labelledby="past-reviews-heading" className="flex max-w-2xl flex-col gap-3">
        <h2 id="past-reviews-heading" className="text-xl">
          {PAST_REVIEWS}
        </h2>
        {past.state === 'loading' && (
          <p role="status" className="text-muted-ink">
            {LOADING_PAST_REVIEWS}
          </p>
        )}
        {past.state === 'failed' && <ErrorMessage>{past.error}</ErrorMessage>}
        {past.state === 'ready' && past.items.length === 0 && <p className="text-muted-ink">{NO_PAST_REVIEWS}</p>}
        {past.items.length > 0 && (
          <ul className="flex flex-col gap-2">
            {past.items.map((review) => (
              <li key={review.cvReviewId}>
                <TextLink to={`/cv-review/${review.cvReviewId}`}>{pastReviewLabel(review.createdAt, review.career)}</TextLink>
              </li>
            ))}
          </ul>
        )}
      </section>
    </div>
  )
}
