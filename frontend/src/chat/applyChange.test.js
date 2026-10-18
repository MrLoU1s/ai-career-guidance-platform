import { describe, expect, it } from 'vitest'

import { applyChange } from './profileChange.js'

const profile = {
  declaredSkills: ['Writing'],
  interests: ['maps'],
  courseHistory: { programme: 'BBIT', courses: ['Databases'] },
  personalConstraints: ['avoid-exam'],
}

describe('applyChange (items A1e, G1)', () => {
  it('adds the skills a card offers and leaves everything else as saved', () => {
    const { changed, request } = applyChange(profile, { action: 'ADD_SKILLS', skills: ['Programming', 'writing'] })
    expect(changed).toBe(true)
    expect(request).toEqual({ ...profile, declaredSkills: ['Writing', 'Programming'] })
  })

  it('adds interests without repeating one the profile has', () => {
    const { changed, request } = applyChange(profile, { action: 'ADD_INTERESTS', interests: ['Maps', 'chess'] })
    expect(changed).toBe(true)
    expect(request.interests).toEqual(['maps', 'chess'])
  })

  it('sets the programme and keeps the courses', () => {
    const { changed, request } = applyChange(profile, { action: 'SET_PROGRAMME', programme: 'BSc Informatics' })
    expect(changed).toBe(true)
    expect(request.courseHistory).toEqual({ programme: 'BSc Informatics', courses: ['Databases'] })
  })

  it('says nothing changed when the programme is already that one', () => {
    expect(applyChange(profile, { action: 'SET_PROGRAMME', programme: 'BBIT' }).changed).toBe(false)
  })

  it('adds route preferences to the ones the profile has', () => {
    const { changed, request } = applyChange(profile, { action: 'SET_ROUTES', constraints: ['avoid-internship', 'avoid-exam'] })
    expect(changed).toBe(true)
    expect(request.personalConstraints).toEqual(['avoid-exam', 'avoid-internship'])
  })

  it('changes nothing for an action it does not know', () => {
    const { changed, request } = applyChange(profile, { action: 'DELETE_PROFILE' })
    expect(changed).toBe(false)
    expect(request).toEqual(profile)
  })
})
