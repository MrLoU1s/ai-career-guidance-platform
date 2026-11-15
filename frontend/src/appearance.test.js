import { readFileSync } from 'node:fs'
import { join } from 'node:path'

import { afterEach, describe, expect, it } from 'vitest'

import { DEFAULTS, OPTIONS, STORAGE_KEY, applyAppearance, glassForcedOff, readAppearance, resetAppearance, sanitise, setAppearance } from './appearance.js'

// What a student chooses in Settings (design-system.md §24): kept on the device, applied as attributes of the root, and applied again before
// the first paint by public/appearance-init.js, which must agree with appearance.js on every value.

const root = document.documentElement
const ATTRIBUTES = [
  'mode', 'palette', 'accent', 'density', 'chat', 'avatar', 'scheme', 'text', 'width', 'font-ui', 'font-response', 'motion',
  'fields', 'glass', 'headings', 'pinned',
].map((name) => `data-${name}`)

afterEach(() => {
  resetAppearance()
  window.localStorage.clear()
  ATTRIBUTES.forEach((name) => root.removeAttribute(name))
})

describe('sanitise', () => {
  it('keeps what exists and puts the default in place of anything else', () => {
    expect(sanitise({ mode: 'dark', palette: 'plain', text: 'huge', width: undefined, fontUi: 'comic', motion: 'reduced' })).toEqual({
      ...DEFAULTS,
      mode: 'dark',
      palette: 'plain',
      motion: 'reduced',
    })
    expect(sanitise(null)).toEqual(DEFAULTS)
  })

  it('accepts the three keys of Decision 147 and the six new accents, and falls back on a bad value of each', () => {
    expect(DEFAULTS).toMatchObject({ fields: 'on', glass: 'on', headings: 'default' })
    expect(sanitise({ fields: 'off', glass: 'off', headings: 'largest', accent: 'mulberry' })).toEqual({
      ...DEFAULTS,
      fields: 'off',
      glass: 'off',
      headings: 'largest',
      accent: 'mulberry',
    })
    for (const accent of ['indigo', 'rose', 'moss', 'mulberry', 'slate', 'ink']) {
      expect(sanitise({ accent }).accent).toBe(accent)
    }
    expect(sanitise({ fields: 'sometimes', glass: 1, headings: 'huge', accent: 'neon' })).toEqual(DEFAULTS)
  })

  it('has "Keep Back and Next in view" on by default, accepts on and off, and falls back on anything else (Decision 152)', () => {
    expect(DEFAULTS.pinned).toBe('on')
    expect(sanitise({ pinned: 'off' }).pinned).toBe('off')
    expect(sanitise({ pinned: 'on' }).pinned).toBe('on')
    expect(sanitise({ pinned: 'sticky' }).pinned).toBe('on')
    expect(sanitise({ pinned: undefined }).pinned).toBe('on')
  })

  it('offers, for each choice, exactly the values it accepts', () => {
    expect(OPTIONS.mode.map((option) => option.value)).toEqual(['auto', 'light', 'dark'])
    expect(OPTIONS.palette.map((option) => option.value)).toEqual(['warm', 'plain', 'cool', 'contrast'])
    // Decision 147: twelve accents, the second six drawn in a second row
    expect(OPTIONS.accent.map((option) => option.value)).toEqual([
      'forest', 'ocean', 'clay', 'plum', 'ochre', 'lagoon', 'indigo', 'rose', 'moss', 'mulberry', 'slate', 'ink',
    ])
    expect(OPTIONS.headings.map((option) => option.value)).toEqual(['small', 'default', 'large', 'largest'])
    expect(OPTIONS.font.map((option) => option.value)).toEqual(['standard', 'inter', 'nunito', 'lora', 'clear'])
    expect(OPTIONS.density.map((option) => option.value)).toEqual(['comfortable', 'compact'])
    expect(OPTIONS.chat.map((option) => option.value)).toEqual(['bubbles', 'flat'])
  })
})

describe('keeping the choices', () => {
  it('stores a choice on the device and reads it back, and a reset removes it', () => {
    setAppearance({ mode: 'dark' })
    expect(JSON.parse(window.localStorage.getItem(STORAGE_KEY)).mode).toBe('dark')
    expect(readAppearance().mode).toBe('dark')
    resetAppearance()
    expect(window.localStorage.getItem(STORAGE_KEY)).toBeNull()
    expect(readAppearance()).toEqual(DEFAULTS)
  })

  it('reads a damaged value as the defaults, never as an error', () => {
    window.localStorage.setItem(STORAGE_KEY, '{not json')
    expect(readAppearance()).toEqual(DEFAULTS)
  })
})

