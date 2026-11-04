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
// A DRAFT, built now and refactored after the supervisor's Friday review (Decision 41(c)). Every sentence
// comes from a project file (the source is named in the specification's D9); nothing is invented. Where the
// files do not say, the text carries a bracketed marker instead of a guess, and the marker is listed in
// CONSENT_OPEN_POINTS so a test keeps the two in step. Replace a marker and its list entry together, and
// register evaluation participants only once the list is empty (a test cannot enforce that; the AI-use log
// and conformance item #28 to #30 track it).

export const CONSENT_TITLE = 'Before you create an account'

export const CONSENT_INTRO =
  'This platform is part of a final-year research project at Strathmore University.'

export const CONSENT_SECTIONS = [
  {
    heading: 'What we store.',
    text:
      'Your email address, and the time you accepted this statement. Your password, stored only in a form ' +
      'that cannot be turned back into the password. The profile you write: skills, interests, course history ' +
      'and the route preferences you tick. Your conversations with the careers assistant, together with a ' +
      'record of which passages each answer was based on. As further parts of the platform open, your career ' +
      'recommendations, the text of CVs you submit for review with the feedback given, and your ' +
      'interview-practice sessions. A CV file you upload is read and not kept. What the assistant remembers about you, so ' +
      'it can pick up where you left off: the careers you looked at, that you reviewed a CV or practised an interview for ' +
      'a career, anything you ask it to remember, and things it suggests from a conversation once it has ended (a goal, ' +
      'an interest, a strength, a limit on your plans, a worry about your career, a decision, your progress, or an ' +
      'experience you could use in an interview). A suggestion is kept only if you press Keep, and is not used until ' +
      'then. You can see all of this on your Profile screen, change or delete any of it, or switch memory off; switching ' +
      'it off deletes it. The assistant also writes a short summary of each conversation, so it can follow what you have ' +
      'discussed and greet you when you return; the summary is kept with that conversation. If you take the interest check, the ' +
      'date you took it, the kinds of interest it leaned towards, and the lines you choose to keep about the work you would ' +
      'enjoy or would rather avoid, not your answer to any question. A picture of the work you want and would rather avoid, ' +
      'and of the skills and experience you bring, read from what you save on your profile, keep from a conversation, keep ' +
      'from the interest check or mark on a career, with the words each part came from. You can see or delete all of this on ' +
      'your Profile screen; taking the check again replaces its result and lines.',
  },
  {
    heading: 'Where it is kept.',
    text:
      "On one server under the researcher's control [location to be stated before the evaluation]. It is " +
      'never placed in any code or document repository and never backed up anywhere else.',
  },
  {
    heading: 'Who can see it.',
    text: "You, and the platform's administrator. The services named below see only the text they are sent.",
  },
  {
    heading: 'How answers are produced.',
    text:
      'By a language model hosted by Fireworks AI, a service outside Kenya. Your questions, your profile, the text of ' +
      'a CV you submit, what it remembers about you, your interest check result and the lines you kept, and any answer you ' +
      'write in your own words during the interest check, are sent to it so that it can write the answer, and so that it ' +
      'can read what you saved or kept into your picture. Before anything is sent, email addresses, phone ' +
      'numbers, identity numbers and the contact lines of a CV are replaced with a marker, and your name is never sent. ' +
      "On 26 October 2026 Fireworks' published terms said that on the models this platform uses it keeps no prompt and no " +
      'answer by default, holds data in short-lived memory for a few minutes to answer faster, and logs only counts and ' +
      'timings. This platform claims nothing beyond what they say. The assistant may also search trusted websites for ' +
      'something the checked sources do not cover; if it does, only a short search query, written without your personal ' +
      'details, is sent to a web-search service.',
  },
  {
    heading: 'What is sent outside Kenya.',
    text:
      'The text described above goes to Fireworks AI, and every page you load and every message you send passes through ' +
      'Cloudflare, which protects the platform and carries the traffic. Both are outside Kenya. Your saved profile, ' +
      "conversations and account stay on the platform's own server. The Data Protection Act, 2019 allows personal data to " +
      'be sent outside Kenya only with safeguards (section 48) and with your consent (section 49). The safeguards here are ' +
      "the masking described above, that your name is never sent, and the provider's terms quoted above. By agreeing " +
      'below you consent to this transfer. If you do not agree, do not create an account; you can withdraw later and ' +
      'have your data deleted, and you may complain to the Office of the Data Protection Commissioner of Kenya.',
  },
  {
    heading: 'Email.',
    text:
      'Your email address is passed to an email delivery service (Resend) only to send you links for setting ' +
      'or resetting your password. Nothing else about you is sent to it.',
  },
  {
    heading: 'How it is used.',
    text:
      'Only to give you career guidance. It is never used to train any model, by this platform or, on the terms ' +
      'above, by Fireworks. Only anonymised results (usability scores, technical measurements and de-identified feedback) ' +
      'are reported. What the assistant remembers is used only to greet you when you return and to help it answer you: ' +
      'it is added to what the language model reads, and a conversation that has ended is read by the language model, ' +
      'like your questions, to write its summary and its suggestions. A conversation in which you said something ' +
      'suggesting you might be in danger is not read for this. Your picture, with your interest check result and the lines you ' +
      'keep, is used to choose the next question of the interest check, to list careers for you and say why each one is listed, and ' +
      'is read by the language model when it answers you. An answer in your own words that suggests you might be in danger is ' +
      'not sent to it.',
  },
  {
    heading: 'How long it is kept.',
    text:
      "Until you withdraw, and for everyone until after the project's final defence, when it is deleted " +
      "[retention terms awaiting the supervisor's confirmation]. What the assistant remembers is kept until you delete " +
      'it or switch memory off, and otherwise for as long as the rest of your data; of the careers you looked at, only ' +
      'the last five are kept.',
  },
  {
    heading: 'Withdrawing.',
    text:
      'You may withdraw at any time and have your data deleted [how to withdraw to be stated before the ' +
      'evaluation]. You do not need to withdraw to delete what the assistant remembers. Withdrawing deletes it, and ' +
      'your summaries, with everything else.',
  },
]

export const CONSENT_CHECKBOX_LABEL =
  'I have read this statement and agree to my data being stored and used as described.'

// What each bracketed marker in the text is waiting for. One entry per marker.
export const CONSENT_OPEN_POINTS = [
  'The server location (Decision 34(c) requires the statement to say where the machine is).',
  "The supervisor's confirmation of the retention terms (DR-08).",
  'A contact route for withdrawing.',
]
