// Passage markers in an answer (item T1; Decision 66(f)). The model writes the number of the passage it used in square
// brackets, [4], [4][6] or [4, 6], and since Decision 92 a web page as [W2]. The platform has already checked them when it stored
// the answer, and tells the screen where each stored number points: `citations` is a list of { number, source }, `source` being
// the position, from 1, of the passage's document in the numbered "Retrieved from" line; `webSources` lists the web pages cited,
// each under its number. The text keeps the model's own numbers; the screen shows the position for a passage and W and the number
// for a web page, each as a link to its entry. Everything here works on plain text and returns plain text and numbers: nothing the
// model wrote is ever turned into markup (Decision 53).

const GROUP = '\\[\\s*\\d{1,6}(?:\\s*,\\s*\\d{1,6})*\\s*\\]'
// One run of markers: one or more groups with only spaces between them. The same shape the server reads.
const RUN_SOURCE = `${GROUP}(?:\\s*${GROUP})*`
const WEB_SOURCE = '\\[\\s*W\\s*\\d{1,4}\\s*\\]'
// Either kind, for finding the pieces of a paragraph in order.
const ANY_RUN = new RegExp(`${RUN_SOURCE}|${WEB_SOURCE}`, 'gi')
// A marker still being written at the end of a streamed piece: "[", "[4", "[4,", "[W", "[W1".
const UNFINISHED = /\[[\dW,\s]*$/i
// The closing list of follow-up questions, which the server turns into buttons; while an answer streams it is hidden.
const FOLLOW_UPS = /^[ \t*_#]*follow[- ]?up questions?[ \t*_]*:/im

/**
 * The text cut into pieces: plain strings, `{ sources }` where a run of passage markers stood (`sources` being the entry positions
 * its numbers point to, each once, in order), and `{ web }` where a web marker stood (`web` being its number). A marker the platform
 * did not check is left as the text has it, so nothing is shown as a link that is not one.
 */
export function splitMarkers(text, citations = [], webSources = []) {
  const sourceOf = new Map(citations.map((citation) => [citation.number, citation.source]))
  const webNumbers = new Set(webSources.map((source) => source.number))
  if (sourceOf.size === 0 && webNumbers.size === 0) {
    return [text]
  }
  const pieces = []
  let copied = 0
  for (const run of text.matchAll(ANY_RUN)) {
    const web = /^\[\s*W/i.test(run[0])
    if (web) {
      const number = Number(run[0].match(/\d+/)[0])
      if (!webNumbers.has(number)) {
        continue
      }
      pieces.push(text.slice(copied, run.index), { web: number })
    } else {
      const numbers = [...run[0].matchAll(/\d+/g)].map((digits) => Number(digits[0]))
      if (!numbers.every((number) => sourceOf.has(number))) {
        continue
      }
      pieces.push(text.slice(copied, run.index), { sources: [...new Set(numbers.map((number) => sourceOf.get(number)))] })
    }
    copied = run.index + run[0].length
  }
  pieces.push(text.slice(copied))
  return pieces.filter((piece) => piece !== '')
}

/**
 * The streamed preview: the answer as it is being written, with the raw markers hidden (a marker that is half written too),
 * because the numbers mean nothing until the stored message arrives with its sources; and without the closing list of follow-up
 * questions, which arrive as buttons. The space a marker leaves before a full stop or a comma goes with it.
 */
export function hideMarkers(text) {
  const followUps = text.search(FOLLOW_UPS)
  const answer = followUps < 0 ? text : text.slice(0, followUps).trimEnd()
  const hidden = answer.replace(ANY_RUN, '').replace(UNFINISHED, '')
  return hidden === text ? text : hidden.replace(/[ \t]+([.,;:!?)])/g, '$1').replace(/[ \t]{2,}/g, ' ')
}
