import { EARLIER_THIS_WEEK, TODAY, YESTERDAY } from './copy.js'

const month = new Intl.DateTimeFormat('en-GB', { month: 'long', year: 'numeric' })

/** The local calendar day of a date as a whole number, so that a difference of days ignores the hour and a clock change. */
const dayNumber = (date) => Math.floor(Date.UTC(date.getFullYear(), date.getMonth(), date.getDate()) / 86_400_000)

/**
 * The student's conversations grouped for the history (T-29; design-system.md §18): Today, Yesterday, Earlier this week (the days before
 * yesterday, up to six days back), then one group for each month, newest first. A conversation belongs to the day it was started
 * (`startedAt`: that is the only date the server keeps for it). Groups with nothing in them are left out.
 *
 * @returns `[{ key, label, items }]`, each group's items newest first
 */
export function groupConversations(items, now = new Date()) {
  const today = dayNumber(now)
  const groups = []
  const into = (key, label, item) => {
    const last = groups[groups.length - 1]
    if (last?.key === key) {
      last.items.push(item)
    } else {
      groups.push({ key, label, items: [item] })
    }
  }
  const newestFirst = [...items].sort((a, b) => new Date(b.startedAt) - new Date(a.startedAt))
  for (const item of newestFirst) {
    const started = new Date(item.startedAt)
    const age = today - dayNumber(started)
    if (age <= 0) {
      into('today', TODAY, item)
    } else if (age === 1) {
      into('yesterday', YESTERDAY, item)
    } else if (age <= 6) {
      into('week', EARLIER_THIS_WEEK, item)
    } else {
      into(`${started.getFullYear()}-${started.getMonth()}`, month.format(started), item)
    }
  }
  return groups
}
