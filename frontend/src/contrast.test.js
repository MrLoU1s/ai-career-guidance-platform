// Contrast for every pairing the contract allows (design-system.md §2.1 and §2.3; WCAG 2.2 AA), computed from the tokens in index.css, so
// a changed token is checked, not remembered: text at 4.5:1 or more; a control's edge, and the focus ring, at 3:1 or more. Rewritten at
// 8C.4's tokens layer, when the tokens of Decision 18 (teal, amber, tint, ink) left.

import { readFileSync, readdirSync, statSync } from 'node:fs'
import { join, relative } from 'node:path'

import { describe, expect, it } from 'vitest'

const SRC = import.meta.dirname
const css = readFileSync(join(SRC, 'index.css'), 'utf8')
const palettes = readFileSync(join(SRC, 'palettes.css'), 'utf8')

// The four looks (Warm and Plain, each in light and dark; design-system.md §24). palettes.css marks each set of values with an `@palette`
// comment, and a look that has two rules (the device's setting and the student's choice) has the same values in both, which is checked too.
const NAMES = ['warm-light', 'warm-dark', 'plain-light', 'plain-dark', 'cool-light', 'cool-dark', 'contrast-light', 'contrast-dark']
const ACCENTS = ['forest', 'ocean', 'clay', 'plum', 'ochre', 'lagoon', 'indigo', 'rose', 'moss', 'mulberry', 'slate', 'ink']
// the nine fields' hues (Decision 147; design-system.md §30) and the looks that draw them (High contrast draws every field in the secondary text)
const FIELD_IDS = ['computing', 'health', 'science', 'engineering', 'business', 'society', 'creative', 'education', 'services']
const FIELD_LOOKS = NAMES.filter((name) => !name.startsWith('contrast'))
const MARK = '/* @palette '
const VALUE = /--theme-([a-z-]+):\s*(#[0-9a-fA-F]{6})/g

function valuesOf(part) {
  const found = {}
  for (const match of part.matchAll(VALUE)) {
    found[match[1]] = match[2]
  }
  return found
}

const looks = {}
for (const name of NAMES) {
  looks[name] = palettes
    .split(MARK)
    .slice(1)
    .filter((part) => part.startsWith(`${name} */`))
    .map(valuesOf)
}

function luminance(hex) {
  const [r, g, b] = [1, 3, 5].map((i) => parseInt(hex.slice(i, i + 2), 16) / 255)
  const linear = (c) => (c <= 0.04045 ? c / 12.92 : ((c + 0.055) / 1.055) ** 2.4)
  return 0.2126 * linear(r) + 0.7152 * linear(g) + 0.0722 * linear(b)
}

function contrast(foreground, background) {
  const [lighter, darker] = [luminance(foreground), luminance(background)].sort((a, b) => b - a)
  return (lighter + 0.05) / (darker + 0.05)
}

/** `share` of `foreground` over `background`, as an opaque colour: what a translucent fill looks like over what is behind it. */
function mixed(foreground, background, share) {
  const parse = (hex) => [1, 3, 5].map((i) => parseInt(hex.slice(i, i + 2), 16))
  const a = parse(foreground)
  const b = parse(background)
  return `#${a.map((c, i) => Math.round(c * share + b[i] * (1 - share)).toString(16).padStart(2, '0')).join('')}`
}

describe.each(NAMES)('contrast of the %s look (design-system.md §2.1 and §24)', (name) => {
  const [colours] = looks[name]
  const token = (key) => {
    expect(colours[key], `--theme-${key} is defined for ${name}`).toBeDefined()
    return colours[key]
  }

  it('has the same values wherever palettes.css sets it', () => {
    expect(looks[name].length).toBeGreaterThan(0)
    for (const other of looks[name]) {
      expect(other).toEqual(colours)
    }
  })

  it.each([
    ['text', 'page', 'all primary text'],
    ['text', 'grouped', "the student's turn, cards, chips"],
    ['text', 'fill', 'a pressed or selected row'],
    ['text-secondary', 'page', 'secondary text, placeholders and quiet icons'],
    ['text-secondary', 'grouped', 'secondary text in a card'],
    ['text-secondary', 'fill', 'secondary text on a pressed row'],
    ['action', 'page', 'links, text buttons, citation chips'],
    ['action', 'grouped', 'a secondary button, an action chip'],
    ['action', 'fill', 'a pressed secondary button, the selected tab'],
    ['on-action', 'action', 'the primary button'],
    ['on-action', 'action-pressed', 'the primary button while pressed'],
    ['on-action', 'danger', 'a destructive confirmation, and a destructive button while pressed'],
    ['on-action', 'danger-pressed', 'a destructive confirmation while pressed'],
    ['page', 'action', "a chosen checkbox's tick, a chosen radio's centre"],
    ['on-action', 'text', 'Stop, and the mark of the assistant'],
    ['on-action', 'text-secondary', 'Stop while pressed'],
    ['danger', 'page', 'an error, and a destructive action'],
    ['danger', 'grouped', 'an error in a card'],
    // Decision 131: a deletion is clay, a quieter red, and the notice after a small deletion is a dark pill in every look (§26)
    ['clay', 'page', "a deletion's icon in a menu, and its words"],
    ['clay', 'grouped', 'the quiet delete button, and the confirming button of a sheet'],
    ['clay', 'fill', 'the quiet delete button while it rests on the pressed grey'],
    ['on-clay', 'clay', 'the quiet delete button while pressed'],
    ['on-toast', 'toast', 'the words of the notice after a small deletion'],
    ['toast-action', 'toast', 'Undo, and the trash beside the words'],
    // the landing page's bands (Decision 159; design-system.md §34): the sand bands and rows, the chapter cards and the steps carry the text, the
    // secondary text and the action's links; the closing band is the action tint, read in the text colour; a chapter's number is the page colour on the text colour
    ['text', 'action-tint', "the closing band's heading and line"],
    ['page', 'text', "a chapter's number, on its dark circle"],
  ])('%s on %s is at least 4.5:1 (%s)', (foreground, background) => {
    expect(contrast(token(foreground), token(background))).toBeGreaterThanOrEqual(4.5)
  })

  it.each([
    ['edge', 'page'],
    ['edge', 'grouped'],
    ['action', 'page'],
    ['action', 'grouped'],
    ['clay', 'clay-tint'],
    ['toast-action', 'toast'],
  ])("%s on %s is at least 3:1 (a control's boundary; the focus ring; a badge's icon)", (foreground, background) => {
    expect(contrast(token(foreground), token(background))).toBeGreaterThanOrEqual(3)
  })

  it("tells a landing band from the page, so that the wave edges, the sand rows and the step circles are seen in every look (design-system.md §34)", () => {
    // not text and not a control: a surface, which needs only to be told from what it lies on (1.05:1); High contrast makes it plain
    expect(contrast(token('grouped'), token('page'))).toBeGreaterThanOrEqual(1.05)
    expect(contrast(token('action-tint'), token('page'))).toBeGreaterThanOrEqual(1.05)
  })

  it('treats the separator as decoration only: it is never text and never a control edge', () => {
    expect(contrast(token('separator'), token('page'))).toBeLessThan(3)
  })
})

// The accents (Decision 132) are chosen apart from the look, so every accent is checked against every look in the same mode: what can be pressed
// is text on the page, on a card and on the pressed grey (4.5:1), its edge and the focus ring 3:1, and the words on it 4.5:1, also while pressed.
const accentOf = (name) => {
  const [part] = palettes
    .split('/* @accent ')
    .slice(1)
    .filter((chunk) => chunk.startsWith(`${name} */`))
  return valuesOf(part)
}

describe.each(ACCENTS.flatMap((accent) => ['light', 'dark'].map((mode) => [accent, mode])))('the %s accent in %s', (accent, mode) => {
  const colours = accentOf(`${accent}-${mode}`)
  it('has its four values', () => {
    for (const key of ['action', 'action-pressed', 'on-action', 'action-tint']) {
      expect(colours[key], key).toBeDefined()
    }
  })
  it.each(NAMES.filter((name) => name.endsWith(mode)))('is legible on the %s look', (name) => {
    const [look] = looks[name]
    for (const surface of ['page', 'grouped', 'fill']) {
      expect(contrast(colours.action, look[surface]), `action on ${surface}`).toBeGreaterThanOrEqual(4.5)
    }
    expect(contrast(colours.action, look.page), 'the focus ring').toBeGreaterThanOrEqual(3)
    expect(contrast(look.text, colours['action-tint']), 'text on the tint').toBeGreaterThanOrEqual(4.5)
  })
  it('carries legible words, resting and pressed', () => {
    expect(contrast(colours['on-action'], colours.action)).toBeGreaterThanOrEqual(4.5)
    expect(contrast(colours['on-action'], colours['action-pressed'])).toBeGreaterThanOrEqual(4.5)
  })
})

// The nine fields' hues are content colours (Decision 147): a dot and a tint beside a name, and text where a screen wants to colour one.
// Each is checked as text on the page and on a card in every look but High contrast, where every field takes the secondary text colour.
describe.each(FIELD_LOOKS)('the field hues in the %s look', (name) => {
  const [look] = looks[name]
  it.each(FIELD_IDS)('%s is at least 4.5:1 on the page and on a card, and the number stays legible on its tint', (field) => {
    const hue = look[`field-${field}`]
    expect(hue, `--theme-field-${field} in ${name}`).toBeDefined()
    expect(contrast(hue, look.page), 'on the page').toBeGreaterThanOrEqual(4.5)
    expect(contrast(hue, look.grouped), 'on a card').toBeGreaterThanOrEqual(4.5)
    // the number's circle is the hue at 16 % (26 % open) over the page, and the number in it is the text colour
    for (const share of [0.16, 0.26]) {
      expect(contrast(look.text, mixed(hue, look.page, share)), `number on ${share}`).toBeGreaterThanOrEqual(4.5)
    }
  })
})

describe('the field hues in High contrast', () => {
  it('are the secondary text colour, which every look defines, so a field is never colour alone', () => {
    const palette = palettes.split('/* @palette ').filter((part) => part.startsWith('contrast-'))
    expect(palette).toHaveLength(2)
    for (const part of palette) {
      for (const field of FIELD_IDS) {
        expect(part).toContain(`--theme-field-${field}: var(--theme-text-secondary);`)
      }
    }
  })
})

// Glass (Decision 147): the bar's translucent fill is the page at 62 % over whatever is behind it (the page, a card, a pressed row, the wash of the
// accent that gives the glass something to reflect), blurred. The words on it are checked over each of those, for every look but High contrast,
// where glass is off; the dark pill of a notice is its own colour at 85 % and its words are checked the same way.
describe.each(FIELD_LOOKS)('the glass of the %s look', (name) => {
  const [look] = looks[name]
  const mode = name.endsWith('dark') ? 'dark' : 'light'
  const washes = ACCENTS.map((accent) => mixed(accentOf(`${accent}-${mode}`).action, look.page, 0.16))
  const behind = { page: look.page, card: look.grouped, pressed: look.fill, ...Object.fromEntries(washes.map((wash, i) => [`the ${ACCENTS[i]} wash`, wash])) }

  it.each(Object.keys(behind))("the bar's title and its line beneath are legible over the 62 percent fill on %s", (where) => {
    const fill = mixed(look.page, behind[where], 0.62)
    expect(contrast(look.text, fill), 'title').toBeGreaterThanOrEqual(4.5)
    expect(contrast(look['text-secondary'], fill), 'the line beneath').toBeGreaterThanOrEqual(4.5)
    expect(contrast(look.action, fill), 'an action in the bar').toBeGreaterThanOrEqual(4.5)
  })

  it.each(Object.keys(behind))('the notice after a deletion keeps its words legible over the 85 percent fill on %s', (where) => {
    const fill = mixed(look.toast, behind[where], 0.85)
    expect(contrast(look['on-toast'], fill), 'its words').toBeGreaterThanOrEqual(4.5)
    expect(contrast(look['toast-action'], fill), 'Undo').toBeGreaterThanOrEqual(4.5)
  })
})

describe('the Plain light look keeps red off the pressed grey (§2.3, rule 1)', () => {
  it('has red below 4.5:1 on fill, the reason for the rule, so that a token change which lifts it is noticed', () => {
    // source-rules.test.js refuses the pairing in the code
    expect(contrast(looks['plain-light'][0].danger, looks['plain-light'][0].fill)).toBeLessThan(4.5)
  })
})

describe('the index (design-system.md §2.1 and §24)', () => {
  it('reads every colour from palettes.css and defines none of its own but the sheet and its print', () => {
    for (const [, value] of css.matchAll(/--color-([a-z-]+):\s*([^;]+);/g).map((m) => [m[1], m[2]])) {
      expect(value).toMatch(/^var\(--theme-[a-z-]+\)$|^#(?:ffffff|000000)$/)
    }
  })

  it('sets placeholder text in the secondary text colour at full strength, not the browser default', () => {
    const rule = css.match(/::placeholder\s*\{([^}]*)\}/)
    expect(rule, 'a ::placeholder rule in index.css').not.toBeNull()
    expect(rule[1]).toMatch(/color:\s*var\(--color-text-secondary\)/)
    expect(rule[1]).toMatch(/opacity:\s*1/)
  })

  it('gives the page its text colour on its background, and the focus ring the action colour', () => {
    // the base layer's own rule, indented; the glass wash on `body` further down is a different rule
    const body = css.match(/^ {2}body\s*\{([^}]*)\}/m)
    expect(body[1]).toMatch(/background-color:\s*var\(--color-page\)/)
    expect(body[1]).toMatch(/color:\s*var\(--color-text\)/)
    const focus = css.match(/:focus-visible\s*\{([^}]*)\}/)
    expect(focus[1]).toMatch(/outline:\s*2px solid var\(--color-action\)/)
    expect(focus[1]).toMatch(/outline-offset:\s*2px/)
  })

  it('never fades text with opacity: only a disabled control is faded, to 40 % (§14), and an element entering starts from 0', () => {
    function walk(dir) {
      return readdirSync(dir).flatMap((name) => {
        const path = join(dir, name)
        if (statSync(path).isDirectory()) {
          return name === 'node_modules' ? [] : walk(path)
        }
        return /\.jsx?$/.test(name) && !/\.test\./.test(name) ? [path] : []
      })
    }
    for (const path of walk(SRC)) {
      const source = readFileSync(path, 'utf8')
      const file = relative(SRC, path)
      expect(source, file).not.toMatch(/\b(?:bg|text|border)-[a-z-]+\/\d+/)
      expect(source, file).not.toMatch(/(?<!disabled:|starting:|lg:starting:)\bopacity-\d+/)
      expect(source, file).not.toMatch(/disabled:opacity-(?!40\b)\d+/)
    }
  })
})
