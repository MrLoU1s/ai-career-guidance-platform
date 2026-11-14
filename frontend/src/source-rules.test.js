// Rules about the source itself, checked on every test run rather than by a one-off grep:
// - nothing but src/api.js calls fetch (AGENTS.md section 8; the specification rule R1);
// - no backend address is compiled in, and no third-party host is referenced (same origin; NFR-06);
// - every design value is one of the contract's tokens (design-system.md, hard constraint 1; since 8C.4's tokens layer): no raw colour
//   class or colour value, no font but the contract's, no type size, weight, radius, shadow, width, easing or duration outside its scale,
//   no spacing outside its seven steps, the old tokens gone;
// - nothing from the contract's banned list that a search can find (design-system.md §10).

import { readdirSync, readFileSync, statSync } from 'node:fs'
import { join, relative } from 'node:path'
import { describe, expect, it } from 'vitest'

const SRC = join(import.meta.dirname)

function sourceFiles(dir = SRC) {
  return readdirSync(dir).flatMap((name) => {
    const path = join(dir, name)
    if (statSync(path).isDirectory()) {
      return name === 'node_modules' ? [] : sourceFiles(path)
    }
    return /\.(jsx?|css)$/.test(name) && !/\.test\.jsx?$/.test(name) ? [path] : []
  })
}

