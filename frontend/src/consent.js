// VERSION 12 (Decision 154; User.CONSENT_VERSION is 12): the platform counts, for each account and day, the tokens its calls to the language
// model used and for what kind of work, never the words, and the administrator can see those counts with the account's address (the
// Usage page, to find the account behind a spike); "Who can see it" now says what the administrator's pages show and do not show, and that
// a student can download a copy of their own data in Settings. "What we store" and "Who can see it" say so; nothing else changed. Every
// account agrees again.
//
// VERSION 11 (Decision 151; User.CONSENT_VERSION is 11): after the platform's own questions, the interest check's later questions are
// written by the language model for the one student taking it, from what they have told the platform (their profile, record, kept
// lines and what the assistant remembers, as the assistant already reads it) and their answers to the check's questions so far, which
// are sent to it and not kept. Until now only the closest careers and answers in the student's own words were sent during the check.
// Two sentences say so ("How answers are produced" and "How it is used"); nothing else changed. Every account agrees again.
//
// VERSION 10 (Sprint 8E.8, Decision 135; User.CONSENT_VERSION is 10): a student may sign in with Google, a new party for sign-in only,
// from which the email address and the name are read; six-digit codes by email take the place of links; skills are kept once, in the
// record, which can also hold a place and a project's link; a story the student keeps is marked as still to file, in the record or for
// interviews only; and a conversation's first question and answer are read by the language model to give it a short title. Five
// sections say so (sprint-8e-specification.md, "The consent statement, version 10"), and each section gains the one plain line under
// its heading that Muiyuro approved on the review page (`summary`: a line of the layout, as the "In short" points are, not a sentence of
// the statement). Every account agrees again.
//
// VERSION 9 (the interface redesign, Decision 132; User.CONSENT_VERSION is 9): the platform keeps a name the student gives and how they want to
// be addressed, which are shown only inside the platform and never sent to the language model, and a photo they choose stays in their own
// browser and is never uploaded. "What we store" says so; the places that said "Profile screen" now say "You screen" and Memory in Settings.
// Nothing else about what is kept, sent or deleted changed.
//
// VERSION 8 (Sprint 8C.4, Decision 128; User.CONSENT_VERSION is 8): deleting an account, which is how a student withdraws, is done in Settings,
// reached from the Profile screen, because Settings took the account's panels off the Profile. Only the sentence that says where changed;
// what is kept, sent and deleted is as version 7 says.
//
// The consent statement shown at registration (DR-06; FR-12 rule 4; Decision 41(c); Decision 53, D9). The memory sentences
// are Decision 80(a)'s, added with the memory they describe (design record item M3, Part 14 O2).
//
// VERSION 2 (Decision 90, v2 plan 6.3; the backend's User.CONSENT_VERSION is 2). Rewritten once for everything version 2 does:
// answers are written by a hosted model, contact details are masked before anything is sent, traffic passes through Cloudflare,
// and memory and interest results are used as the plan's later sprints build them. Every account that agreed to version 1 is
// shown this again at its next sign-in. It claims only what each processor's own terms say, with the date they were read.
// Raise User.CONSENT_VERSION in the same change as any change to the meaning of this text.
//
// VERSION 3 (Sprint 3, Decision 93(h); User.CONSENT_VERSION is 3): memory version 2 keeps more kinds of item, suggests items from
// a conversation once it has ended (kept only on the student's press), writes a summary of each conversation and a greeting, and
// sends what it remembers to the hosted model with the questions. The memory sentences say so; nothing else changed.
//
// VERSION 4 (Sprint 4A, Decision 95(g); User.CONSENT_VERSION is 4): the interest check's second part is written by the hosted model,
// which is sent the student's answers to its questions (not kept) with their profile and six kinds of interest; the task-card answers
// are no longer kept; the lines the student keeps about the work they enjoy are kept, used to order careers linked to their
// interests, and read by the model. The interest sentences say so; nothing else changed.
//
// VERSION 5 (Sprint 6C, Decision 102(m); User.CONSENT_VERSION is 5): the interest check is the platform's own adaptive check (the
// Mini-IP is retired); what the student saves and keeps is read into a stored picture of the work they want and would rather avoid,
// shown on the Profile screen, which orders their careers; answers in their own words and the closest careers' descriptions are sent
// to the hosted model during the check. The interest sentences and a picture sentence say so; nothing else changed.
//
// VERSION 6 (Sprint 7B, FR-13 and Decision 100(g); User.CONSENT_VERSION is 6): the student's record and the CV versions made from it
// are stored; the name, contact details and referees typed at download are not; the record is read by the hosted model, and a CV
// uploaded to fill the record is sent from its first section heading onward to be divided into entries. Three sentences say so
// (FR-13's "The consent statement, version 6"); nothing else changed.
//
// VERSION 7 (Sprint 8B, FR-14 and Decision 112(a), (b); User.CONSENT_VERSION is 7): a student can delete their own account, which is
// locked at once and deleted 14 days later unless restored; copies of the database are kept for 30 days, so a deleted account's data
// can remain in one for up to 30 days. "How long it is kept" and "Withdrawing" say so (sprint-8b-specification.md, "The consent
// statement, version 7"); the withdrawing marker is replaced by the button and its open point closed; "never backed up anywhere else"
// becomes "never copied anywhere else", since the copies stay on the same server. Nothing else changed.
//
// A DRAFT, built now and refactored after the supervisor's Friday review (Decision 41(c)). Every sentence
// comes from a project file (the source is named in the specification's D9); nothing is invented. Where the
// files do not say, the text carries a bracketed marker instead of a guess, and the marker is listed in
// CONSENT_OPEN_POINTS so a test keeps the two in step. Replace a marker and its list entry together, and
// register evaluation participants only once the list is empty (a test cannot enforce that; the AI-use log
// and conformance item #28 to #30 track it).

