import { useSyncExternalStore } from 'react'

// What a student chooses in Settings > Appearance (design-system.md §24; Decision 128). It is kept on this device, in the browser's own
// storage, and is not personal data: nothing is sent to the server, so it needs no migration and no consent, and it applies before the
// first paint (public/appearance-init.js reads the same key and writes the same attributes, so a student who chose dark never sees white).
// Every choice is an attribute of the page's root, which palettes.css and index.css read; no component knows the look it is in.

export const STORAGE_KEY = 'tunzacv.appearance'

export const DEFAULTS = {
  mode: 'auto',
  palette: 'warm',
  text: 'default',
  width: 'standard',
  fontUi: 'standard',
  fontResponse: 'standard',
  motion: 'auto',
}

/** The words each choice is shown with, in the order they are offered (the wording table, design-system.md §9). */
export const OPTIONS = {
  mode: [
    { value: 'auto', label: 'Automatic' },
    { value: 'light', label: 'Light' },
    { value: 'dark', label: 'Dark' },
  ],
  palette: [
    { value: 'warm', label: 'Warm', note: 'Sand and deep green' },
    { value: 'plain', label: 'Plain', note: 'Grey and blue' },
  ],
  text: [
    { value: 'small', label: 'Small' },
    { value: 'default', label: 'Default' },
    { value: 'large', label: 'Large' },
    { value: 'largest', label: 'Largest' },
  ],
  width: [
    { value: 'narrow', label: 'Narrow' },
    { value: 'standard', label: 'Standard' },
    { value: 'wide', label: 'Wide' },
  ],
  font: [
    { value: 'standard', label: 'Standard', note: 'The font your device uses' },
    { value: 'readable', label: 'Readable', note: 'A serif, for long reading' },
    { value: 'clear', label: 'Easy to read', note: 'Atkinson Hyperlegible, made for low vision' },
  ],
  motion: [
    { value: 'auto', label: 'Automatic' },
    { value: 'reduced', label: 'Reduce motion' },
  ],
}

const ALLOWED = {
  mode: OPTIONS.mode.map((option) => option.value),
  palette: OPTIONS.palette.map((option) => option.value),
  text: OPTIONS.text.map((option) => option.value),
  width: OPTIONS.width.map((option) => option.value),
  fontUi: OPTIONS.font.map((option) => option.value),
  fontResponse: OPTIONS.font.map((option) => option.value),
  motion: OPTIONS.motion.map((option) => option.value),
}

/** The attribute of the root each choice is written to. */
const ATTRIBUTE = {
  mode: 'data-mode',
  palette: 'data-palette',
  text: 'data-text',
  width: 'data-width',
  fontUi: 'data-font-ui',
  fontResponse: 'data-font-response',
  motion: 'data-motion',
}

/** What is stored, kept to the values that exist: anything else (an old or hand-edited value) falls back to the default. */
export function sanitise(raw) {
  const found = {}
  for (const key of Object.keys(DEFAULTS)) {
    found[key] = ALLOWED[key].includes(raw?.[key]) ? raw[key] : DEFAULTS[key]
  }
  return found
}

export function readAppearance() {
  try {
    return sanitise(JSON.parse(window.localStorage.getItem(STORAGE_KEY) ?? 'null'))
  } catch {
    return { ...DEFAULTS }
  }
}

let current = readAppearance()
const listeners = new Set()
let loadedClear = false

/** The attributes on the root for a set of choices; a default is written too, so the root always says what applies. */
export function applyAppearance(settings, root = document.documentElement) {
  for (const key of Object.keys(ATTRIBUTE)) {
    root.setAttribute(ATTRIBUTE[key], settings[key])
  }
  // Atkinson Hyperlegible is fetched only when it is chosen (a student who does not choose it never downloads it)
  if (!loadedClear && (settings.fontUi === 'clear' || settings.fontResponse === 'clear')) {
    loadedClear = true
    import('@fontsource-variable/atkinson-hyperlegible-next').catch(() => {
      loadedClear = false
    })
  }
  syncThemeColour(root)
}

/** The browser's own chrome (the address bar on a phone) takes the page's colour, in whichever look applies. */
function syncThemeColour(root) {
  const colour = getComputedStyle(root).getPropertyValue('--theme-page').trim()
  if (colour === '') {
    return
  }
  let tag = document.querySelector('meta[name="theme-color"]')
  if (!tag) {
    tag = document.createElement('meta')
    tag.setAttribute('name', 'theme-color')
    document.head.appendChild(tag)
  }
  tag.setAttribute('content', colour)
}

function emit() {
  listeners.forEach((listener) => listener())
}

export function setAppearance(change) {
  current = sanitise({ ...current, ...change })
  try {
    window.localStorage.setItem(STORAGE_KEY, JSON.stringify(current))
  } catch {
    // a browser that will not keep it still shows the choice for this visit
  }
  applyAppearance(current)
  emit()
}

export function resetAppearance() {
  current = { ...DEFAULTS }
  try {
    window.localStorage.removeItem(STORAGE_KEY)
  } catch {
    // as above
  }
  applyAppearance(current)
  emit()
}

/** Applies what is stored, once, when the app starts, and follows the device's own light or dark while the mode is "Match my device". */
export function startAppearance() {
  current = readAppearance()
  applyAppearance(current)
  window.addEventListener('storage', (event) => {
    if (event.key === STORAGE_KEY) {
      current = readAppearance()
      applyAppearance(current)
      emit()
    }
  })
  window.matchMedia?.('(prefers-color-scheme: dark)')?.addEventListener?.('change', () => syncThemeColour(document.documentElement))
}

const subscribe = (listener) => {
  listeners.add(listener)
  return () => listeners.delete(listener)
}

/** The student's choices, and the functions that change them (Settings reads and writes through this). */
export function useAppearance() {
  const settings = useSyncExternalStore(subscribe, () => current)
  return { settings, set: setAppearance, reset: resetAppearance }
}
