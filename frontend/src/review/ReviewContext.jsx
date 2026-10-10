import { createContext, useCallback, useContext, useEffect, useMemo, useRef, useState } from 'react'

import { reviewCv } from '../api.js'
import { useAuth } from '../auth/AuthContext.jsx'
import { describe } from '../errors.js'

const ReviewContext = createContext(null)

/**
 * The one CV review a student may have in flight (NFR-11; Decision 58, R2), held above the routes so that it survives
 * moving between screens, as a chat question does: the request keeps running, and coming back to the CV Review screen
 * shows the progress again, then the review. Nothing here is stored anywhere. The server stores a review whatever the
 * browser does, so a reload loses only what was on screen, and Stage 3's list of past reviews finds it again. The last
 * review, or the last refusal, stays until the next review, a sign-out or a reload; it is not cleared when the student
 * leaves the screen, because React's development mode unmounts and remounts a screen once when it first appears, and
 * a clear there would wipe an outcome before it was seen.
 *
 * The file is held only while the request runs and is dropped with it; the browser never keeps a copy.
 */
export function ReviewProvider({ children }) {
  const { session } = useAuth()
  const [pending, setPending] = useState(null)
  const [result, setResult] = useState(null)
  const [failure, setFailure] = useState(null)
  const busy = useRef(false)

  // Signing out, or a session that ended, leaves nothing of a review behind.
  useEffect(() => {
    if (session === null) {
      busy.current = false
      setPending(null)
      setResult(null)
      setFailure(null)
    }
  }, [session])

  const submit = useCallback(async (file, careerId) => {
    if (busy.current) {
      return
    }
    busy.current = true
    setResult(null)
    setFailure(null)
    setPending({ startedAt: Date.now() })
    try {
      setResult(await reviewCv(file, careerId))
    } catch (error) {
      if (error?.status === 401) {
        // The session is over; the api module has already sent the student back to sign-in.
        busy.current = false
        setPending(null)
        return
      }
      setFailure(describe(error))
    }
    busy.current = false
    setPending(null)
  }, [])

  const value = useMemo(() => ({ pending, result, failure, submit }), [pending, result, failure, submit])
  return <ReviewContext.Provider value={value}>{children}</ReviewContext.Provider>
}

export function useReview() {
  const value = useContext(ReviewContext)
  if (value === null) {
    throw new Error('useReview must be used inside <ReviewProvider>')
  }
  return value
}
