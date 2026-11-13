import { useSyncExternalStore } from 'react'

/**
 * The sidebar's state on a wide screen (Decision 145): collapsed to a rail of icons or open, and its width while open, which the student
 * drags or moves with the keyboard. Kept on this device and browser, as the appearance is (design-system.md §24): a convenience of the
 * device, never sent to the platform, and the sidebar draws correctly when the browser refuses storage.
 */
export const SIDEBAR_KEY = 'tunzacv.sidebar'
/** The width the sidebar opens at and goes back to on a double-click of its edge; the least and the most it can be dragged to. */
export const SIDEBAR_DEFAULT = 240
export const SIDEBAR_MIN = 240
export const SIDEBAR_MAX = 400
/** How far one arrow key moves the edge. */
export const SIDEBAR_STEP = 16

export const DEFAULTS = { collapsed: false, width: SIDEBAR_DEFAULT }

export const clampWidth = (width) => {
  const value = Math.round(Number(width))
  return Number.isFinite(value) ? Math.min(SIDEBAR_MAX, Math.max(SIDEBAR_MIN, value)) : SIDEBAR_DEFAULT
}

/** What is stored, kept to what the sidebar can be: anything else (an old or hand-edited value) falls back to the default. */
export function sanitise(raw) {
  return { collapsed: raw?.collapsed === true, width: clampWidth(raw?.width) }
}

export function readSidebar() {
  try {
    return sanitise(JSON.parse(window.localStorage.getItem(SIDEBAR_KEY) ?? 'null'))
  } catch {
    return { ...DEFAULTS }
  }
}

let current = readSidebar()
const listeners = new Set()
const emit = () => listeners.forEach((listener) => listener())
const subscribe = (listener) => {
  listeners.add(listener)
  return () => listeners.delete(listener)
}

/** Changes the sidebar and keeps the change on the device; `persist` false keeps only the screen's state (while a drag is under way). */
export function setSidebar(change, persist = true) {
  current = sanitise({ ...current, ...change })
  if (persist) {
    try {
      window.localStorage.setItem(SIDEBAR_KEY, JSON.stringify(current))
    } catch {
      // a browser that refuses storage: the choice lasts the page
    }
  }
  emit()
}

/** Reads the device's stored state again (a test's fresh start, or another tab's change). */
export function reloadSidebar() {
  current = readSidebar()
  emit()
}

/** The sidebar's state, and the function that changes it. */
export function useSidebar() {
  const state = useSyncExternalStore(subscribe, () => current, () => DEFAULTS)
  return { ...state, set: setSidebar }
}
