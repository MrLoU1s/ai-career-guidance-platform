import { focusables } from '../components/modal.js'

// The assistant's keyboard order (T-24, X-04, IX-16; design-system.md §21). The composer lies at the foot of the page and the history at its
// side, so the order the page is written in is not the order a student writing a question wants: from the box, Tab goes to the actions of
// the last answer, which is the thing they have just read, and then to the history; Shift+Tab goes back the same way. Inside each stop
// Tab moves as it always does, and past the history it carries on through the page as the browser would.

export const HISTORY_COLUMN = 'conversation-history'
export const HISTORY_BUTTON = 'history-open'
export const HISTORY_TOGGLE = 'history-toggle'

const wide = () => typeof window.matchMedia === 'function' && window.matchMedia('(min-width: 1024px)').matches

/**
 * The stops, in order, each the controls inside it: the composer, the last answer (its sources, cards, actions and follow-ups) and the
 * history (the column from 1024 px when it is shown, otherwise the button that opens or shows it). A stop with nothing to reach is left out.
 */
export function keyboardStops({ composer, columnShown }) {
  const answers = document.querySelectorAll('[data-turn="answer"]')
  const last = answers.length > 0 ? answers[answers.length - 1] : null
  let history
  if (wide() && columnShown) {
    history = focusables(document.getElementById(HISTORY_COLUMN))
  } else {
    history = [document.getElementById(wide() ? HISTORY_TOGGLE : HISTORY_BUTTON)].filter(Boolean)
  }
  return [focusables(composer), focusables(last), history].filter((items) => items.length > 0)
}

/**
 * A key pressed inside the assistant: Tab from the last control of a stop goes to the first of the next, and Shift+Tab from the first
 * goes to the last of the one before. Anything else, and every other place, is left to the browser.
 */
export function moveInOrder(event, stops) {
  if (event.key !== 'Tab' || event.altKey || event.ctrlKey || event.metaKey || event.defaultPrevented) {
    return
  }
  const at = stops.findIndex((items) => items.includes(event.target))
  if (at < 0) {
    return
  }
  const items = stops[at]
  if (!event.shiftKey && event.target === items[items.length - 1] && at < stops.length - 1) {
    event.preventDefault()
    stops[at + 1][0].focus()
  } else if (event.shiftKey && event.target === items[0] && at > 0) {
    event.preventDefault()
    const before = stops[at - 1]
    before[before.length - 1].focus()
  }
}
