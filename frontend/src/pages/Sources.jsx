import { useCallback, useEffect, useState } from 'react'
import { useLocation, useNavigate } from 'react-router'

import { getCredits } from '../api.js'
import { ErrorMessage } from '../components/ui.jsx'
import { describe } from '../errors.js'

// Screen S10 (Decision 48(f); Decision 53, D3): the attribution text every credited source requires, one section for
// each, as plain text. Every "Retrieved from:" line links here, which is how the licences' credit conditions are met.
// The text is the server's, read from the source register, and is shown untouched: no link is made from it, and no
// logo or emblem appears (the ILO's terms forbid its emblem).
export function Sources() {
  const [credits, setCredits] = useState({ state: 'loading', items: [], error: null })
  const navigate = useNavigate()
  const location = useLocation()

  const load = useCallback(() => {
    setCredits({ state: 'loading', items: [], error: null })
    getCredits()
      .then((items) => setCredits({ state: 'ready', items, error: null }))
      .catch((error) => setCredits({ state: 'failed', items: [], error: describe(error) }))
  }, [])

  useEffect(() => {
    load()
  }, [load])

  // Back to where the student came from; opened directly, back to the conversations.
  const back = () => (location.key === 'default' ? navigate('/guidance') : navigate(-1))

  return (
    <div className="flex max-w-3xl flex-col gap-6">
      <div className="flex flex-col gap-2">
        <h1 className="text-3xl">Sources and credits</h1>
        <p className="text-muted-ink">Answers are drawn from these sources. Each is credited as its licence requires.</p>
      </div>
      {credits.state === 'loading' && (
        <p role="status" className="text-muted-ink">
          Loading the sources…
        </p>
      )}
      {credits.state === 'failed' && (
        <div className="flex flex-col items-start gap-4">
          <ErrorMessage>{credits.error}</ErrorMessage>
          <button
            type="button"
            onClick={load}
            className="rounded-lg border border-primary px-4 py-2 font-semibold text-ink transition duration-150 hover:bg-muted-bg"
          >
            Try again
          </button>
        </div>
      )}
      {credits.state === 'ready' && (
        <ul className="flex flex-col divide-y divide-border-tint border-y border-border-tint">
          {credits.items.map((credit) => (
            <li key={credit.sourceId} className="flex flex-col gap-2 py-6">
              <h2 className="text-xl">{credit.name}</h2>
              <p className="whitespace-pre-line break-words">{credit.attribution}</p>
            </li>
          ))}
        </ul>
      )}
      <button
        type="button"
        onClick={back}
        className="self-start rounded font-semibold text-ink underline underline-offset-4 transition duration-150 hover:bg-muted-bg"
      >
        Back
      </button>
    </div>
  )
}
