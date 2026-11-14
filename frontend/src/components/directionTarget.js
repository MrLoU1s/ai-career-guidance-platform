import { useEffect, useState } from 'react'

import { directionProfile } from '../api.js'
import { describe } from '../errors.js'

/**
 * A direction handed over in router state (`{ direction: title }`, from a direction's tiles on Careers, Decision 148) made into a target
 * (Decision 149): its profile is asked for once (read from the shared cache, or written by the model the first time anyone asks), then
 * `onReady(target, title)` chooses it. Returns `null` when nothing was handed over or it is ready, `{ state: 'writing', title }` while it
 * is asked for, and `{ state: 'failed', title, error }` with the server's sentence when the profile could not be given.
 */
export function useDirectionTarget(requestedTitle, onReady) {
  const [status, setStatus] = useState(() => (requestedTitle ? { state: 'writing', title: requestedTitle } : null))

  useEffect(() => {
    if (!requestedTitle) {
      return undefined
    }
    let live = true
    directionProfile(requestedTitle)
      .then((profile) => {
        if (live) {
          onReady(profile.target, profile.title)
          setStatus(null)
        }
      })
      .catch((error) => live && setStatus({ state: 'failed', title: requestedTitle, error: describe(error) }))
    return () => {
      live = false
    }
    // asked for once, for the title the screen was opened with
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [requestedTitle])

  return status
}
