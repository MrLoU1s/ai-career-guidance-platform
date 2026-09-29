import { readFileSync } from 'node:fs'
import { join } from 'node:path'

import { describe, expect, it } from 'vitest'

import { PROFILE_LIMITS } from './profileLimits.js'

const JAVA = join(
  import.meta.dirname,
  '../../backend/src/main/java/com/careerguidance/backend/profile/ProfileLimits.java',
)

/** Every literal cap in ProfileLimits.java, by its camel-cased name: MAX_SKILL_LENGTH becomes maxSkillLength. */
function javaCaps() {
  const caps = {}
  for (const [, name, value] of readFileSync(JAVA, 'utf8').matchAll(/public static final int (MAX_[A-Z_]+) = (\d+);/g)) {
    const camel = name.toLowerCase().replace(/_([a-z])/g, (_, letter) => letter.toUpperCase())
    caps[camel] = Number(value)
  }
  return caps
}

describe("the Profile screen's caps (FR-02; Decision 53, D11)", () => {
  it('equal the API caps in ProfileLimits.java, exactly', () => {
    expect(PROFILE_LIMITS).toEqual(javaCaps())
  })

  it('include no cap for personal constraints, which are ticked ids and not text', () => {
    expect(Object.keys(javaCaps()).some((name) => /constraint/i.test(name))).toBe(false)
  })
})
