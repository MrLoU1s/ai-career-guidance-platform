// Applies the student's appearance choices before the first paint (design-system.md §24), so that a student who chose dark or a palette never
// sees the default for a moment. It is a plain script, loaded in the page's head, and does the one thing src/appearance.js does first: read
// the choices kept on this device and write them as attributes of the page's root. appearance.test.js holds the two in step.
(function () {
  var ALLOWED = {
    mode: ['auto', 'light', 'dark'],
    palette: ['warm', 'plain', 'cool', 'contrast'],
    accent: ['auto', 'forest', 'ocean', 'clay', 'plum', 'ochre', 'lagoon'],
    density: ['comfortable', 'compact'],
    chat: ['bubbles', 'flat'],
    avatar: ['on', 'off'],
    text: ['small', 'default', 'large', 'largest'],
    width: ['narrow', 'standard', 'wide'],
    fontUi: ['standard', 'inter', 'nunito', 'lora', 'clear'],
    fontResponse: ['standard', 'inter', 'nunito', 'lora', 'clear'],
    motion: ['auto', 'reduced'],
  }
  var DEFAULTS = {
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
  }
  var ATTRIBUTE = {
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
  }
  var stored = {}
  try {
    stored = JSON.parse(window.localStorage.getItem('tunzacv.appearance') || 'null') || {}
  } catch (error) {
    stored = {}
  }
  var chosen = {}
  Object.keys(ATTRIBUTE).forEach(function (key) {
    var value = ALLOWED[key].indexOf(stored[key]) >= 0 ? stored[key] : DEFAULTS[key]
    chosen[key] = value
    document.documentElement.setAttribute(ATTRIBUTE[key], value)
  })
  // the light or dark that applies now, which the accents' rules read
  var dark =
    chosen.mode === 'dark' ||
    (chosen.mode === 'auto' && !!window.matchMedia && window.matchMedia('(prefers-color-scheme: dark)').matches)
  document.documentElement.setAttribute('data-scheme', dark ? 'dark' : 'light')
})()
