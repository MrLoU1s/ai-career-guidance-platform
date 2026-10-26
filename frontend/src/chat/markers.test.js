import { describe, expect, it } from 'vitest'

import { hideMarkers, splitMarkers } from './markers.js'

const citations = [
  { number: 1, source: 1 },
  { number: 2, source: 2 },
  { number: 4, source: 1 },
  { number: 6, source: 1 },
]

describe('splitMarkers (item T1)', () => {
  it('cuts a text at its checked markers, each run becoming the entry positions it points to', () => {
    expect(splitMarkers('Fact [1]. Another [2][1]. Last [4, 6].', citations)).toEqual([
      'Fact ',
      { sources: [1] },
      '. Another ',
      { sources: [2, 1] },
      '. Last ',
      { sources: [1] },
      '.',
    ])
  })

  it('leaves a run alone when any of its numbers is not one the platform checked', () => {
    expect(splitMarkers('Made up [9]. Mixed [1][9].', citations)).toEqual(['Made up [9]. Mixed [1][9].'])
  })

  it('returns the text whole when there is nothing to link', () => {
    expect(splitMarkers('No markers here.', citations)).toEqual(['No markers here.'])
    expect(splitMarkers('Fact [1].', [])).toEqual(['Fact [1].'])
    expect(splitMarkers('Fact [1].', undefined)).toEqual(['Fact [1].'])
  })

  it('does not read ordinary brackets as markers', () => {
    expect(splitMarkers('A [note] and [year 2026].', citations)).toEqual(['A [note] and [year 2026].'])
  })

  it('cuts at a web marker the platform checked, and leaves one it did not (Decision 92)', () => {
    const web = [{ number: 1, site: 'KUCCPS' }]
    expect(splitMarkers('Weights [W1] and a fact [2]. Made up [W4].', citations, web)).toEqual([
      'Weights ',
      { web: 1 },
      ' and a fact ',
      { sources: [2] },
      '. Made up [W4].',
    ])
    expect(splitMarkers('Only the web [W1].', [], web)).toEqual(['Only the web ', { web: 1 }, '.'])
  })
})

describe('hideMarkers (the streamed preview)', () => {
  it('removes markers and the space they leave before punctuation', () => {
    expect(hideMarkers('Start with contact details [1]. Then the STAR method [2][4], and more [6].')).toBe(
      'Start with contact details. Then the STAR method, and more.',
    )
  })

  it('removes a marker that is still being written', () => {
    expect(hideMarkers('Start with contact details [1')).toBe('Start with contact details ')
    expect(hideMarkers('Start with contact details [1,')).toBe('Start with contact details ')
  })

  it('returns a text without markers exactly as it is', () => {
    expect(hideMarkers('Nothing  to  hide .')).toBe('Nothing  to  hide .')
  })

  it('hides web markers and the closing follow-up list, which arrive as links and buttons', () => {
    expect(hideMarkers('From the web\nWeights change [W1].\n\nFollow-up questions:\n- What next?')).toBe(
      'From the web\nWeights change.',
    )
    expect(hideMarkers('Half a web marker [W')).toBe('Half a web marker ')
  })
})
