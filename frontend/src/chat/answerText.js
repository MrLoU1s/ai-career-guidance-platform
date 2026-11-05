// An answer's text read into blocks (Decision 111(b), superseding rule R3 in part): paragraphs, lists, bold and headings are
// recognised in the model's plain text by this code alone and returned as plain data, which the screen draws as ordinary React
// elements. Nothing the model wrote becomes markup: no HTML is parsed or passed on, a link written in the text stays text, and no
// address the model wrote becomes a link. The one line the server itself writes, "From the web" before the first paragraph that
// cites the web (AnswerChecks; v2 plan 6.6), is read as the web band (design-system.md §8.2).

// The web tier's own line, as the server matches it (AnswerChecks.FROM_THE_WEB).
const WEB_LINE = /^[ \t*_#]*from the web[ \t*_:]*$/i
const HEADING = /^\s{0,3}#{1,6}\s+(.+?)\s*#*\s*$/
// A line that is wholly bold and short reads as a heading, as models often write one.
const BOLD_LINE = /^\s*\*\*([^*\n]{1,80}?)\*\*\s*:?\s*$/
const BULLET = /^\s*[-*•]\s+(.*)$/
const NUMBERED = /^\s*(\d{1,3})[.)]\s+(.*)$/

/**
 * The text as blocks, in order: `{ kind: 'paragraph', text }`, `{ kind: 'heading', text }`, `{ kind: 'web' }`,
 * `{ kind: 'list', ordered, start, items: [text] }`. `text` is still plain text, for {@link inline} to read.
 */
export function blocks(content) {
  const out = []
  let paragraph = []
  let list = null

  const closeParagraph = () => {
    if (paragraph.length > 0) {
      out.push({ kind: 'paragraph', text: paragraph.join('\n') })
      paragraph = []
    }
  }
  const closeList = () => {
    if (list !== null) {
      out.push(list)
      list = null
    }
  }

  for (const line of String(content ?? '').split('\n')) {
    if (line.trim() === '') {
      closeParagraph()
      closeList()
      continue
    }
    if (WEB_LINE.test(line)) {
      closeParagraph()
      closeList()
      out.push({ kind: 'web' })
      continue
    }
    const heading = line.match(HEADING) ?? line.match(BOLD_LINE)
    if (heading && paragraph.length === 0) {
      closeList()
      out.push({ kind: 'heading', text: heading[1].replaceAll('**', '').trim() })
      continue
    }
    const bullet = line.match(BULLET)
    const numbered = bullet ? null : line.match(NUMBERED)
    if (bullet || numbered) {
      closeParagraph()
      const ordered = numbered !== null
      if (list === null || list.ordered !== ordered) {
        closeList()
        list = { kind: 'list', ordered, start: ordered ? Number(numbered[1]) : 1, items: [] }
      }
      list.items.push((bullet ? bullet[1] : numbered[2]).trim())
      continue
    }
    if (list !== null && /^\s{2,}\S/.test(line)) {
      // a list item's continuation line, indented under it
      list.items[list.items.length - 1] += ` ${line.trim()}`
      continue
    }
    closeList()
    paragraph.push(line.trim())
  }
  closeParagraph()
  closeList()
  return out
}

/**
 * A block's text cut into `{ text, bold }` runs at `**` pairs. While an answer streams, a pair not yet closed is shown without its
 * stars, so the line does not flash them and then change; a lone `**` left at the end of a stored answer is dropped too.
 */
export function inline(text) {
  const runs = []
  const parts = String(text ?? '').split('**')
  parts.forEach((part, index) => {
    if (part === '') {
      return
    }
    // an odd part sits between a pair; the last odd part with no closing pair is shown as plain text
    const closed = index % 2 === 1 && index < parts.length - 1
    runs.push({ text: part, bold: closed })
  })
  return runs
}