describe('the script that runs before the first paint', () => {
  const script = readFileSync(join(import.meta.dirname, '..', 'public', 'appearance-init.js'), 'utf8')

  function attributesAfter(run) {
    ATTRIBUTES.forEach((name) => root.removeAttribute(name))
    run()
    return Object.fromEntries(ATTRIBUTES.map((name) => [name, root.getAttribute(name)]))
  }

  it.each([
    ['nothing stored', null],
    ['everything chosen', { mode: 'dark', palette: 'contrast', accent: 'plum', density: 'compact', chat: 'flat', avatar: 'off', text: 'large', width: 'wide', fontUi: 'lora', fontResponse: 'clear', motion: 'reduced', fields: 'off', glass: 'on', headings: 'largest' }],
    ['the new choices of Decision 147', { palette: 'cool', accent: 'ink', fields: 'off', glass: 'off', headings: 'small' }],
    ['a new choice that does not exist', { headings: 'enormous', fields: 'maybe', glass: 'half', accent: 'turquoise' }],
    ['an old value that no longer exists', { fontUi: 'readable', palette: 'plain' }],
    ['a value that does not exist', { mode: 'neon', palette: 'plain' }],
  ])('writes the same attributes as appearance.js (%s)', (_label, stored) => {
    if (stored === null) {
      window.localStorage.removeItem(STORAGE_KEY)
    } else {
      window.localStorage.setItem(STORAGE_KEY, JSON.stringify(stored))
    }
    const early = attributesAfter(() => new Function(script)())
    const later = attributesAfter(() => applyAppearance(readAppearance()))
    expect(early).toEqual(later)
  })

  it('writes the light or dark that applies, which the accents read', () => {
    window.localStorage.setItem(STORAGE_KEY, JSON.stringify({ mode: 'dark' }))
    new Function(script)()
    expect(root.getAttribute('data-scheme')).toBe('dark')
    window.localStorage.setItem(STORAGE_KEY, JSON.stringify({ mode: 'light' }))
    new Function(script)()
    expect(root.getAttribute('data-scheme')).toBe('light')
  })

  it('writes glass as it applies: on by default, and off in High contrast whatever was chosen', () => {
    window.localStorage.removeItem(STORAGE_KEY)
    new Function(script)()
    expect(root.getAttribute('data-glass')).toBe('on')
    expect(root.getAttribute('data-fields')).toBe('on')
    expect(root.getAttribute('data-headings')).toBe('default')
    window.localStorage.setItem(STORAGE_KEY, JSON.stringify({ palette: 'contrast', glass: 'on' }))
    new Function(script)()
    expect(root.getAttribute('data-glass')).toBe('off')
  })

  it('writes the defaults when the storage is unreadable', () => {
    window.localStorage.setItem(STORAGE_KEY, '[[[')
    const early = attributesAfter(() => new Function(script)())
    expect(early['data-mode']).toBe('auto')
    expect(early['data-palette']).toBe('warm')
  })
})

describe('glass is forced off whatever the setting (Decision 147)', () => {
  const real = window.matchMedia
  const script = readFileSync(join(import.meta.dirname, '..', 'public', 'appearance-init.js'), 'utf8')

  afterEach(() => {
    window.matchMedia = real
  })

  const deviceAsking = (asks) => {
    window.matchMedia = (query) => ({
      matches: query.includes('prefers-reduced-transparency') ? asks : false,
      addEventListener() {},
      removeEventListener() {},
    })
  }

  it('is on when chosen and nothing forces it off', () => {
    deviceAsking(false)
    expect(glassForcedOff(DEFAULTS)).toBeNull()
    applyAppearance({ ...DEFAULTS, glass: 'on' })
    expect(root.getAttribute('data-glass')).toBe('on')
  })

  it('is off in High contrast, though the student chose it', () => {
    deviceAsking(false)
    expect(glassForcedOff({ ...DEFAULTS, palette: 'contrast' })).toBe('contrast')
    applyAppearance({ ...DEFAULTS, palette: 'contrast', glass: 'on' })
    expect(root.getAttribute('data-glass')).toBe('off')
  })

  it('is off when the device asks for less transparency, and the same before the first paint', () => {
    deviceAsking(true)
    expect(glassForcedOff(DEFAULTS)).toBe('transparency')
    applyAppearance({ ...DEFAULTS, glass: 'on' })
    expect(root.getAttribute('data-glass')).toBe('off')
    root.removeAttribute('data-glass')
    window.localStorage.removeItem(STORAGE_KEY)
    new Function(script)()
    expect(root.getAttribute('data-glass')).toBe('off')
  })

  it('is off when the student switched it off, whatever the device says', () => {
    deviceAsking(false)
    applyAppearance({ ...DEFAULTS, glass: 'off' })
    expect(root.getAttribute('data-glass')).toBe('off')
  })
})
