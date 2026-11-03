import { describe, expect, it } from 'vitest'

import { RULES, fitsBytes, meetsRules, strength } from './passwordRules.js'

const met = (password) => RULES.filter((rule) => rule.met(password)).map((rule) => rule.id)

describe('the password rule on the screen (Decision 100(a))', () => {
  it('meets each rule at its boundary, as the server does', () => {
    expect(met('Kilifi#Mang7')).toContain('length')
    expect(met('Kilifi#Man7')).not.toContain('length')
    expect(met(`Aa1!${'x'.repeat(60)}`)).toContain('length')
    expect(met(`Aa1!${'x'.repeat(61)}`)).not.toContain('length')
    expect(met('KILIFI#MANGO7')).not.toContain('lower')
    expect(met('kilifi#mango7')).not.toContain('upper')
    expect(met('Kilifi#Mangoes')).not.toContain('number')
    expect(met('Kilifi7Mangoes')).not.toContain('special')
  })

  it('allows spaces but does not count one as the special character', () => {
    expect(met('Tea at Kilimani 4pm')).not.toContain('special')
    expect(meetsRules('Tea at Kilimani 4pm!')).toBe(true)
  })

  it('holds the byte limit bcrypt reads', () => {
    expect(fitsBytes(`Aé1!${'é'.repeat(33)}`)).toBe(true) // 71 bytes
    expect(fitsBytes(`Aé1!${'é'.repeat(35)}`)).toBe(false)
    expect(meetsRules(`Aé1!${'é'.repeat(35)}`)).toBe(false)
  })

  it('calls a password weak until the rule is met, or when it is built on an obvious word', () => {
    expect(strength('')).toBe('weak')
    expect(strength('Password1!')).toBe('weak')
    expect(strength('Password1234!')).toBe('weak')
    expect(strength('Strathmore#2026')).toBe('weak')
  })

  it('calls a met rule medium, and a long or varied one strong unless it is runs or repeats', () => {
    expect(strength('Kilifi#Mango7')).toBe('medium')
    expect(strength('Kilifi#Mango7 and two lorries')).toBe('strong')
    expect(strength('Tea at Kilimani 4pm on 3/11!')).toBe('strong')
    expect(strength('Abcd1234!aaaaaaaaaaaa')).toBe('medium')
  })
})
