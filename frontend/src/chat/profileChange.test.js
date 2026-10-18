import { describe, expect, it } from 'vitest'

import { withSkills } from './profileChange.js'

const profile = {
  declaredSkills: ['Writing'],
  interests: ['maps'],
  courseHistory: { programme: 'BBIT', courses: ['Databases'] },
  personalConstraints: ['avoid-exam'],
}

describe('withSkills', () => {
  it('adds the offered skill at the end and leaves everything else as saved', () => {
    const { changed, request } = withSkills(profile, ['Programming'])
    expect(changed).toBe(true)
    expect(request).toEqual({
      declaredSkills: ['Writing', 'Programming'],
      interests: ['maps'],
      courseHistory: { programme: 'BBIT', courses: ['Databases'] },
      personalConstraints: ['avoid-exam'],
    })
  })

  it('does not duplicate a skill the profile has, whatever its capitals', () => {
    const { changed, request } = withSkills(profile, ['writing'])
    expect(changed).toBe(false)
    expect(request.declaredSkills).toEqual(['Writing'])
  })

  it('ignores blanks and repeats within the offer', () => {
    const { request } = withSkills(profile, ['Python', 'python', ' ', 7])
    expect(request.declaredSkills).toEqual(['Writing', 'Python'])
  })

  it('reads a profile with no programme as having none', () => {
    const { request } = withSkills({ ...profile, courseHistory: null }, ['Python'])
    expect(request.courseHistory).toEqual({ programme: null, courses: [] })
  })
})
