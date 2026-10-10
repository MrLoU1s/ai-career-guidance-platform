import { readFileSync } from 'node:fs'
import { join } from 'node:path'

import { describe, expect, it } from 'vitest'

import * as text from './cvReviewText.js'

// FR-05 forbids showing a score, grade, percentage, rating, fit label, suitability or hiring-chance claim, and a rewrite
// (specification Part 6, "Copy constraint"). The screen's own words must not suggest one: this reads every string the
// screen adds, and the screen's source, so a new line of copy that does is caught here and not by a reader.
const FORBIDDEN = /score|scored|rating|\brated\b|percent|%|\bmatch|\bfit\b|\bATS\b|applicant tracking|chance|hired|hireable|employable|verdict|suitab/i

describe('the words the CV Review screen adds (FR-05 Not output)', () => {
  const strings = Object.values(text).filter((value) => typeof value === 'string')

  it('finds its strings', () => {
    expect(strings.length).toBeGreaterThan(15)
  })

  it.each(strings)('names no score, rating, label or chance: %s', (value) => {
    expect(value).not.toMatch(FORBIDDEN)
  })

  it('names none in the sentences it builds around the server\'s text either', () => {
    const built = [
      text.requiredSkillsHeading('Software Engineer'),
      text.skillShown('Programming', 'Built a web app'),
      text.skillNotShown('Critical Thinking'),
      text.suggestionText({ section: 'Layout', quote: '', change: 'Use one font.' }),
      text.suggestionText({ section: 'Work experience', quote: 'Helped out', change: 'Say what came of it.' }),
      text.reviewHeading(text.formatWhen('2026-10-10T09:41:00Z')),
      text.targetCareerLine({ careerId: 'C001', title: 'Accountant' }),
      text.targetCareerLine(null),
    ]
    for (const sentence of built) {
      expect(sentence).not.toMatch(FORBIDDEN)
    }
  })

  it('writes the worded panels as the specification gives them', () => {
    expect(text.PANELS.map((panel) => panel.title)).toEqual(['Content', 'Structure', 'Presentation'])
    expect(text.suggestionText({ section: 'Work experience', quote: 'Helped out', change: 'Say what came of it.' })).toBe(
      'Work experience: the line "Helped out". Say what came of it.',
    )
    expect(text.suggestionText({ section: 'Layout', quote: '', change: 'Use one font.' })).toBe('Layout: Use one font.')
    expect(text.skillShown('Programming', 'Built a web app')).toBe('Programming: shown, in the line "Built a web app"')
    expect(text.skillNotShown('Critical Thinking')).toBe('Critical Thinking: not clearly shown in the CV')
    expect(text.requiredSkillsHeading('Software Engineer')).toBe('Required skills for Software Engineer')
  })

  it('gives the date and time as "10 Oct 2026, 09:41" would read in the reader\'s own time zone', () => {
    expect(text.formatWhen('2026-10-10T09:41:00Z')).toMatch(/^\d{1,2} \w{3} 2026, \d{2}:\d{2}$/)
  })

  it('shows a size a student can read', () => {
    expect(text.formatSize(1)).toBe('1 KB')
    expect(text.formatSize(812 * 1024)).toBe('812 KB')
    expect(text.formatSize(1.2 * 1024 * 1024)).toBe('1.2 MB')
  })
})

describe('the size check agrees with the server (Decision 58, R1)', () => {
  const BACKEND = join(import.meta.dirname, '../../backend/src/main')

  it('uses the server\'s own refusal wording for a file larger than 5 MB, word for word', () => {
    const java = readFileSync(join(BACKEND, 'java/com/careerguidance/backend/cvreview/CvUnreadableException.java'), 'utf8')
    const declaration = java.match(/TOO_LARGE\(\s*HttpStatus\.[A-Z_]+,\s*((?:"(?:[^"\\]|\\.)*"\s*\+?\s*)+)\)/)
    expect(declaration).not.toBeNull()
    const message = [...declaration[1].matchAll(/"((?:[^"\\]|\\.)*)"/g)].map((piece) => piece[1]).join('')
    expect(text.TOO_LARGE).toBe(message)
  })

  it('uses the server\'s own limit: cv-review.max-bytes is 5 MB, and Spring reads MB as 1024 * 1024 bytes', () => {
    const yml = readFileSync(join(BACKEND, 'resources/application.yml'), 'utf8')
    const section = yml.split(/^ {2}cv-review:\s*$/m)[1]
    expect(section).toBeDefined()
    const limit = section.match(/^ {4}max-bytes:\s*(\d+)MB\s*$/m)
    expect(limit).not.toBeNull()
    expect(text.MAX_FILE_BYTES).toBe(Number(limit[1]) * 1024 * 1024)
  })

  it('says 5 MB and 4 pages in the help text, as the server enforces', () => {
    const yml = readFileSync(join(BACKEND, 'resources/application.yml'), 'utf8')
    const section = yml.split(/^ {2}cv-review:\s*$/m)[1]
    expect(section.match(/^ {4}max-pages:\s*(\d+)\s*$/m)[1]).toBe('4')
    expect(text.FILE_HELP).toContain('up to 5 MB and 4 pages')
  })
})

describe('the screen\'s source (specification Part 6, "Copy constraint")', () => {
  const SRC = import.meta.dirname
  const FILES = [
    'pages/CvReview.jsx',
    'components/CvReviewResult.jsx',
    'cvReviewText.js',
    'review/ReviewContext.jsx',
    'review/timing.js',
  ]

  /** The code and strings of a file, without its comments: what a student could ever see or a reader would run. */
  function code(path) {
    return readFileSync(join(SRC, path), 'utf8')
      .replace(/\/\*[\s\S]*?\*\//g, '')
      .replace(/^\s*\/\/.*$/gm, '')
  }

  it.each(FILES)('%s carries no score, rating, percentage, fit label, ATS or chance wording', (path) => {
    expect(code(path)).not.toMatch(FORBIDDEN)
  })

  it('reads files that exist and are not empty', () => {
    for (const path of FILES) {
      expect(code(path).length).toBeGreaterThan(20)
    }
  })

  it('compiles in no file name field, form, or multipart: the file goes as bytes, and is never named', () => {
    for (const path of ['pages/CvReview.jsx', 'review/ReviewContext.jsx']) {
      expect(code(path)).not.toMatch(/FormData|multipart|localStorage|sessionStorage|URL\.createObjectURL|FileReader/)
    }
  })
})