// every file with its comments taken out, so a rule is not tripped by the words of a comment ("no shadow", "Lexend left")
const uncomment = (text) => text.replace(/\/\*[\s\S]*?\*\/|(?<![:'"`\\])\/\/.*$/gm, '')
const files = sourceFiles().map((path) => ({
  name: relative(SRC, path).replaceAll('\\', '/'),
  text: uncomment(readFileSync(path, 'utf8')),
}))
const scripts = files.filter((file) => !file.name.endsWith('.css'))

const PALETTE =
  'slate|gray|zinc|neutral|stone|red|orange|amber|yellow|lime|green|emerald|teal|cyan|sky|blue|indigo|violet|purple|fuchsia|pink|rose'

// a utility, with any variants in front of it (hover:, lg:, in-[…]:), standing alone as a word of a class string
const utility = (body) => new RegExp(`(?<![\\w-])(?:[\\w[\\].=-]+:)*${body}(?![\\w-])`)

/** Each offending file with the first match in it, so a failure names what to change. */
function offenders(list, pattern) {
  return list.flatMap((file) => {
    const match = file.text.match(pattern)
    return match ? [`${file.name}: ${match[0]}`] : []
  })
}

describe('source rules', () => {
  // Decision 147 (design-system.md §30) let the bars be glass on the functional layer, so the old ban on blur stands only where it still
  // protects content: no Tailwind blur utility anywhere, and the one `backdrop-filter` is the `.glass` material of index.css (and the
  // feature test of appearance.js), never a component's own.
  it('blurs nothing but the glass of index.css: no blur utility, and no backdrop-filter outside index.css and appearance.js', () => {
    expect(files.filter((file) => /\bbackdrop-blur/.test(file.text)).map((file) => file.name)).toEqual([])
    const filters = files.filter((file) => /\bbackdrop-filter/.test(file.text)).map((file) => file.name)
    expect(filters.sort()).toEqual(['appearance.js', 'index.css'])
  })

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
    const found = files
      .filter((file) => !file.name.startsWith('preview/') && /https?:\/\//.test(file.text))
      .map((file) => file.name)
    expect(found).toEqual([])
  })

  it('uses no raw colour class and no colour value outside the tokens in index.css', () => {
    const palette = new RegExp(`\\b(?:bg|text|border|ring|outline|fill|stroke|divide|from|to|via|shadow|accent)-(?:${PALETTE})-\\d{2,3}\\b`)
    expect(offenders(files, palette)).toEqual([])
    expect(offenders(scripts, /(?<![\w/&])#[0-9a-fA-F]{3,8}\b|\brgba?\(|\bhsla?\(/)).toEqual([])
  })

  it('draws a deletion in clay and never fills one with the red of an error (Decision 131: red is for errors only)', () => {
    expect(offenders(scripts, /active:bg-danger(?!-pressed)|(?<![\w-])bg-danger(?![\w-])/)).toEqual([])
    expect(offenders(scripts, /destructive.*text-danger|text-danger.*destructive/)).toEqual([])
  })

  it('names none of the tokens the contract replaced (Decision 18: teal, amber, tint, ink and the rest)', () => {
    const old = utility('(?:bg|text|border|ring|outline|divide|accent|fill|stroke|from|to|via|placeholder)-(?:primary|secondary|accent|on-accent|tint|ink|surface|muted-bg|muted-ink|border-tint|destructive)')
    expect(offenders(scripts, old)).toEqual([])
    expect(offenders(files, /--color-(?:primary|secondary|accent|on-accent|tint|ink|surface|muted-bg|muted-ink|border-tint|destructive)\b/)).toEqual([])
    expect(offenders(files, /\bshadow-soft\b|\bfont-(?:heading|body)\b|data-design=/)).toEqual([])
  })

  it("names no font but the contract's (the system font, else Inter; two document faces), and calls no font host", () => {
    // Inter is named only where the contract puts it: the font stack in index.css and its self-hosted package in main.jsx
    const allowed = (text) =>
      text.replaceAll('"Inter Variable"', '').replaceAll('@fontsource-variable/inter', '').replaceAll("label: 'Inter'", '').replaceAll("note: 'Neutral and compact'", '')
    expect(files.filter((file) => /\bInter\b|googleapis|gstatic/.test(allowed(file.text))).map((file) => file.name)).toEqual([])
    expect(offenders(files, /Lexend|Source Sans|source-sans|@fontsource\/(?!variable)/i)).toEqual([])
    // a face is chosen by token only: no inline font-family and no arbitrary font class
    expect(offenders(scripts, /\bfontFamily\b|(?<![\w-])font-\[/)).toEqual([])
  })

  it.each([
    ['a type size outside Apple\'s text styles', utility('text-(?:xs|sm|base|lg|\\d?xl)')],
    ['a light, thin, medium or black weight', utility('font-(?:thin|extralight|light|medium|extrabold|black)')],
    ['a radius outside control, card and full', utility('rounded(?:-(?:[tblrse]|tl|tr|bl|br|ss|se|es|ee))?(?:-(?:none|xs|sm|md|lg|xl|2xl|3xl|4xl))?')],
    ['a shadow but the float shadow', utility('shadow(?:-(?:2xs|xs|sm|md|lg|xl|2xl|inner|\\[[^\\]]*\\]))?')],
    ['a width outside reading, content and wide', utility('(?:max-w|min-w|w)-(?:3xs|2xs|xs|sm|md|lg|xl|[2-7]xl|prose)')],
    ['an easing but standard and exit', utility('ease-(?:in|out|in-out|linear)')],
    ['a duration in milliseconds (the two tokens, or 0 for a press)', utility('duration-(?!0(?![\\w-]))\\d+')],
    ['a transition of every property', utility('transition')],
    ['capitals or tracking set by hand', utility('(?:uppercase|lowercase|capitalize|tracking-[\\w[\\].-]+|leading-[\\w[\\].-]+)')],
    ['a screen height in vh (min-h-dvh, T-19)', /(?<![\w-])(?:[\w[\].=-]+:)*(?:min-h|h|max-h)-screen(?![\w-])|\b\d+vh\b/],
  ])('uses only the contract\'s tokens: no %s', (_name, pattern) => {
    expect(offenders(scripts, pattern)).toEqual([])
  })

  it('spaces only by the seven steps of 4, 8, 12, 16, 24, 32 and 48 px (design-system.md §4.1)', () => {
    const steps = /(?<![\w-])(?:[\w[\].=-]+:)*-?(?:p[xytblrse]?|m[xytblrse]?|gap(?:-[xy])?|space-[xy]|inset(?:-[xy])?|top|bottom|left|right|start|end|scroll-[mp][xytblrse]?)-(\d+(?:\.\d+)?|px|\[[^\]]*\])(?![\w-])/g
    const allowed = new Set(['0', '1', '2', '3', '4', '6', '8', '12'])
    const found = scripts.flatMap((file) =>
      [...file.text.matchAll(steps)]
        // a safe-area inset is the device's own value, not a step (design-system.md §5)
        .filter(([, value]) => !allowed.has(value) && !/^\[env\(safe-area-inset-[a-z]+\)\]$/.test(value))
        .map(([match]) => `${file.name}: ${match}`),
    )
    expect(found).toEqual([])
  })

  it('never sets red or a control edge on the pressed grey (design-system.md §2.3, rule 1: 4.4:1 and 3.0:1 there)', () => {
    const strings = scripts.flatMap((file) =>
      [...file.text.matchAll(/(['"`])((?:(?!\1)[^\\\n]|\\.)*)\1/g)].map(([, , body]) => ({ name: file.name, body })),
    )
    const found = strings
      .filter(({ body }) => /(?<![\w-])(?:[\w-]+:)*(?:text|border)-(?:danger|edge)(?![\w-])/.test(body))
      .filter(({ body }) => /(?<![\w-])(?:[\w-]+:)*bg-fill(?![\w-])/.test(body))
      .map(({ name, body }) => `${name}: ${body}`)
    expect(found).toEqual([])
  })

  // the wording table of Sprint 8C.4's last layer (design-system.md §9, §22): one name for a thing, no name from inside the system. The
  // consent statement's own sentences are the version's text and keep the words they were agreed in.
  it.each([
    ['"Declared skills"', /Declared skills/],
    ['"Personal constraints"', /Personal constraints/],
    ['"Route preferences" as a name on a screen', /Route preferences/],
    ['"Add to my CV" for what adds to the record', /'Add to my CV'/],
    ['"Conversation of" as a conversation title', /`Conversation of/],
    ['the validator’s "must not be blank"', /must not be blank/],
    ['capitals set in CSS for a heading', /buppercaseb/],
    ['"From your answers to"', /From your answers to/],
  ])('keeps the words wording removed out of the screens: %s', (_name, pattern) => {
    expect(scripts.filter((file) => pattern.test(file.text)).map((file) => file.name)).toEqual([])
  })

  it.each([
    ['HTML from the model', /dangerouslySetInnerHTML/],
    ['transition-all', /\btransition-all\b/],
    ['a scale on hover', /hover:scale-/],
    ['a gradient', /\bbg-(?:linear|radial|conic)-|\bbg-gradient-/],
    ['dots as the only sign of thinking', /\banimate-(?:pulse|bounce|ping)\b/],
  ])('uses nothing from the banned list: %s', (_name, pattern) => {
    expect(files.filter((file) => pattern.test(file.text)).map((file) => file.name)).toEqual([])
  })

  // Decision 148 narrows the ban on sparkles to one use: the single `Sparkle` (never `Sparkles`) that marks "Why this might suit you" on
  // Careers, the text the model writes for the student, in the detail's one file. A sparkle anywhere else is still decoration.
  it('draws a sparkle only on "Why this might suit you", in the career detail', () => {
    expect(files.filter((file) => /\bSparkles?\b/.test(file.text)).map((file) => file.name)).toEqual(['components/careers/CareerDetail.jsx'])
    expect(files.find((file) => file.name === 'components/careers/CareerDetail.jsx').text).not.toMatch(/\bSparkles\b/)
  })
})