export const CONSENT_TITLE = 'Before you create an account'

// How the long sections are drawn (Sprint 8E.5; second-redesign-plan.md): each is broken at its own joins into parts under small labels, so a
// student can find the part they want. Not one sentence changes: a part begins at the sentence named in `at`, and the parts read one after
// the other are the section's text exactly (a test joins them and compares). `first` labels the part before the first join. A label is a
// name for a part of the layout, not a sentence of the statement, so it does not raise the version.
export const CONSENT_PARTS = {
  'What we store.': {
    first: 'Your account',
    joins: [
      { at: 'Your name and how you want', label: 'Your name and photo' },
      { at: 'Your password, stored only', label: 'Your password and profile' },
      { at: 'Your conversations with the careers assistant', label: 'Conversations' },
      { at: 'What the assistant remembers about you, so', label: 'What the assistant remembers' },
      { at: 'If you take the interest check', label: 'The interest check' },
      { at: 'A picture of the work you want', label: 'Your picture of the work you want' },
      { at: 'If you fill in your record', label: 'Your record and CVs' },
    ],
  },
  'How answers are produced.': {
    first: 'The language model',
    joins: [
      { at: 'Before anything is sent', label: 'What is hidden first' },
      { at: 'On 26 October 2026', label: 'What the provider says' },
      { at: 'The assistant may also search', label: 'Web search' },
      { at: 'When you upload a CV', label: 'Uploading a CV' },
    ],
  },
  'What is sent outside Kenya.': {
    first: 'Where it goes',
    joins: [
      { at: 'Your saved profile', label: 'What stays here' },
      { at: 'The Data Protection Act', label: 'The law, and your consent' },
    ],
  },
  'How it is used.': {
    first: 'Only for guidance',
    joins: [
      { at: 'What the assistant remembers is used', label: 'Memory' },
      { at: 'Your picture, with', label: 'Your picture' },
      { at: 'Your record is used', label: 'Your record' },
    ],
  },
  'How long it is kept.': {
    first: 'Your data',
    joins: [
      { at: 'What the assistant remembers is kept', label: 'Memory' },
      { at: 'If you delete your account', label: 'Deleting your account' },
      { at: 'Copies of the database', label: 'Copies of the database' },
    ],
  },
}

