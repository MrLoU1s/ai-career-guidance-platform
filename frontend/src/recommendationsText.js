// The words the Recommendations screen adds of its own (derived copy, Decision 52(a); recommender-sprint-specification.md,
// Part 5, RS1). Everything else it shows is the server's, as sent: the careers' own fields, the route notes, and the
// refusal messages. The heading and subtitle are Figure 4.12's, word for word. Nothing here names a score, a match, a
// percentage or a fit: a test holds that, since FR-04 forbids showing one.

export const SUBTITLE = 'Ranked from your skills, interests and course history. Route preferences add notes, never reorder.'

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

export const SKILLS_LABEL = 'Required skills'
export const ROUTES_LABEL = 'Kenyan routes'

// The three links at the foot of an open card (G-c point 7). "Practise an interview" opens interview practice with the career chosen.
// The CV link takes G-b's wording, not Figure 4.12's "Review my CV": a drawing is not a build source (Decision 57;
// cv-review-sprint-specification.md, RS1).
export const PRACTISE_AN_INTERVIEW = 'Practise an interview'
export const REVIEW_MY_CV = 'Review my CV for this career'
export const ASK_IN_CHAT = 'Ask in chat'

/** The editable question "Ask in chat" puts in the box. It is not sent: the student presses Send (G-c test 8). */
export const chatQuestion = (title) => `Tell me about the ${title} career: what the work involves and how to enter it.`
