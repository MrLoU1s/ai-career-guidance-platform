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

export const LOADING = 'Ranking careers from your profile…'
export const EDIT_PROFILE = 'Edit profile'
// T-15 (Sprint 8C.4, layer 6): the button a refusal for a thin profile ends in, beside "Take the interest check"
export const ADD_TO_PROFILE = 'Add your programme and skills'

export const SKILLS_LABEL = 'Required skills'
// Decision 98, D2: what sets a career apart, from its O*NET occupation; each shown only when the career has some.
export const KNOWLEDGE_LABEL = 'Knowledge it draws on'
export const ACTIVITIES_LABEL = 'What the work involves'
export const TOOLS_LABEL = 'Tools and technology'

// The three actions of a career's detail (G-c point 7; Decision 148). "Practise an interview" opens interview practice with the career
// chosen; the CV tile says "Coach my CV" (COACH_MY_CV, below), not Figure 4.12's "Review my CV": a drawing is not a build source (Decision 57).
export const PRACTISE_AN_INTERVIEW = 'Practise an interview'
export const ASK_IN_CHAT = 'Ask in chat'

/** The editable question "Ask in chat" puts in the box. It is not sent: the student presses Send (G-c test 8). */
export const chatQuestion = (title) => `Tell me about the ${title} career: what the work involves and how to enter it.`

// Decision 94 option 5: the student's own marks on a card. Each is kept in their memory on the click, and shapes the next list.
export const INTERESTED = 'Interested'
export const NOT_FOR_ME = 'Not for me'
export const MARKS_LABEL = 'Your view of this career'
export const MARKS_HELP = 'Kept in your memory. Your next list leans towards careers like the ones you are interested in.'

// Decision 150: the same two marks on a direction beyond the catalogue, kept by its title. "Not for me" is not suggested again.
export const DIRECTION_MARKS_LABEL = 'Your view of this direction'
export const DIRECTION_MARKS_HELP =
  'Kept in your memory. Your next directions are written with this in mind, and one you mark Not for me is not suggested again.'
export const directionSetAsideNow = (title) =>
  `${title} will not be suggested again. It is kept in your memory as Not for me; remove it there to see it again.`

// Decision 94 option 7: one career from an area of work the list above does not reach, with no word about how well it suits.
export const DIFFERENT_HEADING = 'A different direction'

// The careers marked "Not for me", so one can be brought back.
export const SET_ASIDE_HEADING = 'Careers you set aside'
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


// Decision 142: the kinds of work a career shares with what the student wants, on the card; and the directions beyond the catalogue.
export const reasonsLine = (kinds) => `Shares with the work you want: ${kinds.join(' and ')}.`
export const DIRECTIONS_SUBTITLE =
  'Careers and fields our catalogue does not list, suggested from your programme, skills and what you said you enjoy.'
export const DIRECTIONS_LOADING = 'Thinking about directions our catalogue does not list…'
export const DIRECTIONS_ENTER = 'How people enter'
export const DIRECTIONS_NEAREST = 'Closest in our catalogue'
export const directionQuestion = (title) =>
  `I was suggested ${title} as a direction beyond the catalogue. What would it take to get into it from where I am?`

// ---- Decision 148: Careers in layout C, the detail at its own address, the actions, the Editorial style -------------------------------

/** The page's heading in every state: one list at a time sits under it, so it no longer counts the first list. */
export const PAGE_HEADING = 'Careers for you'

// The sources as tabs: where a career comes from and what picked it. A tab is drawn only when its list exists.
export const SOURCES_LABEL = 'Where these careers come from'
export const SOURCE_FOR_YOU = 'For you'
export const SOURCE_INTERESTS = 'By your interests'
export const SOURCE_NOTE = 'By your note'
export const SOURCE_BEYOND = 'Beyond our catalogue'
/** A tab's label with its count, as read out: "For you, 6 careers". The count is how many rows the list holds, never a score. */
export const sourceCount = (label, count) => `${label}, ${count} ${count === 1 ? 'career' : 'careers'}`

/** The nine fields of Decision 146 by their names in `datasets/field-strands.json`, the platform's own vocabulary. */
export const FIELD_NAMES = {
  computing: 'Computing and ICT',
  health: 'Health',
  science: 'Science, environment and agriculture',
  engineering: 'Engineering and the built environment',
  business: 'Business, finance and management',
  society: 'Law, social sciences and helping',
  creative: 'Creative, media and culture',
  education: 'Teaching and training',
  services: 'Tourism, safety and protective services',
}

// The careers set aside, as one quiet line under For you.
export const setAsideLine = (count) => `${count} ${count === 1 ? 'career' : 'careers'} set aside`
export const SHOW = 'Show'
export const HIDE = 'Hide'

// The detail: where it came from, its states, and the way back.
export const FROM_CATALOGUE = 'From our catalogue'
export const DIRECTION_EYEBROW = 'Beyond our catalogue · written by the model'
export const DETAIL_LOADING = 'Opening this career…'
export const DIRECTION_LOADING = 'Opening this direction…'
export const CAREER_NOT_FOUND = 'This career is not in our catalogue, or it has been taken out of it.'
export const DIRECTION_NOT_FOUND =
  'This direction is not in your list now. Your directions are written again when what you have told us changes.'
export const BACK_TO_CAREERS = 'Back to Careers'
export const CLOSE = 'Close'
export const ENTRY_ROUTES_LABEL = 'How people usually enter'

// "Why this might suit you" as a disclosure: written on the first tap and kept; its footnote says what is the model's and what is checked.
export const WHY_FOOTNOTE = 'Written for you from what you told us. The skills and the route come from our checked data.'
export const DIRECTION_WHY_FOOTNOTE = 'Written by the model from what you told us, not checked by us.'

// The three actions: tiles on a phone (a short label under an icon), next-steps rows in the panel (a label and what opens).
export const NEXT_STEPS = 'Next steps'
export const COACH_MY_CV = 'Coach my CV'
export const PRACTISE_LINE = 'Opens interview practice for this career'
export const COACH_LINE = 'Your CV read against what this work asks for'
export const ASK_LINE = 'A question about this career, drafted for you to edit'
export const PRACTISE_DIRECTION_LINE = 'Opens interview practice for this direction'
export const COACH_DIRECTION_LINE = 'Your CV read against what this direction asks for'
export const ASK_DIRECTION_LINE = 'A question about this direction, drafted for you to edit'
