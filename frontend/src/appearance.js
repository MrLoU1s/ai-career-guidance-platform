import { useSyncExternalStore } from 'react'

// What a student chooses in Settings > Appearance (design-system.md §24; Decision 128). It is kept on this device, in the browser's own
// storage, and is not personal data: nothing is sent to the server, so it needs no migration and no consent, and it applies before the
// first paint (public/appearance-init.js reads the same key and writes the same attributes, so a student who chose dark never sees white).
// Every choice is an attribute of the page's root, which palettes.css and index.css read; no component knows the look it is in.

export const STORAGE_KEY = 'tunzacv.appearance'

export const DEFAULTS = {
  mode: 'auto',
  palette: 'warm',
  accent: 'auto',
  density: 'comfortable',
  chat: 'bubbles',
  avatar: 'on',
  text: 'default',
  width: 'standard',
  fontUi: 'standard',
  fontResponse: 'standard',
  motion: 'auto',
  // Decision 147 (design-system.md §30): the field's colour on a career, the glass on the bars, and the steps of the headings
  fields: 'on',
  glass: 'on',
  headings: 'default',
  // Decision 152: the interest check's Back and Next stay above the tab bar while a long question scrolls (on), or sit at the end of the page (off)
  pinned: 'on',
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
    { value: 'plain', label: 'Plain', note: 'Grey and white' },
    { value: 'cool', label: 'Cool', note: 'Slate and mist' },
    { value: 'contrast', label: 'High contrast', note: 'Black on white, squarer corners, thicker lines' },
  ],
  // the colour of what can be pressed, chosen apart from the look; "auto" is the look's own (green on Warm, blue on the others)
  accent: [
    { value: 'forest', label: 'Forest' },
    { value: 'ocean', label: 'Ocean' },
    { value: 'clay', label: 'Clay' },
    { value: 'plum', label: 'Plum' },
    { value: 'ochre', label: 'Ochre' },
    { value: 'lagoon', label: 'Lagoon' },
    // the second row (Decision 147): six more, drawn under the first six
    { value: 'indigo', label: 'Indigo' },
    { value: 'rose', label: 'Rose' },
    { value: 'moss', label: 'Moss' },
    { value: 'mulberry', label: 'Mulberry' },
    { value: 'slate', label: 'Slate' },
    { value: 'ink', label: 'Ink' },
  ],
  density: [
    { value: 'comfortable', label: 'Comfortable' },
    { value: 'compact', label: 'Compact' },
  ],
  chat: [
    { value: 'bubbles', label: 'Bubbles' },
    { value: 'flat', label: 'Flat' },
  ],
  text: [
    { value: 'small', label: 'Small' },
    { value: 'default', label: 'Default' },
    { value: 'large', label: 'Large' },
    { value: 'largest', label: 'Largest' },
  ],
  // the four heading styles' size (Decision 147): title 1 to 3 and headline, on every screen, written as `--heading-scale` 0.9, 1, 1.12 and 1.25
  headings: [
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
    { value: 'inter', label: 'Inter', note: 'Neutral and compact' },
    { value: 'nunito', label: 'Nunito', note: 'Rounded, softer and friendlier' },
    { value: 'lora', label: 'Lora', note: 'A serif, for long answers' },
    { value: 'clear', label: 'Atkinson Hyperlegible', note: 'Made for low vision' },
  ],
  motion: [
    { value: 'auto', label: 'Automatic' },
    { value: 'reduced', label: 'Reduce motion' },
  ],
}

const ALLOWED = {
  mode: OPTIONS.mode.map((option) => option.value),
  palette: OPTIONS.palette.map((option) => option.value),
  accent: ['auto', ...OPTIONS.accent.map((option) => option.value)],
  density: OPTIONS.density.map((option) => option.value),
  chat: OPTIONS.chat.map((option) => option.value),
  avatar: ['on', 'off'],
  text: OPTIONS.text.map((option) => option.value),
  width: OPTIONS.width.map((option) => option.value),
  fontUi: OPTIONS.font.map((option) => option.value),
  fontResponse: OPTIONS.font.map((option) => option.value),
  motion: OPTIONS.motion.map((option) => option.value),
  fields: ['on', 'off'],
  glass: ['on', 'off'],
  headings: OPTIONS.headings.map((option) => option.value),
  pinned: ['on', 'off'],
}

