// The words of the interest check and of the places that show its result (Decisions 83 and 95). The sentences marked "Decision 83(g)" are
// Opus's wording, approved by Muiyuro, and are used here word for word; the rest is short connective copy (Decision 52(a)), listed in
// the decision entry of the build. Nothing here names a score, a percentage, a match or a fit: the check's result is a starting
// point, and FR-04's non-outputs hold for the list it makes (Decision 81(a)).

export const CHECK_HEADING = 'Interest check'

// Decision 83(g)(2), as Decision 95(g) words it for the check whose second part the model writes: the introduction, in three
// paragraphs. "Interest check." is the screen's heading above.
export const INTRO_PARAGRAPHS = [
  "You'll see 30 work activities. For each, say how much you would like doing it. Then you'll get up to 8 short questions about the kinds of work your answers point to: tap the answer closest to you, or say it in your own words. It takes about ten minutes. There are no right or wrong answers, and you don't need training or experience: think only about whether you would enjoy it.",
  'Your answers to the 30 activities are added up into six kinds of work interest. The result is a starting point for exploring, not a test of ability, and it decides nothing for you. It was developed in the United States and has not been tested with students in Kenya. The questions after it are written for you by the language model: they help you say what you enjoy, and they are not a test.',
  'Your answers to the questions are sent to the language model as you go, with your profile and your six kinds of interest but never your name, and are not kept. At the end it says back in a few lines what it learned. If you finish, we keep your six scores, the date and only the lines you choose to keep, not your answer to any activity or question, so we can list careers linked to your interests. You can see or delete them on your Profile screen, and they are erased if you delete your account.',
]
export const START = 'Start'
export const NOT_NOW = 'Not now'

// Decision 83(g)(2): a flat profile.
export const FLAT =
  "Your answers came out level across all six kinds of work, so they don't point anywhere yet. That can happen when you're rushed or tired. You could take it again later, when you have five quiet minutes. Nothing was saved."
export const TAKE_AGAIN = 'Take it again'

// Connective copy for the screen's own states.
export const LOADING = 'Loading the interest check…'
export const SAVING = 'Saving your result…'
export const BACK = 'Back'
export const NEXT = 'Next'
export const FINISH = 'Finish'

/** The progress line of the item being shown (Decision 83(d)): "7 of 30". */
export const progress = (position, total) => `${position} of ${total}`

// Decision 95(a), (b): the second part of the check, written by the model, and the say-back. Opus 5.5's wording under Decision 90(m).

// Before the first question. The bold words open the paragraph.
export const PART2_HEADING = 'Part 2: a few questions.'
export const PART2_LEAD =
  'These questions are written for you by the language model, from the careers your answers point to and the tasks the Kenya Standard Classification of Occupations (KeSCO-2022) lists for them. Tap the answer closest to you, or say it in your own words. You can finish at any time.'
export const questionProgress = (n, of) => `Question ${n} of up to ${of}`
export const OWN_WORDS_LABEL = 'Or say it in your own words (optional)'
// Decision 100(c): a chosen answer clears on a second tap, in both parts.
export const CLEAR_HINT = 'Tap a chosen answer again to clear it.'
export const MAX_OWN_WORDS = 300
export const FINISH_NOW = 'Finish now'
export const CONTINUE = 'Continue'
export const WRITING = 'Writing the next question…'
export const SAYING_BACK = 'Putting together what you said…'

// The say-back: each line with the questions it came from; nothing is kept unless the student presses Keep.
export const SAYBACK_HEADING = 'Here is what I learned'
export const SAYBACK_LEAD =
  'Keep the lines that sound like you, change any that are nearly right, and drop the rest. Only the lines you keep are saved.'
