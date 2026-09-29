import { readFileSync } from 'node:fs'
import { join } from 'node:path'

import { describe, expect, it } from 'vitest'

import { PROFILE_NOTICE, ROUTE_PREFERENCES } from './routePreferences.js'

const rules = JSON.parse(readFileSync(join(import.meta.dirname, '../../datasets/curation-rules.json'), 'utf8'))
const fromRuleFile = rules.recommender.route_preferences

describe("the route preferences and the Profile notice (Decision 46; Figure 4.15)", () => {
  it("are the rule file's ids and labels, word for word, in its order", () => {
    expect(ROUTE_PREFERENCES).toEqual(fromRuleFile.preferences.map(({ id, label }) => ({ id, label })))
  })

  it("carry the rule file's notice, word for word", () => {
    expect(PROFILE_NOTICE).toBe(fromRuleFile.profile_screen_notice)
  })

  it('are exactly the two preferences Decision 46 defines', () => {
    expect(ROUTE_PREFERENCES.map((preference) => preference.id)).toEqual(['avoid-internship', 'avoid-exam'])
  })
})
