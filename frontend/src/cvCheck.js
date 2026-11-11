// The CV builder's Check (FR-13 rule 23; Decision 137; sprint-8e-specification.md): three lists made by rule from the CV as it stands on
// the screen, so they change as the student ticks. No model call, and NO score: nothing here returns a number out of a total, a
// percentage, a grade or a word such as "strong" (FR-04's rule, held for the CV too). Each item is `{ ok, title, detail }`, drawn with a
// tick or an "i", and the advert's words are a list of `{ word, present }`.

import { cvBlocks } from './cvBlocks.js'

/** About how many words fill one printed page of the layout (12 pt Times, one column). */
export const WORDS_A_PAGE = 450

const wordCount = (text) => text.split(/\s+/).filter(Boolean).length

/** Every word the CV will print, as one lower-case text. */
export function cvText(profile, entries) {
  return cvBlocks(profile, entries, null)
    .map((block) => block.text)
    .join('\n')
    .toLowerCase()
}

/** Whether `word` stands in `text` as whole words; both compared without case. */
export function holdsWord(text, word) {
  const needle = word.toLowerCase()
  let from = 0
  for (;;) {
    const at = text.indexOf(needle, from)
    if (at < 0) {
      return false
    }
    const before = at === 0 || !/[\p{L}\p{N}]/u.test(text[at - 1])
    const end = at + needle.length
    const after = end === text.length || !/[\p{L}\p{N}]/u.test(text[end])
    if (before && after) {
      return true
    }
    from = at + 1
  }
}

/**
 * @param profile the profile statement
 * @param entries the entries the CV holds, with this CV's lines
 * @param details the contact details kept in this browser (`{ name, phone, email }`)
 * @returns `{ machine: [...], reader: [...] }`
 */
export function checkLists(profile, entries, details) {
  const words = wordCount(cvText(profile, entries))
  const evidence = entries.filter((entry) => entry.kind === 'project' || entry.kind === 'work')
  const noNumber = evidence.filter((entry) => !(entry.lines ?? []).some((line) => /\d/.test(line)))
  const work = entries.some((entry) => entry.kind === 'work')
  const contact = Boolean(details?.name?.trim()) && Boolean(details?.phone?.trim()) && Boolean(details?.email?.trim())
  const length =
    words === 0
      ? { ok: false, title: 'Length', detail: 'Nothing is ticked yet, so the CV is empty.' }
      : words <= WORDS_A_PAGE
        ? { ok: true, title: 'Length', detail: 'About one page, which suits a first job.' }
        : words <= 2 * WORDS_A_PAGE
          ? { ok: true, title: 'Length', detail: 'About two pages. One page is usual for a first job; two is the most.' }
          : { ok: false, title: 'Length', detail: 'Longer than two pages. Leave out the entries that matter least for this job.' }
  return {
    machine: [
      { ok: true, title: 'One column, standard headings', detail: 'No tables, text boxes, icons or images.' },
      contact
        ? { ok: true, title: 'Contact details', detail: 'Your name, phone and email are filled.' }
        : { ok: false, title: 'Contact details', detail: 'Add your name, a phone number and an email under Contents.' },
      length,
    ],
    reader: [
      profile?.trim()
        ? { ok: true, title: 'Profile statement', detail: 'Written in your own words.' }
        : { ok: false, title: 'Profile statement', detail: 'Optional, and it helps a reader place you.' },
      evidence.length === 0
        ? { ok: false, title: 'Results with a number', detail: 'No project or work entry is ticked yet.' }
        : noNumber.length === 0
          ? { ok: true, title: 'Results with a number', detail: 'Every project and work entry you ticked states something with a number.' }
          : { ok: false, title: 'Results with a number', detail: `No number yet in: ${noNumber.map((entry) => entry.title).join(', ')}.` },
      work
        ? { ok: true, title: 'Work experience', detail: 'At least one work entry is ticked.' }
        : { ok: false, title: 'Work experience', detail: 'None ticked, so your projects carry the evidence. An attachment would go first.' },
    ],
  }
}

/** The advert's words, each marked as appearing in this CV or not. A list, never a count. */
export function advertList(words, profile, entries) {
  const text = cvText(profile, entries)
  return (words ?? []).map((word) => ({ word, present: holdsWord(text, word) }))
}
