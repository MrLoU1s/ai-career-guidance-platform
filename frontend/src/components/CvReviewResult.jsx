import { useState } from 'react'
import { useNavigate } from 'react-router'

import { startConversation } from '../api.js'
import { describe } from '../errors.js'
import { ErrorMessage, TextLink, secondaryButtonClass } from './ui.jsx'
import {
  DISCUSS_THIS_REVIEW,
  ANALYSIS_NOTE,
  LOOK_AT_TITLE,
  NOTHING_TO_LOOK_AT,
  NO_SUGGESTIONS,
  OUTSIDE_KENYA,
  PANELS,
  RETRIEVED_FROM,
  SHOWS_TITLE,
  SOURCES_AND_CREDITS,
  formatWhen,
  lookAtText,
  requiredSkillsHeading,
  reviewHeading,
  skillNotShown,
  skillShown,
  suggestionText,
  targetCareerLine,
} from '../cvReviewText.js'

const panelClass = 'flex flex-col gap-4 rounded-2xl border border-border-tint bg-surface p-6 shadow-soft'

/**
 * One review as the server sent it (FR-05 output; specification Part 2): the three fixed panels, with a fourth about
 * the career's required skills when one was chosen, then the documents the guidance came from. Everything the model
 * wrote is untrusted text and is shown as plain text through React's escaping. There is nothing to rewrite, grade or
 * count: the server sends none, and this adds none. Read-only: the opened past review of Stage 3 is this same view.
 */
export function CvReviewResult({ review }) {
  const headingId = `review-${review.cvReviewId}-heading`
  const navigate = useNavigate()
  const [discussError, setDiscussError] = useState(null)

  // Item J4: a conversation that starts in CV coaching with this review in focus. The assistant explains the review's
  // suggestions and how to show a skill; it never writes the student's CV.
  async function discuss() {
    setDiscussError(null)
    try {
      const created = await startConversation({ flow: 'cv-coaching', cvReviewId: review.cvReviewId })
      navigate(`/guidance/${created.conversationId}`)
    } catch (error) {
      setDiscussError(describe(error))
    }
  }

  return (
    <section aria-labelledby={headingId} className="flex max-w-3xl flex-col gap-6">
      <div className="flex flex-col gap-2">
        <h2 id={headingId} className="text-xl">
          {reviewHeading(formatWhen(review.createdAt))}
        </h2>
        <p className="text-muted-ink">{targetCareerLine(review.career)}</p>
        <div className="flex flex-col items-start gap-2">
          <button type="button" onClick={discuss} className={secondaryButtonClass}>
            {DISCUSS_THIS_REVIEW}
          </button>
          <ErrorMessage>{discussError}</ErrorMessage>
        </div>
      </div>

      {review.analysis && (
        <>
          <p className="text-muted-ink">{ANALYSIS_NOTE}</p>
          <Panel id={`review-${review.cvReviewId}-shows`} title={SHOWS_TITLE}>
            <ul className="flex flex-col gap-2">
              {review.analysis.shows.map((statement, index) => (
                <li key={index} className="break-words">
                  {statement}
                </li>
              ))}
            </ul>
          </Panel>
          <Panel id={`review-${review.cvReviewId}-look-at`} title={LOOK_AT_TITLE}>
            {review.analysis.lookAt.length === 0 ? (
              <p className="text-muted-ink">{NOTHING_TO_LOOK_AT}</p>
            ) : (
              <ul className="flex flex-col gap-4">
                {review.analysis.lookAt.map((check, index) => (
                  <li key={index} className="break-words">
                    {lookAtText(check)}
                  </li>
                ))}
              </ul>
            )}
          </Panel>
        </>
      )}

      {PANELS.map((panel) => (
        <Panel key={panel.key} id={`review-${review.cvReviewId}-${panel.key}`} title={panel.title}>
          {review[panel.key].length === 0 ? (
            <p className="text-muted-ink">{NO_SUGGESTIONS}</p>
          ) : (
            <ul className="flex flex-col gap-4">
              {review[panel.key].map((suggestion, index) => (
                <li key={index} className="break-words">
                  {suggestionText(suggestion)}
                </li>
              ))}
            </ul>
          )}
        </Panel>
      ))}

      {review.career && review.relevance && (
        <Panel id={`review-${review.cvReviewId}-skills`} title={requiredSkillsHeading(review.career.title)}>
          <ul className="flex flex-col gap-4">
            {review.relevance.map((entry) => (
              <li key={entry.skill} className="break-words">
                {entry.shown && entry.quote ? skillShown(entry.skill, entry.quote) : skillNotShown(entry.skill)}
              </li>
            ))}
          </ul>
        </Panel>
      )}

      <div className="flex flex-col gap-2 text-muted-ink">
        {review.retrievedFrom.length > 0 && (
          <p className="flex flex-wrap items-baseline gap-x-2 gap-y-1">
            <span className="font-semibold text-ink">{RETRIEVED_FROM}</span>
            <span>{review.retrievedFrom.map((document) => document.title).join('; ')}</span>
            <TextLink to="/sources">{SOURCES_AND_CREDITS}</TextLink>
          </p>
        )}
        <p>{OUTSIDE_KENYA}</p>
      </div>
    </section>
  )
}

function Panel({ id, title, children }) {
  return (
    <section aria-labelledby={id} className={panelClass}>
      <h3 id={id} className="text-xl">
        {title}
      </h3>
      {children}
    </section>
  )
}
