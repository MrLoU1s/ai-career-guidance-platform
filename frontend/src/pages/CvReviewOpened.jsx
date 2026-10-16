import { useEffect, useState } from 'react'
import { useParams } from 'react-router'

import { getCvReview } from '../api.js'
import { CvReviewResult } from '../components/CvReviewResult.jsx'
import { ErrorMessage, TextLink } from '../components/ui.jsx'
import { HEADING, LOADING_REVIEW, START_NEW_REVIEW } from '../cvReviewText.js'
import { describe } from '../errors.js'

// A past review, opened (specification Part 6, G-h point 1): the stored review as the server sends it, read-only. The
// request is a read, so opening one stores nothing. There is no delete, export, rename, share or re-run, and the
// extracted text is never sent or shown: the only control is the link to a new review. A review that is not the
// student's answers 404 with the server's own message, which is shown as sent.
export function CvReviewOpened() {
  const { cvReviewId } = useParams()
  const [view, setView] = useState({ state: 'loading', review: null, error: null })

  useEffect(() => {
    let current = true
    setView({ state: 'loading', review: null, error: null })
    getCvReview(cvReviewId)
      .then((review) => current && setView({ state: 'ready', review, error: null }))
      .catch((error) => current && setView({ state: 'failed', review: null, error: describe(error) }))
    return () => {
      current = false
    }
  }, [cvReviewId])

  return (
    <div className="flex flex-col gap-6">
      <h1 className="text-3xl">{HEADING}</h1>
      <p>
        <TextLink to="/cv-review">{START_NEW_REVIEW}</TextLink>
      </p>

      {view.state === 'loading' && (
        <p role="status" className="text-muted-ink">
          {LOADING_REVIEW}
        </p>
      )}
      {view.state === 'failed' && <ErrorMessage>{view.error}</ErrorMessage>}
      {view.state === 'ready' && <CvReviewResult review={view.review} />}
    </div>
  )
}
