import { Suspense, lazy } from 'react'

import { Loading, SkeletonText } from './components/states.jsx'

/** Where the time of the last automatic reload is kept, so a screen that cannot be fetched reloads the page once and never in a loop. */
const RELOAD_KEY = 'chunk-reload-at'
const RELOAD_GUARD_MS = 30_000

/**
 * Fetches a screen's file, and asks again when the connection drops (found 2026-11-25: one dropped connection on the administrator's Content
 * screen left it failed for good, because React keeps a failed fetch and "Try again" drew that same failure). It tries `attempts` times a short
 * while apart. If every try fails it reloads the page once, which is the one thing that makes a browser fetch the file afresh, and while the page
 * reloads the screen stays on its quiet skeleton rather than flashing an error. A reload within the last 30 seconds is not repeated: the
 * failure is then shown, with "Try again", so a file that is truly missing cannot loop.
 */
export function loadWithRetry(load, { attempts = 3, delayMs = 600, reload = () => window.location.reload() } = {}) {
  const attempt = (left) =>
    load().catch((error) => {
      if (left > 1) {
        return new Promise((resolve) => setTimeout(resolve, delayMs)).then(() => attempt(left - 1))
      }
      if (reloadedRecently()) {
        throw error
      }
      remember()
      reload()
      return new Promise(() => {})
    })
  return attempt(attempts)
}

function reloadedRecently() {
  try {
    const at = Number(window.sessionStorage.getItem(RELOAD_KEY))
    return Number.isFinite(at) && at > 0 && Date.now() - at < RELOAD_GUARD_MS
  } catch {
    // storage refused: with nothing to stop a loop, never reload by itself
    return true
  }
}

function remember() {
  try {
    window.sessionStorage.setItem(RELOAD_KEY, String(Date.now()))
  } catch {
    // reloadedRecently() has already refused when storage is unavailable
  }
}

/**
 * A screen fetched when it is first opened (Sprint 8C.5; design-system.md §25): the screens a student reaches seldom, the administrator's
 * screens and the account links from an email stay out of the first download, so a phone reads the assistant, Careers, CV coaching and
 * Profile and nothing else. While the file comes, the screen's place holds the same quiet skeleton every other loading place does. A file
 * that cannot be fetched is asked for again, then the page reloads once (loadWithRetry); if it still cannot be had, the error boundary round
 * the screen says so with "Try again", and that asks for the file again with a fresh attempt instead of drawing the failure it kept.
 *
 * @param load the dynamic import, `() => import('./pages/Interview.jsx')`
 * @param name the screen's exported name, `'Interview'`
 * @param options `attempts`, `delayMs` and `reload` for loadWithRetry; the tests use them
 */
export function lazyScreen(load, name, options) {
  let Screen
  function fresh() {
    return lazy(() =>
      loadWithRetry(load, options).then(
        (module) => ({ default: module[name] }),
        (error) => {
          // React keeps a failed fetch for good: the next draw gets a new one, so "Try again" fetches again
          Screen = fresh()
          throw error
        },
      ),
    )
  }
  Screen = fresh()
  function LazyScreen(props) {
    return (
      <Suspense
        fallback={
          <Loading what="Loading this screen…">
            <SkeletonText lines={3} />
          </Loading>
        }
      >
        <Screen {...props} />
      </Suspense>
    )
  }
  LazyScreen.displayName = `Lazy(${name})`
  return LazyScreen
}
