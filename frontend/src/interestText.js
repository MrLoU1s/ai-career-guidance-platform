// The words of the interest check and of the places that show its result (Decisions 83, 95 and 102). The sentences marked "Decision 83(g)" are
// Opus's wording, approved by Muiyuro, and are used here word for word; the rest is short connective copy (Decision 52(a)), listed in
// the decision entry of the build. Nothing here names a score, a percentage, a match or a fit: the check's result is a starting
// point, and FR-04's non-outputs hold for the list it makes (Decision 81(a)).

export const CHECK_HEADING = 'Interest check'

// Decision 151: the check's introduction, in three paragraphs, rewritten when the later questions came to be written by the model for
// the student (replacing Decision 102's wording, which promised that the model was sent only the closest careers). "Interest check." is
// the screen's heading above.
export const INTRO_PARAGRAPHS = [
  "The check starts with short questions from the platform's own list. Most describe one activity: say whether you'd enjoy it, or tap Not sure. A few ask you to choose between kinds of work. Once your answers point into one field, such as computing or health, a few ask which part of that field suits you, and one comes from outside your area so nothing is assumed. Then the language model writes ten to sixteen more questions just for you, from what you have told the platform and your answers so far, each one different from the last and each saying which of your own words it is built on. You can always answer in your own words instead. It takes about fifteen minutes. There are no right or wrong answers, and you don't need training or experience: think only about whether you would enjoy it.",
  "The questions start from what you have already told the platform, and each one is chosen or written to tell apart the careers your answers point to, so two students rarely get the same questions. The platform's own questions were written for students in Kenya. None of them is a test of ability or a published or tested instrument, and they decide nothing for you. The model's questions can take a few seconds each to write.",
  'To write its questions, the language model is sent what you have told the platform (your profile and aspiration, what you said you bring, the lines you kept, and what the assistant remembers about you while memory is on), your answers to the check so far, and the careers your answers point to. Your name is never sent, contact details are hidden first, and your answers are not kept. At the end you see what your answers say, line by line. If you finish, we keep the date, the kinds of interest your answers leaned towards and only the lines you choose to keep, not your answer to any question, so we can list careers for you. You can see or delete them on your Profile screen, and they are erased if you delete your account.',
]
// T-15 (Sprint 8C.4, layer 6): what the introduction says at a glance. The three paragraphs above stay whole behind "How this works".
export const INTRO_SUMMARY =
  'About twenty to thirty-five short questions, about fifteen minutes. The first come from our own list; the rest are written for you by the language model. At the end you choose what is kept.'
export const START = 'Start'
export const NOT_NOW = 'Not now'

// Answers that lean nowhere: nothing is saved.
export const FLAT =
  "Your answers didn't lean towards any kind of work, so they don't point anywhere yet. That can happen when you're rushed or tired, or tap Not sure a lot. You could take it again later. Nothing was saved."
export const TAKE_AGAIN = 'Take it again'

// Connective copy for the screen's own states.
export const LOADING = 'Loading the interest check…'
export const SAVING = 'Saving your result…'
export const BACK = 'Back'
export const NEXT = 'Next'
export const SAVE_AND_FINISH = 'Save and finish'

// The questions.
/** The check's length depends on the answers (Decision 151), so the screen counts the questions and never says how many are left. */
export const questionProgress = (n) => `Question ${n}`
/** Under the count on every question the model wrote (Decision 151), so the student can always tell. */
export const MODEL_TAG = 'Written for you by the language model'
/** Said under it, with the student's own words the question was built on (Decision 152), so a question is never without its reason. */
export const BUILT_ON = 'Built on:'
/** What the say-back's bar says of the lines: unchosen lines are not saved (Decision 152; the Keep, Flip and Drop choice stays as it was). */
export const lineCounts = (kept, dropped, open) =>
  `${kept} kept · ${dropped} dropped · ${open} not chosen${open > 0 ? ', not saved' : ''}`
export const ACTIVITY_LEAD = 'Would you enjoy this?'
export const NOT_SURE = 'Not sure'
export const OWN_WORDS_LABEL = 'Or say it in your own words (optional)'
// Decision 100(c): a chosen answer clears on a second tap.
/** Still said to assistive technology (a chosen answer shows a tick for everyone else, T-20), no longer drawn as a sentence. */
export const CLEAR_HINT = 'Tap a chosen answer again to clear it.'
/** Said under the answers when Next is pressed with none (T-03: Next stays enabled and says what it needs). */
export const NEEDS_ANSWER = 'Choose an answer, or put it in your own words.'
export const MAX_OWN_WORDS = 300
export const FINISH_NOW = 'Finish now'
export const WRITING = 'Choosing the next question…'
export const SAYING_BACK = 'Putting together what you said…'

// The say-back: each line with the answers it came from; nothing is kept unless the student presses Keep (item 6C.4).
export const SAYBACK_HEADING = 'Here is what your answers say'
export const SAYBACK_LEAD =
  'Keep the lines that sound like you, flip any that say the opposite of what you meant, change the words of any that are nearly right, and drop the rest. Only the lines you keep are saved.'
