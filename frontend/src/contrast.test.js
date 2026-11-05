// The design system asks for text contrast of at least 4.5:1 (design-system.md; WCAG 2.2 AA). The colours are read
// from the tokens in index.css, so a changed token or a new pairing is checked, not remembered. The pairs are the
// ones text is actually set in: the page tint, the white cards, the muted background of a student's message.

import { readFileSync } from 'node:fs'
import { join } from 'node:path'

import { describe, expect, it } from 'vitest'

const css = readFileSync(join(import.meta.dirname, 'index.css'), 'utf8')

function token(name) {
  const match = css.match(new RegExp(`--color-${name}:\\s*(#[0-9a-fA-F]{6})`))
  expect(match, `--color-${name} is defined in index.css`).not.toBeNull()
  return match[1]
}

function luminance(hex) {
  const [r, g, b] = [1, 3, 5].map((i) => parseInt(hex.slice(i, i + 2), 16) / 255)
  const linear = (c) => (c <= 0.03928 ? c / 12.92 : ((c + 0.055) / 1.055) ** 2.4)
  return 0.2126 * linear(r) + 0.7152 * linear(g) + 0.0722 * linear(b)
}

function contrast(foreground, background) {
  const [lighter, darker] = [luminance(foreground), luminance(background)].sort((a, b) => b - a)
  return (lighter + 0.05) / (darker + 0.05)
}

describe('text contrast (design-system.md checklist: at least 4.5:1)', () => {
  it.each([
    ['ink', 'surface', 'body text in a card'],
    ['ink', 'tint', 'body text on the page'],
    ['ink', 'muted-bg', "a student's message, and a career's skill chip"],
    ['ink', 'secondary', "the open card's rank badge on the Recommendations screen"],
    ['muted-ink', 'surface', 'hints, placeholders and the pending message on a card'],
    ['muted-ink', 'tint', 'hints on the page'],
    ['muted-ink', 'muted-bg', 'the pending question'],
    ['destructive', 'surface', 'error text, which sits on white'],
    // the contract of Sprint 8C (design-system.md §2.1, Decision 115)
    ['text', 'page', 'all primary text'],
    ['text', 'grouped', "the student's turn, cards, chips"],
    ['text', 'fill', 'a pressed row'],
    ['text-secondary', 'page', 'secondary text, placeholders and quiet icons'],
    ['text-secondary', 'grouped', 'secondary text in a card'],
    ['text-secondary', 'fill', 'secondary text on a pressed row'],
    ['action', 'page', 'links, text buttons, citation chips'],
    ['action', 'grouped', 'a secondary button, a chip'],
    ['action', 'fill', 'a pressed secondary button'],
    ['on-action', 'action', 'the primary button'],
    ['on-action', 'action-pressed', 'the primary button while pressed'],
    ['on-action', 'danger', 'a destructive confirmation'],
    ['on-action', 'text', 'Stop'],
    ['on-action', 'text-secondary', 'Stop while pressed'],
    ['danger', 'page', 'an error, and a destructive action'],
    ['danger', 'grouped', 'a destructive button'],
  ])('%s on %s is at least 4.5:1 (%s)', (foreground, background) => {
    expect(contrast(token(foreground), token(background))).toBeGreaterThanOrEqual(4.5)
  })

  it('sets placeholder text in the muted text colour at full strength, not the browser or Tailwind default', () => {
    const rule = css.match(/::placeholder\s*\{([^}]*)\}/)
    expect(rule, 'a ::placeholder rule in index.css').not.toBeNull()
    expect(rule[1]).toMatch(/color:\s*var\(--color-muted-ink\)/)
    expect(rule[1]).toMatch(/opacity:\s*1/)
  })

  it('never fades text with opacity or sets error text on a translucent tint', () => {
    const components = [
      'components/ui.jsx',
      'components/Message.jsx',
      'components/AnswerProgress.jsx',
      'components/EntryGroup.jsx',
      'components/controls.jsx',
      'components/Sheet.jsx',
      'components/Cards.jsx',
      'pages/Guidance.jsx',
    ]
    for (const file of components) {
      const source = readFileSync(join(import.meta.dirname, file), 'utf8')
      expect(source, file).not.toMatch(/bg-destructive\/\d+/)
      expect(source, file).not.toMatch(/\btext-[a-z-]+\/\d+/)
      // only a disabled control is faded (WCAG exempts it): 60 % before Sprint 8C, 40 % in the contract (design-system.md §7)
      // (an element entering from nothing starts at 0 under `starting:`: a motion state, not faded text)
      expect(source, file).not.toMatch(/(?<!disabled:|starting:)\bopacity-\d+/)
      expect(source, file).not.toMatch(/disabled:opacity-(?!40\b|60\b)\d+/)
    }
  })

  it("draws every control's edge at 3:1 or more against the surfaces it sits on, and the focus ring too (design-system.md §2.3)", () => {
    for (const surface of ['page', 'grouped']) {
      expect(contrast(token('edge'), token(surface))).toBeGreaterThanOrEqual(3)
    }
    expect(contrast(token('action'), token('page'))).toBeGreaterThanOrEqual(3)
  })

  it('the amber button label is the only text below 4.5:1, and it is large and bold (3:1 applies)', () => {
    const ratio = contrast(token('on-accent'), token('accent'))
    expect(ratio).toBeGreaterThanOrEqual(3)
    expect(ratio).toBeLessThan(4.5)
    const ui = readFileSync(join(import.meta.dirname, 'components/ui.jsx'), 'utf8')
    expect(ui).toMatch(/bg-accent[^`]*text-xl font-semibold text-on-accent/)
  })
})
