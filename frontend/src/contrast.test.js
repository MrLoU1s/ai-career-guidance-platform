// Contrast for every pairing the contract allows (design-system.md §2.1 and §2.3; WCAG 2.2 AA), computed from the tokens in index.css, so
// a changed token is checked, not remembered: text at 4.5:1 or more; a control's edge, and the focus ring, at 3:1 or more. Rewritten at
// 8C.4's tokens layer, when the tokens of Decision 18 (teal, amber, tint, ink) left.

import { readFileSync, readdirSync, statSync } from 'node:fs'
import { join, relative } from 'node:path'

import { describe, expect, it } from 'vitest'

const SRC = import.meta.dirname
const css = readFileSync(join(SRC, 'index.css'), 'utf8')

function token(name) {
  const match = css.match(new RegExp(`--color-${name}:\\s*(#[0-9a-fA-F]{6})`))
  expect(match, `--color-${name} is defined in index.css`).not.toBeNull()
  return match[1]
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

describe('contrast (design-system.md §2.1)', () => {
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
    ['on-action', 'text', 'Stop'],
    ['on-action', 'text-secondary', 'Stop while pressed'],
    ['danger', 'page', 'an error, and a destructive action'],
    ['danger', 'grouped', 'a destructive button'],
  ])('%s on %s is at least 4.5:1 (%s)', (foreground, background) => {
    expect(contrast(token(foreground), token(background))).toBeGreaterThanOrEqual(4.5)
  })

  it.each([
    ['edge', 'page'],
    ['edge', 'grouped'],
    ['action', 'page'],
    ['action', 'grouped'],
  ])("%s on %s is at least 3:1 (a control's boundary; the focus ring)", (foreground, background) => {
    expect(contrast(token(foreground), token(background))).toBeGreaterThanOrEqual(3)
  })

  it('keeps red off the pressed grey, where it falls below 4.5:1 (§2.3, rule 1)', () => {
    // the reason for the rule, so that a token change which lifts it is noticed; source-rules.test.js refuses the pairing in the code
    expect(contrast(token('danger'), token('fill'))).toBeLessThan(4.5)
  })

  it('treats the separator as decoration only: it is never text and never a control edge', () => {
    expect(contrast(token('separator'), token('page'))).toBeLessThan(3)
  })

  it('sets placeholder text in the secondary text colour at full strength, not the browser default', () => {
    const rule = css.match(/::placeholder\s*\{([^}]*)\}/)
    expect(rule, 'a ::placeholder rule in index.css').not.toBeNull()
    expect(rule[1]).toMatch(/color:\s*var\(--color-text-secondary\)/)
    expect(rule[1]).toMatch(/opacity:\s*1/)
  })

  it('gives the page its text colour on its background, and the focus ring the action colour', () => {
    const body = css.match(/\bbody\s*\{([^}]*)\}/)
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