export const FROM_ANSWERS = 'From your answers to:'
export const KEEP = 'Keep'
export const EDIT = 'Edit'
export const DROP = 'Drop'
export const KEPT = 'Kept'
export const DROPPED = 'Dropped'
export const SAVE_EDIT = 'Keep this version'
export const CANCEL_EDIT = 'Cancel'
export const EDIT_LABEL = 'Your version of this line'
export const MAX_FACET = 160
export const NO_FACETS = 'There was not enough in your answers to say back. Your interest check result can still be saved.'
export const QUESTIONS_UNAVAILABLE =
  'The questions are not available just now. You can try again, or finish and save your interest check result without them.'
export const TRY_AGAIN = 'Try again'

// The pilot box, shown above Finish only while the server's pilot setting is on (Decision 89(e)(5)).
export const PILOT_LABEL =
  'Add my answers to the 30 activities, without my name or email, to the Strathmore pilot of this check. Once added they cannot be withdrawn, because they cannot be linked to me.'

export const ALL_DONE = 'Press Finish to save your result and the lines you kept.'

// A card in a guided exploration that offers to keep one line about the work the student enjoys (Decision 95(f)).
export const FACET_KEEP = 'Keep'
export const FACET_KEPT = 'Kept on your profile.'
export const FACET_DECLINED = 'Not kept.'

// The attribution CC BY-ND 4.0 asks for is the server's, from the source register (Decision 83(a)); the licence is linked from the
// words "CC BY-ND 4.0", as the licence asks ("link to the license"), and its address is the server's too: no address is compiled in.
export const LICENCE_PHRASE = 'CC BY-ND 4.0'

// The Profile screen's panel.
export const PANEL_TITLE = 'Your interest check'
export const PANEL_EMPTY = 'You have not taken the interest check.'
export const PANEL_TAKE = 'Take the interest check'
export const PANEL_LOADING = 'Loading your interest check…'
export const PANEL_DELETE = 'Delete my interest check result'
export const PANEL_DELETE_WARNING = 'This deletes your six interest scores, the date and what you kept about the work you enjoy. The careers linked to your interests are not listed until you take the check again.'
// Decision 95(c): the Profile panel also lists what the student kept, each line deletable on its own.
export const PANEL_FACETS = 'What you kept about the work you enjoy'
export const PANEL_FACET_DELETE = 'Delete'
export const PANEL_FACETS_NOTE = 'A copy of each line is also in what the assistant remembers about you, when memory is on.'
export const PANEL_DELETE_CONFIRM = 'Delete the result'
export const PANEL_CANCEL = 'Keep it'

/** "Taken on 22 October 2026" for the panel. */
export const takenOn = (date) => `Taken on ${date}`

// Decision 83(g)(5): the third list of the Recommendations screen.
export const LIST_HEADING = 'Careers linked to your interests'
// Decision 95(d): when the order took in what the student kept, the sentence ends ", and ordered with what you kept about the work you
// enjoy."
// Decision 102(g), R-7: the list is scored from the work the student said they want, from every career, the profile included.
export const listSubtitle = (date, ordered = false) =>
  `From the kinds of work you said you want${date ? `, including your interest check of ${date}` : ''}${
    ordered ? ' and what you kept about the work you enjoy' : ''
  }. Each career says which of them it involves.`
export const LIST_LOADING = 'Looking for careers linked to your interests…'
export const LIST_NONE = 'Everything linked to your interests is already in the lists above.'
export const LIST_INVITATION = 'Take the interest check to see careers linked to your interests.'

// The Dashboard's entry: the first three sentences of the introduction, as its description.
export const DASHBOARD_TITLE = 'Interest Check'
export const DASHBOARD_DESCRIPTION = INTRO_PARAGRAPHS[0].split(' There are no right')[0]

const dateFormat = new Intl.DateTimeFormat('en-GB', { day: 'numeric', month: 'long', year: 'numeric' })

/** A stored instant as the day a student reads: "22 October 2026". */
export function dayOf(instant) {
  return instant ? dateFormat.format(new Date(instant)) : null
}
