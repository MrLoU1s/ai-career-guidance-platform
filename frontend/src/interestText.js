// The words of the interest check and of the places that show its result (Decision 83). The sentences marked "Decision 83(g)" are
// Opus's wording, approved by Muiyuro, and are used here word for word; the rest is short connective copy (Decision 52(a)), listed in
// the decision entry of the build. Nothing here names a score, a percentage, a match or a fit: the check's result is a starting
// point, and FR-04's non-outputs hold for the list it makes (Decision 81(a)).

export const CHECK_HEADING = 'Interest check'

// Decision 83(g)(2) as Decision 89(e)(1) words paragraphs 1 and 3: the introduction, in its three paragraphs. "Interest check." is the
// screen's heading above.
export const INTRO_PARAGRAPHS = [
  "You'll see 30 work activities. For each, say how much you would like doing it. Then you'll see up to 8 tasks from careers your answers point to, and say whether you would enjoy each. It takes about seven minutes. There are no right or wrong answers, and you don't need training or experience: think only about whether you would enjoy it.",
  'Your answers are added up into six kinds of work interest. The result is a starting point for exploring, not a test of ability, and it decides nothing for you. It was developed in the United States and has not been tested with students in Kenya.',
  'If you finish, we keep your six scores, your answers to the tasks and the date, not your answers to each of the 30 activities, so we can list careers linked to your interests. You can see or delete them on your Profile screen, and they are erased if you delete your account.',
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

// Decision 89(e): the second part of the check. The sentences marked 89(e) are Opus's wording, approved by Muiyuro, and are used here
// word for word; the rest is short connective copy (Decision 52(a)).

// 89(e)(2): before the first card. The bold words open the paragraph.
export const PART2_HEADING = 'Part 2: tasks.'
export const PART2_LEAD =
  'These tasks come from the Kenya Standard Classification of Occupations (KeSCO-2022), for careers your answers point to. For each, say whether you would enjoy doing it. Your answers change the order of the careers linked to your interests; they do not change your six scores.'

// 89(e)(3): a task card. "Task {n} of up to 8" is its progress line.
export const CARD_QUESTION = 'Would you enjoy this?'
export const YES = 'Yes'
export const NOT_SURE = 'Not sure'
export const NO = 'No'
export const FINISH_NOW = 'Finish now'
export const MAX_TASK_CARDS = 8
export const taskProgress = (n) => `Task ${n} of up to ${MAX_TASK_CARDS}`

// 89(e)(4): a title card, with the careers' titles as tick-boxes.
export const TITLE_QUESTION =
  'You said yes to work that KeSCO-2022 lists for several careers here. Which would you like to see in your list?'
export const CONTINUE = 'Continue'

// 89(e)(5): the pilot box, shown above Finish only while the server's pilot setting is on.
export const PILOT_LABEL =
  'Add my answers, without my name or email, to the Strathmore pilot of this check. Once added they cannot be withdrawn, because they cannot be linked to me.'

// Connective copy.
export const CHOOSING = 'Choosing your tasks…'
export const ALL_DONE = 'You have answered everything. Press Finish to save your result.'

// The attribution CC BY-ND 4.0 asks for is the server's, from the source register (Decision 83(a)); the licence is linked from the
// words "CC BY-ND 4.0", as the licence asks ("link to the license"), and its address is the server's too: no address is compiled in.
export const LICENCE_PHRASE = 'CC BY-ND 4.0'

// The Profile screen's panel.
export const PANEL_TITLE = 'Your interest check'
export const PANEL_EMPTY = 'You have not taken the interest check.'
export const PANEL_TAKE = 'Take the interest check'
export const PANEL_LOADING = 'Loading your interest check…'
export const PANEL_DELETE = 'Delete my interest check result'
export const PANEL_DELETE_WARNING = 'This deletes your six interest scores, your answers to the tasks and the date. The careers linked to your interests are not listed until you take the check again.'
// Decision 89(d): the Profile panel also shows the tasks answered Yes and No, under the six scores.
export const PANEL_TASKS_YES = 'Tasks you said you would enjoy'
export const PANEL_TASKS_NO = 'Tasks you said you would not enjoy'
export const PANEL_DELETE_CONFIRM = 'Delete the result'
export const PANEL_CANCEL = 'Keep it'

/** "Taken on 22 October 2026" for the panel. */
export const takenOn = (date) => `Taken on ${date}`

// Decision 83(g)(5): the third list of the Recommendations screen.
export const LIST_HEADING = 'Careers linked to your interests'
// Decision 89(e)(7): when at least one task card was answered the sentence ends ", and ordered by the tasks you said you would enjoy."
export const listSubtitle = (date, ordered = false) =>
  `From your interest check of ${date}, compared with the interest ratings in the O*NET database for each career's closest occupation${
    ordered ? ', and ordered by the tasks you said you would enjoy' : ''
  }.`
export const LIST_LOADING = 'Looking for careers linked to your interests…'
export const LIST_NONE = 'Everything linked to your interests is already in the lists above.'
export const LIST_INVITATION = 'Take the interest check to see careers linked to your interests.'

// The Dashboard's entry: the first three sentences of the introduction, as its description.
export const DASHBOARD_TITLE = 'Interest Check'
export const DASHBOARD_DESCRIPTION = INTRO_PARAGRAPHS[0].split(' There are no right')[0]

const dateFormat = new Intl.DateTimeFormat('en-GB', { day: 'numeric', month: 'long', year: 'numeric' })

/** A stored instant as the day a student reads: "22 October 2026". */
export function dayOf(instant) {
  return dateFormat.format(new Date(instant))
}
