import { describe, expect, it } from 'vitest'

import { groupConversations } from './historyGroups.js'

// T-29 (design-system.md §18): Today, Yesterday, Earlier this week, then by month, newest first, on the local calendar day.
const NOW = new Date(2026, 10, 5, 12, 0)
const at = (month, date, hour = 9) => ({ startedAt: new Date(2026, month, date, hour, 0).toISOString(), title: `${month}-${date}-${hour}` })
const summary = (groups) => groups.map((group) => [group.label, group.items.map((item) => item.title)])

describe('groupConversations', () => {
  it('puts each conversation in the group of the day it was started, whatever the hour', () => {
    const groups = groupConversations([at(10, 5, 0), at(10, 5, 23), at(10, 4, 23), at(10, 3), at(10, 2), at(10, 1), at(9, 20)], NOW)
    expect(summary(groups)).toEqual([
      ['Today', ['10-5-23', '10-5-0']],
      ['Yesterday', ['10-4-23']],
      ['Earlier this week', ['10-3-9', '10-2-9', '10-1-9']],
      ['October 2026', ['9-20-9']],
    ])
  })

  it('takes the week to be the days from two to six back, and a month from the seventh', () => {
    const groups = groupConversations([at(9, 30), at(9, 29), at(8, 2)], NOW)
    // 30 October is six days before 5 November (this week); 29 October is seven (October)
    expect(summary(groups)).toEqual([
      ['Earlier this week', ['9-30-9']],
      ['October 2026', ['9-29-9']],
      ['September 2026', ['8-2-9']],
    ])
  })

  it('orders the months newest first, whatever order the server sent, and leaves out a group with nothing in it', () => {
    const groups = groupConversations([at(5, 12), at(10, 5), at(8, 20), at(5, 3)], NOW)
    expect(summary(groups)).toEqual([
      ['Today', ['10-5-9']],
      ['September 2026', ['8-20-9']],
      ['June 2026', ['5-12-9', '5-3-9']],
    ])
  })

  it('names a month of an earlier year with the year', () => {
    const old = { startedAt: new Date(2025, 11, 31, 9).toISOString(), title: 'old' }
    expect(summary(groupConversations([old], NOW))).toEqual([['December 2025', ['old']]])
  })

  it('has no groups for no conversations', () => {
    expect(groupConversations([], NOW)).toEqual([])
  })
})
