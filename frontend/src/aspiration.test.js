import { readFileSync } from 'node:fs'
import { join } from 'node:path'

import { describe, expect, it } from 'vitest'

import { ASPIRATION_CONSENT, CLOSE_HEADING, CLOSE_NONE, CLOSE_SUBTITLE } from './aspiration.js'

const PROPOSALS = join(
  import.meta.dirname,
  '../../backend/src/main/java/com/careerguidance/backend/assistant/Proposals.java',
)

/** The Java constant's string pieces, joined: Proposals.ASPIRATION_CONSENT is written as two concatenated literals. */
function javaConsent() {
  const source = readFileSync(PROPOSALS, 'utf8')
  const block = source.match(/ASPIRATION_CONSENT = ([^;]+);/)[1]
  return [...block.matchAll(/"([^"]*)"/g)].map((m) => m[1]).join('')
}

describe("the note about what a student enjoys (Decision 73)", () => {
  it('has the same consent sentence on the Profile screen as on the assistant card', () => {
    expect(ASPIRATION_CONSENT).toBe(javaConsent())
  })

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
