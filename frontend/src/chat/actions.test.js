import { describe, expect, it } from 'vitest'

import { destinationOf } from './actions.js'

describe('where a next-step button may go (item A2)', () => {
  it('goes to a module of the application by name, never by an address from the server', () => {
    expect(destinationOf({ kind: 'OPEN', target: 'RECOMMENDATIONS', label: 'See my recommendations' })).toEqual({ to: '/recommendations' })
    expect(destinationOf({ kind: 'OPEN', target: 'PROFILE', label: 'Open my profile' })).toEqual({ to: '/profile' })
    expect(destinationOf({ kind: 'OPEN', target: 'https://example.com', label: 'x' })).toBeNull()
    expect(destinationOf({ kind: 'OPEN', target: '__proto__', label: 'x' })).toBeNull()
    expect(destinationOf({ kind: 'OPEN', target: 'toString', label: 'x' })).toBeNull()
  })

  it('carries the career into CV coaching in router state, not in the address', () => {
    expect(destinationOf({ kind: 'OPEN', target: 'CV_REVIEW', label: 'Review my CV for Actuary', careerId: 'C014' })).toEqual({
      to: '/cv-coaching',
      state: { careerId: 'C014' },
    })
    expect(destinationOf({ kind: 'OPEN', target: 'CV_REVIEW', label: 'Review my CV' })).toEqual({ to: '/cv-coaching' })
  })

  it('carries the career into interview practice the same way, and opens it with none when there is none', () => {
    expect(destinationOf({ kind: 'OPEN', target: 'INTERVIEW', label: 'Practise an interview for Actuary', careerId: 'C014' })).toEqual({
      to: '/interview',
      state: { careerId: 'C014' },
    })
    expect(destinationOf({ kind: 'OPEN', target: 'INTERVIEW', label: 'Practise an interview' })).toEqual({ to: '/interview' })
  })

  it('never carries a career into a module that takes none', () => {
    expect(destinationOf({ kind: 'OPEN', target: 'PROFILE', label: 'Open my profile', careerId: 'C014' })).toEqual({ to: '/profile' })
  })

  it('leaves out a button that has no words or a kind this version does not know', () => {
    expect(destinationOf({ kind: 'OPEN', target: 'PROFILE' })).toBeNull()
    expect(destinationOf({ kind: 'RUN', target: 'PROFILE', label: 'x' })).toBeNull()
    expect(destinationOf(null)).toBeNull()
  })
})
