// The CV as it is laid out (FR-13 rules 9 and 26; Decision 137): the same blocks, in the same order and with the same words, as the
// server's CvLayout.blocks makes for the PDF, the Word file and the text coaching reads. The builder's Preview draws these, so ticking an
// entry changes the Preview at once, with no request, and what it shows is what the file will hold. One fixture, src/test/cvAgreement.json,
// is read by this file's test and by the backend's CvFilesTest: a change to the layout on either side fails one of them.

export const CV_SECTIONS = [
  ['Education', 'education'],
  ['Work experience', 'work'],
  ['Projects', 'project'],
  ['Activities', 'activity'],
  ['Certifications', 'certification'],
  ['Skills', 'skill'],
]

export const ON_REQUEST = 'Available on request.'

const oneLine = (value) => (value ?? '').replace(/[\u0000-\u001f\u007f]/g, ' ').replace(/\s+/g, ' ').trim()

/** "Title, Organisation, Location", each part only when the student gave it. */
export function titleLine(entry) {
  return [entry.title, entry.organisation, entry.location].filter(Boolean).join(', ')
}

/** The dates as the student wrote them: "Sept 2023 – Present", or the one they gave. */
export function datesLine(entry) {
  if (entry.start && entry.end) {
    return `${entry.start} – ${entry.end}`
  }
  return entry.start || entry.end || ''
}

/**
 * @param profile the CV's profile statement, or empty
 * @param entries the entries the CV holds, in its order, each with this CV's own lines
 * @param details `{ name, contact: [..], referees: [[..]] }` as the file request carries them, or null for a CV with no name line
 * @returns `[{ style, text }]`
 */
export function cvBlocks(profile, entries, details) {
  const out = []
  if (details) {
    out.push({ style: 'NAME', text: oneLine(details.name) })
    const contact = (details.contact ?? []).map(oneLine).filter(Boolean)
    if (contact.length > 0) {
      out.push({ style: 'CONTACT', text: contact.join(' | ') })
    }
  }
  if (profile && profile.trim() !== '') {
    out.push({ style: 'HEADING', text: 'Profile' })
    for (const paragraph of profile.split(/\n+/)) {
      if (paragraph.trim() !== '') {
        out.push({ style: 'PARAGRAPH', text: oneLine(paragraph) })
      }
    }
  }
  for (const [heading, kind] of CV_SECTIONS) {
    const held = entries.filter((entry) => entry.kind === kind)
    if (held.length === 0) {
      continue
    }
    out.push({ style: 'HEADING', text: heading })
    if (kind === 'skill') {
      out.push({ style: 'PARAGRAPH', text: held.map((entry) => entry.title).join(', ') })
      continue
    }
    for (const entry of held) {
      out.push({ style: 'ENTRY_TITLE', text: titleLine(entry) })
      const dates = datesLine(entry)
      if (dates) {
        out.push({ style: 'ENTRY_DATES', text: dates })
      }
      for (const line of entry.lines ?? []) {
        out.push({ style: 'BULLET', text: line })
      }
      if (entry.link) {
        out.push({ style: 'BULLET', text: entry.link })
      }
    }
  }
  if (details) {
    out.push({ style: 'HEADING', text: 'Referees' })
    const referees = (details.referees ?? []).map((r) => (r ?? []).map(oneLine).filter(Boolean)).filter((r) => r.length > 0)
    if (referees.length === 0) {
      out.push({ style: 'PARAGRAPH', text: ON_REQUEST })
    } else {
      for (const referee of referees) {
        out.push({ style: 'ENTRY_TITLE', text: referee[0] })
        referee.slice(1).forEach((line) => out.push({ style: 'ENTRY_DATES', text: line }))
      }
    }
  }
  return out
}
