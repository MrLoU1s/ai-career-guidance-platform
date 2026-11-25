// What the landing page (Decision 159; v2 plan §6.24) asks of the device before it moves or plays anything. Kept apart from the components so
// that each rule is one pure function a test can call, and so that a missing browser feature (jsdom has no matchMedia, no
// IntersectionObserver and no playing media) is answered here once and never by a crash in a component.

/** "Wide" for the film is the design system's regular width (design-system.md §5): from here the film autoplays, silent, once it is in view. */
export const WIDE_QUERY = '(min-width: 1024px)'

const matches = (query) => typeof window !== 'undefined' && typeof window.matchMedia === 'function' && window.matchMedia(query).matches

/** Whether the visitor asked for less motion: the device's setting, or the student's own choice in Settings (`data-motion`, design-system.md §24). */
export function reducedMotion() {
  return (typeof document !== 'undefined' && document.documentElement.dataset.motion === 'reduced') || matches('(prefers-reduced-motion: reduce)')
}

/** Whether the visitor asked the browser to save data (Chrome's "Lite mode" and Data Saver; Safari and Firefox do not say). */
export function savingData() {
  return typeof navigator !== 'undefined' && navigator.connection?.saveData === true
}

/**
 * The film plays by itself only on a wide screen, for a visitor who has not asked for less motion or less data. On a phone it plays when
 * the visitor presses it, so a 5 MB file is never fetched on a data bundle unasked (§6.24, "The film").
 */
export function shouldAutoplayFilm({ wide, reducedMotion: reduced, saveData }) {
  return wide === true && reduced !== true && saveData !== true
}

/** `shouldAutoplayFilm` for this device, read when the film is on the page. */
export function filmMayAutoplay() {
  return shouldAutoplayFilm({ wide: matches(WIDE_QUERY), reducedMotion: reducedMotion(), saveData: savingData() })
}

/**
 * How the page's sections come into view: `timeline` where the browser has CSS scroll-driven animation (index.css does it all, with no
 * script after this decision), `observer` where it has only IntersectionObserver (script adds a class as each section arrives), and `none`
 * everywhere else and for any visitor who asked for less motion, so that nothing is ever hidden that nothing will show.
 */
export function revealMode() {
  if (reducedMotion()) {
    return 'none'
  }
  if (typeof CSS !== 'undefined' && typeof CSS.supports === 'function' && CSS.supports('animation-timeline: view()')) {
    return 'timeline'
  }
  return typeof IntersectionObserver === 'function' ? 'observer' : 'none'
}
