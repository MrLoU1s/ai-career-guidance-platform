// How a saved job description is named wherever it is listed (Sprint 8C.4, the look pass). A student who gives no title gets the first words
// of the advert as one, cut by the server at a fixed length, often in the middle of a word ("... and pre"). A list shows the advert's first
// sentence instead, or the words that fit with an ellipsis, never a word cut in half. A title the student wrote is short and shown whole.

const MAX = 60

export function jobLabel(title) {
  const text = String(title ?? '')
    .replace(/\s+/g, ' ')
    .trim()
  if (text.length <= MAX) {
    return text
  }
  const sentence = text.match(/^.{12,}?[.!?](?=\s)/)
  if (sentence && sentence[0].length <= MAX) {
    return sentence[0].replace(/[.!?]$/, '')
  }
  const head = text.slice(0, MAX)
  const space = head.lastIndexOf(' ')
  return `${(space > 20 ? head.slice(0, space) : head).replace(/[\s,;:–-]+$/, '')}…`
}
