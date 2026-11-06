// Applies the student's appearance choices before the first paint (design-system.md §24), so that a student who chose dark or a palette never
// sees the default for a moment. It is a plain script, loaded in the page's head, and does the one thing src/appearance.js does first: read
// the choices kept on this device and write them as attributes of the page's root. appearance.test.js holds the two in step.
(function () {
  var ALLOWED = {
    mode: ['auto', 'light', 'dark'],
    palette: ['warm', 'plain'],
    text: ['small', 'default', 'large', 'largest'],
    width: ['narrow', 'standard', 'wide'],
    fontUi: ['standard', 'readable', 'clear'],
    fontResponse: ['standard', 'readable', 'clear'],
    motion: ['auto', 'reduced'],
  }
  var DEFAULTS = { mode: 'auto', palette: 'warm', text: 'default', width: 'standard', fontUi: 'standard', fontResponse: 'standard', motion: 'auto' }
  var ATTRIBUTE = {
    mode: 'data-mode',
    palette: 'data-palette',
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
  Object.keys(ATTRIBUTE).forEach(function (key) {
    var value = ALLOWED[key].indexOf(stored[key]) >= 0 ? stored[key] : DEFAULTS[key]
    document.documentElement.setAttribute(ATTRIBUTE[key], value)
  })
})()
