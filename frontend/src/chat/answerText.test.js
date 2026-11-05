import { describe, expect, it } from 'vitest'

import { blocks, inline } from './answerText.js'

// Decision 111(b): lists, bold and headings read from the model's plain text by this code alone, as plain data; nothing becomes markup.

describe('blocks', () => {
  it('reads paragraphs split by blank lines, keeping single line breaks inside one', () => {
    expect(blocks('First line\nsecond line\n\nNext paragraph.')).toEqual([
      { kind: 'paragraph', text: 'First line\nsecond line' },
      { kind: 'paragraph', text: 'Next paragraph.' },
    ])
  })

  it('reads a heading written with hashes, or as a short wholly bold line, as a heading', () => {
    expect(blocks('## What to include\n\n**Next steps**\n\nText.')).toEqual([
      { kind: 'heading', text: 'What to include' },
      { kind: 'heading', text: 'Next steps' },
      { kind: 'paragraph', text: 'Text.' },
    ])
  })

  it('reads bulleted and numbered lists, with the number a list starts from and indented continuation lines', () => {
    expect(blocks('- One\n* Two\n  still two\n\n3. Third\n4) Fourth')).toEqual([
      { kind: 'list', ordered: false, start: 1, items: ['One', 'Two still two'] },
      { kind: 'list', ordered: true, start: 3, items: ['Third', 'Fourth'] },
    ])
  })

  it('reads the server\'s own "From the web" line as the web band, where it stands, and in any of its forms', () => {
    expect(blocks('From the knowledge base [1].\n\nFrom the web\nWeights change [W1].').map((block) => block.kind)).toEqual([
      'paragraph',
      'web',
      'paragraph',
    ])
    expect(blocks('**From the web:**\n\nText.')[0]).toEqual({ kind: 'web' })
  })

  it('leaves HTML, a markdown link and an address as text inside any block: nothing is parsed as markup', () => {
    const hostile = '<script>alert(1)</script> [click](https://evil.example/) https://evil.example/'
    const read = blocks(`## ${hostile}\n\n- ${hostile}\n\n${hostile}`)
    expect(read).toEqual([
      { kind: 'heading', text: hostile },
      { kind: 'list', ordered: false, start: 1, items: [hostile] },
      { kind: 'paragraph', text: hostile },
    ])
  })

  it('reads nothing from nothing', () => {
    expect(blocks('')).toEqual([])
    expect(blocks(null)).toEqual([])
  })
})

describe('inline', () => {
  it('cuts bold runs at pairs of stars', () => {
    expect(inline('A **bold** word and **another**.')).toEqual([
      { text: 'A ', bold: false },
      { text: 'bold', bold: true },
      { text: ' word and ', bold: false },
      { text: 'another', bold: true },
      { text: '.', bold: false },
    ])
  })

  it('shows a pair not yet closed (an answer still streaming) as plain text, without its stars', () => {
    expect(inline('Start with **contact')).toEqual([
      { text: 'Start with ', bold: false },
      { text: 'contact', bold: false },
    ])
  })
})
