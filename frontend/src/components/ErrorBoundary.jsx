import { Component, useEffect, useRef } from 'react'

import { Button, buttonClass } from './controls.jsx'

// A screen that fails to draw (T-26, IX-20; design-system.md §20). Without a boundary one error in one component leaves the whole page
// blank, with no way back but the browser's address bar. A boundary around each screen keeps the shell: the student sees what happened to
// this screen, can try it again, and has the navigation still working. A boundary around the shell catches the rest, and the root catches
// the signed-out screens. The error's own text is never shown: it is for the console, and names code, not the student's task.

export const SCREEN_FAILED = 'Something went wrong on this screen'
export const SCREEN_FAILED_HELP = 'Nothing you have saved is lost. Try this screen again, or choose another area.'
export const PAGE_FAILED = 'Something went wrong'
export const PAGE_FAILED_HELP = 'Nothing you have saved is lost. Try again, or start again from the assistant.'

/** The failed screen's heading takes focus when it appears, so a keyboard and a screen reader land on what happened. */
function Crashed({ scope, onRetry }) {
  const heading = useRef(null)
  useEffect(() => {
    heading.current?.focus({ preventScroll: true })
  }, [])
  const screen = scope === 'screen'
  return (
    <div className={screen ? 'flex max-w-reading flex-col items-start gap-4' : 'mx-auto flex min-h-dvh max-w-reading flex-col items-start justify-center gap-4 px-4 py-12'}>
      <h1 ref={heading} tabIndex={-1} className="text-title-1">
        {screen ? SCREEN_FAILED : PAGE_FAILED}
      </h1>
      <p className="text-text-secondary">{screen ? SCREEN_FAILED_HELP : PAGE_FAILED_HELP}</p>
      <div className="flex flex-wrap gap-3">
        <Button kind="primary" onClick={onRetry}>
          Try again
        </Button>
        {/* a plain address, not a router link: when the shell itself failed, a full load is the way out of whatever it was in */}
        {!screen && (
          <a href="/assistant" className={buttonClass('secondary')}>
            Start again
          </a>
        )}
      </div>
    </div>
  )
}

/**
 * Catches an error thrown while its children draw.
 *
 * @param scope `'screen'` (inside the shell: a heading and "Try again", the navigation still working) or `'page'` (the whole page: for the
 *   shell and the root)
 * @param resetKey when it changes the boundary lets its children try again by themselves: the address, so that moving to another
 *   screen leaves a failed one behind
 */
export class ErrorBoundary extends Component {
  state = { failed: false }

  static getDerivedStateFromError() {
    return { failed: true }
  }

  componentDidCatch(error, info) {
    // for the developer's console only: the student is told what happened to the screen, not why
    console.error('A screen failed to draw.', error, info?.componentStack)
  }

  componentDidUpdate(previous) {
    if (this.state.failed && previous.resetKey !== this.props.resetKey) {
      this.reset()
    }
  }

  reset = () => this.setState({ failed: false })

  render() {
    if (this.state.failed) {
      return <Crashed scope={this.props.scope ?? 'screen'} onRetry={this.reset} />
    }
    return this.props.children
  }
}
