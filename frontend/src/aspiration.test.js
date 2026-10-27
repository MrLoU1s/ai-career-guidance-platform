import { describe, expect, it } from 'vitest'

import { ASPIRATION_CONSENT, CLOSE_HEADING, CLOSE_NONE, CLOSE_SUBTITLE } from './aspiration.js'

// Since Decision 95(f) the assistant no longer offers the note on a card (the guided exploration offers facets instead), so the
// sentence lives on the Profile screen only and no longer has a Java twin to match.
describe("the note about what a student enjoys (Decision 73)", () => {
  it('tells the student what the note is for, who sees it, how to change it and what erases it', () => {
    expect(ASPIRATION_CONSENT).toMatch(/stays on your profile/)
    expect(ASPIRATION_CONSENT).toMatch(/only you can see it/)
    expect(ASPIRATION_CONSENT).toMatch(/edit or delete it/)
    expect(ASPIRATION_CONSENT).toMatch(/erased if you delete your account/)
  })

  it('names no score, percentage, match or fit in the second list words (FR-04 non-outputs)', () => {
    for (const words of [CLOSE_HEADING, CLOSE_SUBTITLE, CLOSE_NONE]) {
      expect(words).not.toMatch(/score|percent|%|match|fit|rating/i)
    }
  })
})
