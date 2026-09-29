// The consent statement shown at registration (DR-06; FR-12 rule 4; Decision 41(c); Decision 53, D9).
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
      'interview-practice sessions. A CV file you upload is read and not kept.',
  },
  {
    heading: 'Where it is kept.',
    text:
      "On one server under the researcher's control [location to be stated before the evaluation]. It is " +
      'never placed in any code or document repository and never backed up anywhere else.',
  },
  {
    heading: 'Who can see it.',
    text: "You, and the platform's administrator.",
  },
  {
    heading: 'How answers are produced.',
    text:
      'By a language model running on that same server. Your questions and profile are not sent to any ' +
      'outside AI service.',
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
      'Only to give you career guidance. It is never used to train any model. Only anonymised results ' +
      '(usability scores, technical measurements and de-identified feedback) are reported.',
  },
  {
    heading: 'How long it is kept.',
    text:
      "Until you withdraw, and for everyone until after the project's final defence, when it is deleted " +
      "[retention terms awaiting the supervisor's confirmation].",
  },
  {
    heading: 'Withdrawing.',
    text:
      'You may withdraw at any time and have your data deleted [how to withdraw to be stated before the ' +
      'evaluation].',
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
