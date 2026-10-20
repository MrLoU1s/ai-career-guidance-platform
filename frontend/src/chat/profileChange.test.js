import { describe, expect, it } from 'vitest'

import { applyChange, withSkills } from './profileChange.js'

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

describe('the note about what the student enjoys (Decision 73)', () => {
  const NOTE = 'I love wildlife and field study'
  const kept = { ...profile, aspiration: NOTE }

  it('is carried through every other change, so adding a skill cannot erase it', () => {
    expect(withSkills(kept, ['Programming']).request.aspiration).toBe(NOTE)
    expect(applyChange(kept, { action: 'ADD_INTERESTS', interests: ['wildlife'] }).request.aspiration).toBe(NOTE)
    expect(applyChange(kept, { action: 'SET_ROUTES', constraints: ['avoid-exam'] }).request.aspiration).toBe(NOTE)
  })

  it('is left out of a request when the profile has none, as the server then keeps its own', () => {
    expect('aspiration' in withSkills(profile, ['Programming']).request).toBe(false)
    expect('aspiration' in withSkills({ ...profile, aspiration: null }, ['Programming']).request).toBe(false)
  })

  it('is set by a SET_ASPIRATION card and changes nothing else', () => {
    const { changed, request } = applyChange(profile, { action: 'SET_ASPIRATION', aspiration: NOTE })
    expect(changed).toBe(true)
    expect(request).toEqual({ ...profile, aspiration: NOTE })
  })

  it('is replaced by a different offered note and left alone when it is already the same', () => {
    expect(applyChange(kept, { action: 'SET_ASPIRATION', aspiration: 'Drawing' }).request.aspiration).toBe('Drawing')
    expect(applyChange(kept, { action: 'SET_ASPIRATION', aspiration: ` ${NOTE.toUpperCase()} ` }).changed).toBe(false)
  })

  it('ignores a card with no text', () => {
    expect(applyChange(profile, { action: 'SET_ASPIRATION', aspiration: '  ' }).changed).toBe(false)
    expect(applyChange(profile, { action: 'SET_ASPIRATION' }).changed).toBe(false)
  })
})