/**
 * A section as parts: `[{ label, text }]`, in order. A section with no joins is one part with no label. The text of the parts, joined
 * with one space, is the section's text exactly. A join whose sentence is not in the text, or is in it twice, is a fault, so a change to
 * the statement that moves a sentence cannot leave a label pointing at nothing.
 */
export function partsOf(section) {
  const layout = CONSENT_PARTS[section.heading]
  if (!layout) {
    return [{ label: null, text: section.text }]
  }
  const parts = []
  let rest = section.text
  let label = layout.first
  for (const join of layout.joins) {
    const marker = ` ${join.at}`
    const first = rest.indexOf(marker)
    if (first < 0 || rest.indexOf(marker, first + 1) >= 0) {
      throw new Error(`The consent layout's join "${join.at}" is not in "${section.heading}" exactly once.`)
    }
    parts.push({ label, text: rest.slice(0, first) })
    rest = rest.slice(first + 1)
    label = join.label
  }
  parts.push({ label, text: rest })
  return parts
}

export const CONSENT_INTRO =
  'This platform is part of a final-year research project at Strathmore University.'

export const CONSENT_SECTIONS = [
  {
    heading: 'What we store.',
    summary: 'Your account, what you write and do here, and what the assistant remembers.',
    text:
      'Your email address, and the time you accepted this statement. If you sign in with Google, the email address and name Google gives; ' +
      'nothing else is read from your Google account. Your name and how you want to be addressed, if you give them: ' +
      'they are shown only inside the platform and are never sent to the language model. A photo you choose is kept only in your own ' +
      'browser and is never uploaded. Your password, stored only in a form ' +
      'that cannot be turned back into the password. The profile you write: interests, course history ' +
      'and the route preferences you tick. Your conversations with the careers assistant, together with a ' +
      'record of which passages each answer was based on. As further parts of the platform open, your career ' +
      'recommendations, the text of CVs you submit for review with the feedback given, and your ' +
      'interview-practice sessions. A CV file you upload is read and not kept. What the assistant remembers about you, so ' +
      'it can pick up where you left off: the careers you looked at, that you reviewed a CV or practised an interview for ' +
      'a career, anything you ask it to remember, and things it suggests from a conversation once it has ended (a goal, ' +
      'an interest, a strength, a limit on your plans, a worry about your career, a decision, your progress, or an ' +
      'experience you could use in an interview). A suggestion is kept only if you press Keep, and is not used until ' +
      'then. You can see all of this in Memory, in Settings, change or delete any of it, or switch memory off; switching ' +
      'it off deletes it. The assistant also writes a short summary of each conversation, so it can follow what you have ' +
      'discussed and greet you when you return; the summary is kept with that conversation. An experience you keep as a story is ' +
      'marked as still to file, in your record, or for interviews only, as you choose. If you take the interest check, the ' +
      'date you took it, the kinds of interest it leaned towards, and the lines you choose to keep about the work you would ' +
      'enjoy or would rather avoid, not your answer to any question. A picture of the work you want and would rather avoid, ' +
      'and of the skills and experience you bring, read from what you save on your profile, keep from a conversation, keep ' +
      'from the interest check or mark on a career, with the words each part came from. You can see or delete all of this on ' +
      'your You screen; taking the check again replaces its result and lines. If you fill in your record: your education, work, ' +
      'projects, activities, skills and certifications as you enter them, confirm them from a CV, or add them from a conversation ' +
      'or your coaching, with the place and dates you give, a link you add to a project and the status you give each project, and ' +
      'the CV versions you make from it. Your skills are kept once, here. Your name, contact details ' +
      'and referees are never stored: you type them when you download a CV, they are kept only in your browser, and they are sent ' +
      'only to make the file, which is not kept. For each day, how many tokens the calls made for you used and for what kind of work ' +
      '(never the words), so that you and everyone else can be held to a daily allowance and a spike can be traced; these counts stay, ' +
      'with no link to you, after you delete your account.',
  },
  {
    heading: 'Where it is kept.',
    summary: 'On one server. Never in a code repository, never copied elsewhere.',
    text:
      "On one server under the researcher's control [location to be stated before the evaluation]. It is " +
      'never placed in any code or document repository and never copied anywhere else.',
  },
  {
    heading: 'Who can see it.',
    summary: 'You, and the administrator, whose pages show your account and its usage counts, not your words.',
    text:
      "You, and the platform's administrator, who is the researcher running it. The administrator's pages show your account's address, " +
      'whether it is active, which statement it agreed to, when it was made, and how many tokens its calls used each day and for what ' +
      'kind of work; they do not show what you wrote or what the assistant answered, but the administrator can reach the server and so ' +
      'the database itself. You can download a copy of your own data in Settings. The services named below see only the text they are sent.',
  },
  {
    heading: 'How answers are produced.',
    summary: 'A hosted AI model writes them. Contact details are hidden first and your name is never sent.',
    text:
      'By a language model hosted by Fireworks AI, a service outside Kenya. Your questions, your profile, the text of ' +
      'a CV you submit, what it remembers about you, your interest check result and the lines you kept, your answers to the ' +
      "interest check's questions, including any you write in your own words, and your record, are sent to it so that it can write " +
      'the answer, write the later questions of the interest check for you, and read what you saved or kept into your picture. Your ' +
      'answers to the interest check are not kept. Before anything is sent, email addresses, phone ' +
      'numbers, identity numbers and the contact lines of a CV are replaced with a marker, and your name is never sent. ' +
      "On 26 October 2026 Fireworks' published terms said that on the models this platform uses it keeps no prompt and no " +
      'answer by default, holds data in short-lived memory for a few minutes to answer faster, and logs only counts and ' +
      'timings. This platform claims nothing beyond what they say. The assistant may also search trusted websites for ' +
      'something the checked sources do not cover; if it does, only a short search query, written without your personal ' +
      'details, is sent to a web-search service. The first question of a conversation and its answer are also read by the ' +
      'language model to give the conversation a short title. When you upload a CV to fill your record, its text from its first section ' +
      'heading onward is sent so that it can be divided into entries for you to confirm.',
  },
  {
    heading: 'What is sent outside Kenya.',
    summary: 'Text for the AI model, and traffic through Cloudflare. Your saved data stays on the server.',
    text:
      'The text described above goes to Fireworks AI, and every page you load and every message you send passes through ' +
      'Cloudflare, which protects the platform and carries the traffic. Both are outside Kenya. If you choose to sign in with ' +
      'Google, Google, also outside Kenya, learns that you signed in to this platform and confirms your email address and name to ' +
      'it; nothing you do here is sent to Google. Your saved profile, ' +
      "conversations and account stay on the platform's own server. The Data Protection Act, 2019 allows personal data to " +
      'be sent outside Kenya only with safeguards (section 48) and with your consent (section 49). The safeguards here are ' +
      "the masking described above, that your name is never sent, and the provider's terms quoted above. By agreeing " +
      'below you consent to this transfer. If you do not agree, do not create an account; you can withdraw later and ' +
      'have your data deleted, and you may complain to the Office of the Data Protection Commissioner of Kenya.',
  },
  {
    heading: 'Email.',
    summary: 'Your address goes to an email service, only to reach you about your account.',
    text:
      'Your email address is passed to an email delivery service (Resend) only to send you the codes that prove the address is ' +
      'yours when you create your account or choose a new password, and messages about your account. Nothing else about you is sent to it.',
  },
  {
    heading: 'How it is used.',
    summary: 'Only to guide you. Never to train a model.',
    text:
      'Only to give you career guidance. It is never used to train any model, by this platform or, on the terms ' +
      'above, by Fireworks. Only anonymised results (usability scores, technical measurements and de-identified feedback) ' +
      'are reported. What the assistant remembers is used only to greet you when you return and to help it answer you: ' +
      'it is added to what the language model reads, and a conversation that has ended is read by the language model, ' +
      'like your questions, to write its summary and its suggestions. A conversation in which you said something ' +
      'suggesting you might be in danger is not read for this. Your picture, with your interest check result and the lines you ' +
      'keep, is used to choose the next question of the interest check and, with your answers to it, is read by the language model to ' +
      'write the later questions of the check for you; it is also used to list careers for you and say why each one is listed, and ' +
      'is read by the language model when it answers you. An answer in your own words that suggests you might be in danger is ' +
      'not sent to it. Your record is used to lay out the CVs you make, to suggest projects that build on it, to ask you about ' +
      'your projects in interview practice, and to say what a career would take.',
  },
  {
    heading: 'How long it is kept.',
    summary: 'Until you delete it, or until the project ends.',
    text:
      "Until you withdraw, and for everyone until after the project's final defence, when it is deleted " +
      "[retention terms awaiting the supervisor's confirmation]. What the assistant remembers is kept until you delete " +
      'it or switch memory off, and otherwise for as long as the rest of your data; of the careers you looked at, only ' +
      'the last five are kept. If you delete your account, it is locked at once and deleted, with everything in it, 14 days ' +
      'later; until then you can sign in to restore it. Copies of the database, made on the same server before each update, are ' +
      'kept for 30 days and then deleted, so your data can remain in such a copy for up to 30 days after it is deleted.',
  },
  {
    heading: 'Withdrawing.',
    summary: 'Delete your account in Settings at any time.',
    text:
      'You may withdraw at any time by deleting your account in Settings, which you reach from your You screen; it is then deleted as described above. ' +
      'You do not need to withdraw to delete what the assistant remembers, a conversation or anything else you saved: each can ' +
      'be deleted on its own. Withdrawing deletes everything, your summaries included.',
  },
]

