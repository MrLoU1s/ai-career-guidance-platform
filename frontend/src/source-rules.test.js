// Rules about the source itself, checked on every test run rather than by a one-off grep:
// - nothing but src/api.js calls fetch (AGENTS.md section 8; the specification rule R1);
// - no backend address is compiled in, and no third-party host is referenced (same origin; NFR-06);
// - no raw colour class (design-system.md: semantic tokens only; never blue-600);
// - no font other than the two locked families (Decision 18: never Inter).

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
    const offenders = files.filter((file) => /https?:\/\//.test(file.text)).map((file) => file.name)
    expect(offenders).toEqual([])
  })

  it('uses no raw colour class', () => {
    const pattern = new RegExp(`\\b(?:bg|text|border|ring|outline|fill|stroke|divide|from|to|via|shadow|accent)-(?:${PALETTE})-\\d{2,3}\\b`)
    const offenders = files.filter((file) => pattern.test(file.text)).map((file) => file.name)
    expect(offenders).toEqual([])
  })

  it('names no font but Lexend and Source Sans 3', () => {
    const offenders = files.filter((file) => /\bInter\b|googleapis|gstatic/.test(file.text)).map((file) => file.name)
    expect(offenders).toEqual([])
  })
})
