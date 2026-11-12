// The words the Recommendations screen adds of its own (derived copy, Decision 52(a); recommender-sprint-specification.md,
// Part 5, RS1). Everything else it shows is the server's, as sent: the careers' own fields, the route notes, the explanation and the
// refusal messages. The heading is Figure 4.12's, word for word; the subtitle is not since Decision 94, because the list is no longer
// ranked from the profile alone (a recorded deviation from the figure, Decision 57). Nothing here names a score, a match, a
// percentage or a fit: a test holds that, since FR-04 forbids showing one. Decision 94 option 6 allows the explanation's two headings.

export const SUBTITLE =
  'Ranked from the work you said you want (your interest check, your profile, what you kept and the careers you marked) and from what ' +
  'you already bring (your programme, courses and skills), which counts beside it. Careers you set aside are left out. The ways in you would take and the limits you kept add notes.'

// T-15 (Sprint 8C.4, layer 6): what the screen says at its head; the subtitle above stays whole behind "How this works"
export const SUBTITLE_SHORT = 'Ranked from the work you said you want and what you already bring.'

/** "Top five careers in rank order" as drawn; a different number, if fewer careers are active, is written as a numeral. */
export function heading(count) {
  if (count === 5) {
    return 'Top five careers in rank order'
  }
  return `Top ${count} career${count === 1 ? '' : 's'} in rank order`
}

export const HEADING_WHILE_WAITING = 'Recommendations'
export const LOADING = 'Ranking careers from your profile…'
export const EDIT_PROFILE = 'Edit profile'
// T-15 (Sprint 8C.4, layer 6): the button a refusal for a thin profile ends in, beside "Take the interest check"
export const ADD_TO_PROFILE = 'Add your programme and skills'

export const SKILLS_LABEL = 'Required skills'
export const ROUTES_LABEL = 'Kenyan routes'
// Decision 98, D2: what sets a career apart, from its O*NET occupation; each shown only when the career has some.
export const KNOWLEDGE_LABEL = 'Knowledge it draws on'
export const ACTIVITIES_LABEL = 'What the work involves'
export const TOOLS_LABEL = 'Tools and technology'

// The three links at the foot of an open card (G-c point 7). "Practise an interview" opens interview practice with the career chosen.
// The CV link takes G-b's wording, not Figure 4.12's "Review my CV": a drawing is not a build source (Decision 57;
// cv-review-sprint-specification.md, RS1).
export const PRACTISE_AN_INTERVIEW = 'Practise an interview'
export const REVIEW_MY_CV = 'Coach my CV for this career'
export const ASK_IN_CHAT = 'Ask in chat'

/** The editable question "Ask in chat" puts in the box. It is not sent: the student presses Send (G-c test 8). */
export const chatQuestion = (title) => `Tell me about the ${title} career: what the work involves and how to enter it.`

// Decision 94 option 5: the student's own marks on a card. Each is kept in their memory on the click, and shapes the next list.
export const INTERESTED = 'Interested'
export const NOT_FOR_ME = 'Not for me'
export const MARKS_LABEL = 'Your view of this career'
export const MARKS_HELP = 'Kept in your memory. Your next list leans towards careers like the ones you are interested in.'

// Decision 94 option 7: one career from an area of work the list above does not reach, with no word about how well it suits.
export const DIFFERENT_HEADING = 'A different direction'
export const DIFFERENT_SUBTITLE = 'From an area of work none of the careers above is in, chosen from the work you said you want.'

// The careers marked "Not for me", so one can be brought back.
export const SET_ASIDE_HEADING = 'Careers you set aside'
export const SET_ASIDE_HELP = 'These are left out of your list. Bring one back if you change your mind.'
export const SHOW_AGAIN = 'Bring back'
// Sprint 8E.3: the quiet line on a set-aside career's row, and the labelled link under the heading
export const SET_ASIDE_ROW = 'You marked this Not for me'
export const THE_WORK_I_WANT = 'The work I want'
export const setAsideNow = (title) => `${title} is set aside and will not be listed again unless you bring it back.`

// Decision 94 option 6: the two parts written on a tap, the skills by rule, and where they come from.
export const WHY_HEADING = 'Why this might suit you'
export const TAKE_HEADING = 'What it would take'
export const NOT_SHOWN_LABEL = 'Skills it asks for that your profile does not show yet'
export const EXPLAIN_LOADING = 'Writing this from what you have told the platform…'
export const EXPLAIN_SOURCE =
  "Written by the platform’s AI from your profile, what you kept and the career's record. The entry route is shown above as recorded."

// T-09 (Sprint 8C.4, layer 5): the lists after the top careers, one at a time behind a segmented control.
export const MORE_LISTS = 'More careers'
export const MORE_LINKED = 'Linked to your interests'
export const MORE_CLOSE = 'Close to what you wrote'

// Decision 142: the kinds of work a career shares with what the student wants, on the card; and the directions beyond the catalogue.
export const reasonsLine = (kinds) => `Shares with the work you want: ${kinds.join(' and ')}.`
export const DIRECTIONS_HEADING = 'Directions beyond our catalogue'
export const DIRECTIONS_SUBTITLE =
  'Careers and fields our catalogue does not list, suggested from your programme, skills and what you said you enjoy.'
export const DIRECTIONS_LOADING = 'Thinking about directions our catalogue does not list…'
export const DIRECTIONS_ENTER = 'How people enter'
export const DIRECTIONS_NEAREST = 'Closest in our catalogue'
export const directionQuestion = (title) =>
  `I was suggested ${title} as a direction beyond the catalogue. What would it take to get into it from where I am?`
