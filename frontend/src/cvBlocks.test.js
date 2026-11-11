import { describe, expect, it } from 'vitest'

import { cvBlocks } from './cvBlocks.js'
import fixture from './test/cvAgreement.json'

// FR-13 rule 26 (Decision 137): the Preview, the downloaded file and the text coaching reads agree. This half holds the Preview to the
// fixture; the backend's CvFilesTest holds CvLayout, the PDF and the Word file to the same fixture.
describe('the CV as the Preview lays it out', () => {
  it('makes the blocks the server makes for the same CV', () => {
    expect(cvBlocks(fixture.profile, fixture.entries, fixture.details)).toEqual(fixture.blocks)
  })

  it('lays out a CV with no details with no name, contact line or referees', () => {
    const blocks = cvBlocks(fixture.profile, fixture.entries, null)
    expect(blocks.some((block) => block.style === 'NAME' || block.style === 'CONTACT')).toBe(false)
    expect(blocks.some((block) => block.text === 'Referees')).toBe(false)
  })

  it('says referees are available on request when none is named, and leaves an empty heading off', () => {
    const blocks = cvBlocks('', [], { name: 'Amina Otieno', contact: [], referees: [] })
    expect(blocks.map((block) => block.text)).toEqual(['Amina Otieno', 'Referees', 'Available on request.'])
  })
})
