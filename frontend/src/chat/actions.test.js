import { describe, expect, it } from 'vitest'

import { destinationOf } from './actions.js'

describe('where a next-step button may go (item A2)', () => {
  it('goes to a module of the application by name, never by an address from the server', () => {
    expect(destinationOf({ kind: 'OPEN', target: 'RECOMMENDATIONS', label: 'See my recommendations' })).toEqual({ to: '/careers' })
    expect(destinationOf({ kind: 'OPEN', target: 'PROFILE', label: 'Open my profile' })).toEqual({ to: '/you' })
    expect(destinationOf({ kind: 'OPEN', target: 'https://example.com', label: 'x' })).toBeNull()
    expect(destinationOf({ kind: 'OPEN', target: '__proto__', label: 'x' })).toBeNull()
    expect(destinationOf({ kind: 'OPEN', target: 'toString', label: 'x' })).toBeNull()
  })

  it('carries the career into CV coaching in router state, not in the address', () => {
    expect(destinationOf({ kind: 'OPEN', target: 'CV_REVIEW', label: 'Review my CV for Actuary', careerId: 'C014' })).toEqual({
      to: '/cv',
      state: { careerId: 'C014' },
    })
    expect(destinationOf({ kind: 'OPEN', target: 'CV_REVIEW', label: 'Review my CV' })).toEqual({ to: '/cv' })
  })

  it('carries the career into interview practice the same way, and opens it with none when there is none', () => {
    expect(destinationOf({ kind: 'OPEN', target: 'INTERVIEW', label: 'Practise an interview for Actuary', careerId: 'C014' })).toEqual({
      to: '/interview',
      state: { careerId: 'C014' },
    })
    expect(destinationOf({ kind: 'OPEN', target: 'INTERVIEW', label: 'Practise an interview' })).toEqual({ to: '/interview' })
  })

  // Decision 150: a direction beyond the catalogue is a target too; it travels as its title, as a direction's tiles on Careers send it
  it('carries a direction beyond the catalogue into CV coaching and interview practice as its title', () => {
    expect(destinationOf({ kind: 'OPEN', target: 'CV_REVIEW', label: 'Coach my CV for Data ethics specialist', careerId: null, direction: 'Data ethics specialist' })).toEqual({
      to: '/cv',
      state: { direction: 'Data ethics specialist' },
    })
    expect(destinationOf({ kind: 'OPEN', target: 'INTERVIEW', label: 'Practise an interview for Data ethics specialist', direction: 'Data ethics specialist' })).toEqual({
      to: '/interview',
      state: { direction: 'Data ethics specialist' },
    })
    // a module that takes none takes no direction either
    expect(destinationOf({ kind: 'OPEN', target: 'PROFILE', label: 'Open my profile', direction: 'Data ethics specialist' })).toEqual({ to: '/you' })
  })

  it('never carries a career into a module that takes none', () => {
    expect(destinationOf({ kind: 'OPEN', target: 'PROFILE', label: 'Open my profile', careerId: 'C014' })).toEqual({ to: '/you' })
  })

  it('leaves out a button that has no words or a kind this version does not know', () => {
    expect(destinationOf({ kind: 'OPEN', target: 'PROFILE' })).toBeNull()
    expect(destinationOf({ kind: 'RUN', target: 'PROFILE', label: 'x' })).toBeNull()
    expect(destinationOf(null)).toBeNull()
  })
})