/** The attribute of the root each choice is written to. */
const ATTRIBUTE = {
  mode: 'data-mode',
  palette: 'data-palette',
  accent: 'data-accent',
  density: 'data-density',
  chat: 'data-chat',
  avatar: 'data-avatar',
  text: 'data-text',
  width: 'data-width',
  fontUi: 'data-font-ui',
  fontResponse: 'data-font-response',
  motion: 'data-motion',
  fields: 'data-fields',
  glass: 'data-glass',
  headings: 'data-headings',
  pinned: 'data-pinned',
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
const loadedFaces = new Set()
// the self-hosted files of the faces that are not loaded for everyone (Inter is, for the standard face)
const FACES = {
  nunito: () => import('@fontsource-variable/nunito'),
  lora: () => import('@fontsource-variable/lora'),
  clear: () => import('@fontsource-variable/atkinson-hyperlegible-next'),
}

const REDUCED_TRANSPARENCY = '(prefers-reduced-transparency: reduce)'

/**
 * Why glass is off whatever the student chose (Decision 147), or null when nothing forces it: 'contrast' (High contrast has no
 * see-through surface), 'transparency' (the device asks for less) and 'unsupported' (the browser cannot blur). The three are never
 * overridden by the setting.
 */
export function glassForcedOff(settings, win = window) {
  if (settings.palette === 'contrast') {
    return 'contrast'
  }
  if (win.matchMedia?.(REDUCED_TRANSPARENCY)?.matches) {
    return 'transparency'
  }
  const supports = win.CSS?.supports
  if (typeof supports === 'function' && !(supports.call(win.CSS, 'backdrop-filter', 'blur(1px)') || supports.call(win.CSS, '-webkit-backdrop-filter', 'blur(1px)'))) {
    return 'unsupported'
  }
  return null
}

/** The attributes on the root for a set of choices; a default is written too, so the root always says what applies. */
export function applyAppearance(settings, root = document.documentElement) {
  for (const key of Object.keys(ATTRIBUTE)) {
    root.setAttribute(ATTRIBUTE[key], settings[key])
  }
  // glass is written as it applies, not as it was chosen: "on" only when chosen and not forced off, so the bar's layout follows what is drawn
  root.setAttribute(ATTRIBUTE.glass, settings.glass === 'on' && glassForcedOff(settings) === null ? 'on' : 'off')
  // the light or dark that applies now, which the accents' rules read (the device's, while the mode is automatic)
  const dark = settings.mode === 'dark' || (settings.mode === 'auto' && Boolean(window.matchMedia?.('(prefers-color-scheme: dark)')?.matches))
  root.setAttribute('data-scheme', dark ? 'dark' : 'light')
  // A typeface other than the system's is fetched only when it is chosen (a student who does not choose it never downloads it)
  for (const face of new Set([settings.fontUi, settings.fontResponse])) {
    loadFace(face)
  }
  syncThemeColour(root)
}

/**
 * Fetches one of the self-hosted faces once, the first time anything asks for it: a choice in Settings, or a screen that draws in it
 * (Careers' numerals and heading in Lora, Decision 148). A face that is not one of them, or is already loaded, asks for nothing.
 */
export function loadFace(face) {
  if (FACES[face] && !loadedFaces.has(face)) {
    loadedFaces.add(face)
    FACES[face]().catch(() => loadedFaces.delete(face))
  }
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
  window.matchMedia?.('(prefers-color-scheme: dark)')?.addEventListener?.('change', () => {
    applyAppearance(current)
  })
  // a device that begins to ask for less transparency takes the glass off at once
  window.matchMedia?.(REDUCED_TRANSPARENCY)?.addEventListener?.('change', () => {
    applyAppearance(current)
  })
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