export const FROM_ANSWERS = 'You said this when asked:'
export const KEEP = 'Keep'
export const EDIT = 'Edit'
export const FLIP = 'Flip'
export const DROP = 'Drop'
export const SAVE_EDIT = 'Keep this version'
export const CANCEL_EDIT = 'Cancel'
export const EDIT_LABEL = 'Your version of this line'
/** Said under a line being changed when Continue is pressed (T-03). */
export const FINISH_EDIT_FIRST = 'Keep this version or cancel the change first.'
/** Said under a line being changed when "Keep this version" is pressed with the box empty (T-03). */
export const NEEDS_LINE = 'Write the line first, or cancel the change.'
export const MAX_FACET = 160
export const STRONG = 'clearly'
export const MILD = 'a little'
/** The words a line is kept in when it is not edited: the server's own rule (CheckEngine.lineText), so a flip changes them. */
export const lineText = (label, direction) => `${direction === 'against' ? 'Would rather avoid' : 'Would enjoy'}: ${label}`
// The six kinds of interest as a summary (Decision 102(f)): no number.
export const LEANING_HEADING = 'Your answers leaned most towards'
export const NO_FACETS =
  'There was not enough in your answers to say back yet. You can go back and answer a few more, or take the check again later.'
export const QUESTIONS_UNAVAILABLE =
  'The next question is not available just now. You can try again, or finish now with what you have answered.'
/** B2 (Decision 158): what an empty result offers beside the way back, so it is never a dead end. */
export const TALK_IT_THROUGH = 'Talk it through with the assistant'
/** B5 (Decision 158): keeps every line the say-back offered; still the student's own press, so nothing is kept unless they press it. */
export const KEEP_ALL = 'Keep all'
/** B5 (Decision 158): said by Save and finish when no line is kept, so a student never thinks the check changed their list. */
export const NOTHING_KEPT = 'Nothing is kept, so your recommendations will not change.'
/**
 * B5 (Decision 158), the same line for a student who kept lines in an earlier check: saving with none kept replaces them with none
 * (InterestFacets.replaceKept), so saying that nothing changes would be false. Said only once the earlier lines are known.
 */
export const NOTHING_KEPT_REPLACES = 'Nothing is kept, so the lines you kept before will be removed.'
export const TRY_AGAIN = 'Try again'
// After an answer that suggested distress: going on leaves that answer out.
export const LEAVE_OUT = 'Go on without that answer'


// A card in a guided exploration that offers to keep one line about the work the student enjoys (Decision 95(f)).
export const FACET_KEEP = 'Keep'
export const FACET_KEPT = 'Kept on your profile.'
export const FACET_DECLINED = 'Not kept.'

// The Profile screen's panel.
export const PANEL_TITLE = 'Your interest check'
export const PANEL_EMPTY = 'You have not taken the interest check.'
export const PANEL_TAKE = 'Take the interest check'
export const PANEL_LOADING = 'Loading your interest check…'
export const PANEL_DELETE = 'Delete my interest check result'
/** The sheet's title before the whole result goes (T-11). */
export const PANEL_DELETE_TITLE = 'Delete your interest check result?'
export const PANEL_DELETE_WARNING =
  'This deletes your interest check result, the date and what you kept about the work you enjoy or would rather avoid. Careers linked to your interests then come only from the rest of your profile.'
// Decision 102(f): the adaptive check keeps no number; a result saved from the Mini-IP before Sprint 6C still shows its six scores.
export const PANEL_LEANED = 'Your answers leaned most towards:'
export const PANEL_LEANED_NONE = 'Your answers did not lean towards one kind of interest more than another.'
export const PANEL_MINI_IP =
  'From the earlier version of the check, the O*NET Mini Interest Profiler. It counts only a little until you take the new check, which replaces it.'
// Decision 95(c): the Profile panel also lists what the student kept, each line deletable on its own.
export const PANEL_FACETS = 'What you kept about the work you enjoy or would rather avoid'
export const PANEL_FACET_DELETE = 'Delete'
/** The undo notice's words after one kept line is deleted (T-11). */
export const PANEL_FACET_DELETED = 'Line deleted.'
export const PANEL_FACETS_NOTE = 'A copy of each line is also in what the assistant remembers about you, when memory is on.'
export const PANEL_DELETE_CONFIRM = 'Delete the result'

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

// The check's entry at the top of the Careers screen (T-04): one sentence, as its description (the look pass; the introduction itself is
// the check's own first screen).
export const CHECK_ENTRY_DESCRIPTION = 'Answer short questions about kinds of work, the later ones written for you. It takes about fifteen minutes.'

const dateFormat = new Intl.DateTimeFormat('en-GB', { day: 'numeric', month: 'long', year: 'numeric' })

/** A stored instant as the day a student reads: "22 October 2026". */
export function dayOf(instant) {
  return instant ? dateFormat.format(new Date(instant)) : null
}

// T-20 (Sprint 8C.4, layer 5): the say-back's choice per line, and the kinds of interest without their codes.
export const lineChoiceLabel = (label) => `What to do with: ${label}`
export const editLine = (text) => `${EDIT}: ${text}`
/** The six kinds as the server names them end in a code, "(Investigative)"; a student has no use for it (W-06). */
export const plainKind = (kind) => kind.replace(/\s*\((?:Realistic|Investigative|Artistic|Social|Enterprising|Conventional)\)\s*$/, '')
