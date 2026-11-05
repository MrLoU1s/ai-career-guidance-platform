// Rules about the source itself, checked on every test run rather than by a one-off grep:
// - nothing but src/api.js calls fetch (AGENTS.md section 8; the specification rule R1);
// - no backend address is compiled in, and no third-party host is referenced (same origin; NFR-06);
// - no raw colour class (design-system.md: semantic tokens only; never blue-600);
// - no font but the contract's (Decision 115: the system font, else Inter) and, until 8C.4's tokens layer, Lexend and Source Sans 3;
// - nothing from the contract's banned list that a search can find (design-system.md §10).

import { readdirSync, readFileSync, statSync } from 'node:fs'
import { join, relative } from 'node:path'
import { describe, expect, it } from 'vitest'

const SRC = join(import.meta.dirname)

function sourceFiles(dir = SRC) {
  return readdirSync(dir).flatMap((name) => {
    const path = join(dir, name)
    if (statSync(path).isDirectory()) {
      return sourceFiles(path)
    }
    return /\.(jsx?|css)$/.test(name) && !/\.test\.jsx?$/.test(name) ? [path] : []
  })
}

const files = sourceFiles().map((path) => ({
  name: relative(SRC, path).replaceAll('\\', '/'),
  text: readFileSync(path, 'utf8'),
}))

const PALETTE =
  'slate|gray|zinc|neutral|stone|red|orange|amber|yellow|lime|green|emerald|teal|cyan|sky|blue|indigo|violet|purple|fuchsia|pink|rose'

describe('source rules', () => {
  it('finds the source files', () => {
    expect(files.map((file) => file.name)).toContain('api.js')
  })

  it('calls fetch only from src/api.js', () => {
    const callers = files.filter((file) => /\bfetch\s*\(/.test(file.text)).map((file) => file.name)
    expect(callers).toEqual(['api.js'])
  })

  it('compiles in no absolute URL: no backend address, no font or script host', () => {
    // preview/ is the development-only preview of Sprint 8C.3 (App.jsx, behind import.meta.env.DEV): never in a production build, and
    // its web sources carry the addresses the search returned, as a stored answer does
    const offenders = files
      .filter((file) => !file.name.startsWith('preview/') && /https?:\/\//.test(file.text))
      .map((file) => file.name)
    expect(offenders).toEqual([])
  })

  it('uses no raw colour class', () => {
    const pattern = new RegExp(`\\b(?:bg|text|border|ring|outline|fill|stroke|divide|from|to|via|shadow|accent)-(?:${PALETTE})-\\d{2,3}\\b`)
    const offenders = files.filter((file) => pattern.test(file.text)).map((file) => file.name)
    expect(offenders).toEqual([])
  })

  it("names no font but the contract's (the system font, else Inter) and the two it replaces, and calls no font host", () => {
    // Inter is named only where the contract puts it: the font stack in index.css and its self-hosted package in main.jsx
    const allowed = (text) => text.replaceAll('"Inter Variable"', '').replaceAll('@fontsource-variable/inter', '')
    const offenders = files.filter((file) => /\bInter\b|googleapis|gstatic/.test(allowed(file.text))).map((file) => file.name)
    expect(offenders).toEqual([])
  })

  it.each([
    ['HTML from the model', /dangerouslySetInnerHTML/],
    ['transition-all', /\btransition-all\b/],
    ['a scale on hover', /hover:scale-/],
    ['blur or a translucent bar', /\bbackdrop-blur|\bbackdrop-filter/],
    ['a gradient', /\bbg-(?:linear|radial|conic)-|\bbg-gradient-/],
    ['a sparkle icon', /\bSparkles?\b/],
  ])('uses nothing from the banned list: %s', (_name, pattern) => {
    expect(files.filter((file) => pattern.test(file.text)).map((file) => file.name)).toEqual([])
  })
})