// Added after VERSION 8, in the redesign (Decision 131; design-system.md §26): a short summary above the statement, so that a student can see
// the shape of what they are agreeing to before reading it. It is not the statement and says so: nothing in CONSENT_SECTIONS changed, so
// User.CONSENT_VERSION was 8 then. Each point restates a sentence the statement makes (the store, Fireworks AI and the masking, no training, the
// 14 and 30 days); a test holds each to its source. Muiyuro read and approved the wording on 2026-11-09.
export const CONSENT_SUMMARY_TITLE = 'In short'
// Four points with an icon and a title each, as Muiyuro's review page draws them (Decision 140). The sentences restate the statement; the
// titles are names for the layout. `icon` names the icon the component draws (server, globe, ban, trash).
export const CONSENT_SUMMARY_POINTS = [
  {
    icon: 'server',
    title: 'What we keep',
    text: 'Your email, profile, conversations, CVs and what the assistant remembers, on one server.',
  },
  {
    icon: 'globe',
    title: 'What leaves Kenya',
    text: 'Your questions go to an AI service (Fireworks AI) with contact details hidden and never your name.',
  },
  { icon: 'ban', title: 'No training', text: 'Your data is never used to train any model.' },
  {
    icon: 'trash',
    title: 'You can leave',
    text: 'Delete your account in Settings at any time. It is gone 14 days later; database copies can keep it up to 30 days more.',
  },
]
export const CONSENT_SUMMARY_NOTE =
  'A summary to help you read. What you agree to is the full statement below.'

// The sentence beside the box on "Create an account" (Sprint 8E.8; Decision 134, as Decision 140 changed it): the statement is one press
// away, in full, on a page of its own that anyone can read (`/consent`). `CONSENT_LINK` is the part that is the link.
export const CONSENT_SENTENCE_BEFORE = 'I have read '
export const CONSENT_LINK = 'the consent statement'
/** Where the full statement is read without signing in: the address Google's consent screen links to as the privacy policy and the terms. */
export const CONSENT_PAGE = '/consent'
export const CONSENT_SENTENCE_AFTER = ' and agree to my data being stored and used as it describes.'

export const CONSENT_CHECKBOX_LABEL =
  'I have read this statement and agree to my data being stored and used as described.'
/** Said under the box when "Agree and continue" is pressed without it ticked (T-03: the button stays enabled and says what it needs). */
export const CONSENT_NEEDED = 'Tick the box to say you agree first.'

// What each bracketed marker in the text is waiting for. One entry per marker.
export const CONSENT_OPEN_POINTS = [
  'The server location (Decision 34(c) requires the statement to say where the machine is).',
  "The supervisor's confirmation of the retention terms (DR-08).",
]
