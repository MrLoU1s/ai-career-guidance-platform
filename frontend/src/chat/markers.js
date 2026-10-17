// Passage markers in an answer (item T1; Decision 66(f)). The model writes the number of the passage it used in square
// brackets, [4], [4][6] or [4, 6]. The platform has already checked them when it stored the answer, and tells the screen
// where each stored number points: `citations` is a list of { number, source }, `source` being the position, from 1, of the
// passage's document in the numbered "Retrieved from" line. The text keeps the model's own numbers; the screen shows the
// position, as a link to that entry. Everything here works on plain text and returns plain text and numbers: nothing the
// model wrote is ever turned into markup (Decision 53).

const GROUP = '\\[\\s*\\d{1,6}(?:\\s*,\\s*\\d{1,6})*\\s*\\]'
// One run of markers: one or more groups with only spaces between them. The same shape the server reads.
const RUN_SOURCE = `${GROUP}(?:\\s*${GROUP})*`
// A marker still being written at the end of a streamed piece: "[", "[4", "[4,".
const UNFINISHED = /\[[\d,\s]*$/

/**
 * The text cut into pieces: plain strings, and `{ sources }` where a run of markers stood, `sources` being the entry
 * positions its numbers point to, each once, in order. A run with a number the platform did not check is left as the text
 * has it, so nothing is shown as a link that is not one.
 */
export function splitMarkers(text, citations = []) {
  const sourceOf = new Map(citations.map((citation) => [citation.number, citation.source]))
  if (sourceOf.size === 0) {
    return [text]
  }
  const pieces = []
  let copied = 0
  for (const run of text.matchAll(new RegExp(RUN_SOURCE, 'g'))) {
    const numbers = [...run[0].matchAll(/\d+/g)].map((digits) => Number(digits[0]))
    if (!numbers.every((number) => sourceOf.has(number))) {
      continue
    }
    pieces.push(text.slice(copied, run.index), { sources: [...new Set(numbers.map((number) => sourceOf.get(number)))] })
    copied = run.index + run[0].length
  }
  pieces.push(text.slice(copied))
  return pieces.filter((piece) => piece !== '')
}

/**
 * The streamed preview: the answer as it is being written, with the raw markers hidden (a marker that is half written
 * too), because the numbers mean nothing until the stored message arrives with its sources line. The space a marker leaves
 * before a full stop or a comma goes with it.
 */
export function hideMarkers(text) {
  const hidden = text.replace(new RegExp(RUN_SOURCE, 'g'), '').replace(UNFINISHED, '')
  return hidden === text ? text : hidden.replace(/[ \t]+([.,;:!?)])/g, '$1').replace(/[ \t]{2,}/g, ' ')
}
