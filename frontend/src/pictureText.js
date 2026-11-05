// The words of "The work I want" on the Profile screen (Decision 102(c), R-3; derived copy, Decision 52(a)). The kinds' own labels come
// from the server (datasets/work-kinds.json). Nothing here names a score, a match, a percentage or a fit: FR-04's non-outputs.

export const PICTURE_TITLE = 'The work I want'
export const PICTURE_INTRO =
  'What the platform has understood about the kinds of work you want and would rather avoid, from what you saved and kept: your ' +
  'profile, your interest check, the careers you marked and the notes you kept. Your recommendations are worked out from this. Change ' +
  'or remove anything that is wrong.'
export const PICTURE_LOADING = 'Loading what you want from your work…'
export const PICTURE_EMPTY =
  'Nothing yet. Take the interest check, or say on your profile what you enjoy, and it will show here.'
export const PICTURE_READING = 'Some of what you saved is still being read. Come back in a minute to see it here.'
export const WANTED_HEADING = 'Work you want'
export const AVOIDED_HEADING = 'Work you would rather avoid'
export const BRINGS_HEADING = 'What you bring, from your own words'
export const STRONG = 'Strongly'
export const MILD = 'A little'
export const FLIP_TO_AVOID = 'I would rather avoid this'
export const FLIP_TO_WANT = 'I want this'
export const MAKE_STRONG = 'Strongly'
export const MAKE_MILD = 'Only a little'
export const REMOVE = 'Remove'
/** The undo notice's words after an entry is removed (T-11). */
export const REMOVED = 'Removed from the work you want.'

/** Where an entry came from, in words. */
export function sourceOf(source, origin) {
  const from = {
    programme: 'From your programme',
    interests: 'From the interests on your profile',
    note: 'From what you wrote about what you enjoy',
    facet: 'From your interest check',
    check: 'From your earlier interest check (counted only a little)',
    memory: 'From a note you kept',
    mark: 'From a career you marked Interested',
  }
  if (source === 'you') {
    return origin && from[origin] ? `Changed by you (${from[origin].toLowerCase()})` : 'Changed by you'
  }
  return from[source] ?? 'From what you saved'
}
