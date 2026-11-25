// The words of the landing page at `/` for a visitor who is not signed in (Decision 159; v2 plan §6.24; Sprint LA). Written by Opus 5.5
// in Sprint LA and approved by Muiyuro before use; Sprint LB uses them as they are. Every claim here is true of the platform guide
// (datasets/knowledge-base/documents/platform-guide.md) as of knowledge base 0.50.0; the guide section it rests on is named beside each
// group, so a change to the platform that makes a line false can be traced here. The one line the guide does not hold is "Free to use"
// (§6.24's trust section asks for it; no part of the platform charges a student).
//
// Changed on 25 November 2026, for the page's second release, and approved by Muiyuro in the session that designed it (the preview he approved is
// described in Decision 159's addendum): the hero's text is cut to its first sentence, because the four parts below it say the rest; the paragraph under
// the film's heading is gone, and the film's 11 numbered captions are now its four chapters, with Muiyuro's own fine print under them (the end card's
// caption is in that fine print); the footer keeps only "Privacy and terms". No other line of the page was reworded.
//
// Left out on purpose (§6.24): testimonials, counts of students or universities, logos, percentages or accuracy claims, "AI-powered"
// filler, and any feature the platform does not have. Never "fit" or "match" (FR-04's non-outputs; the guide's own wording is "close to
// what you told the platform"), never "the language model" (design-system.md §9: an internal name; "the platform's AI" is the screen's
// word), no exclamation marks, British English, sentence case, digits for numbers.
//
// No absolute address is written here (source-rules.test.js refuses one in src/): the canonical link and the Open Graph image's absolute
// URL belong in index.html, built from the site's address there.

/** The product's name, exactly as Google Auth Platform's Branding has it (§6.24: do not cause a change to Branding). */
export const PRODUCT = 'TunzaCV'

// ——— Search and sharing (index.html; §6.24 "Search and sharing") ———

/** The page title, as §6.24 fixes it. */
export const PAGE_TITLE = 'TunzaCV: career guidance for Kenyan university students'
/** The meta description, about 150 characters so search results do not cut it. */
export const PAGE_DESCRIPTION =
  'Find work you would enjoy, see careers close to what you told it, coach your CV for a real job and practise the interview. For university students in Kenya.'
export const OG_TITLE = 'TunzaCV: career guidance for Kenyan university students'
export const OG_DESCRIPTION =
  'Work out the kind of work you would enjoy, then coach your CV and practise the interview for it. A careers service for university students in Kenya.'
/** The Open Graph image's alternative text (og:image:alt, twitter:image:alt). */
export const OG_IMAGE_ALT = 'TunzaCV, career guidance for Kenyan university students, beside an illustrated study desk by a window.'

// ——— 1. Hero (guide: "What this platform is") ———

export const HERO_HEADING = 'Find your direction, then get ready for it.'
export const HERO_BODY = 'TunzaCV is a careers service for university students in Kenya.'
export const CREATE_ACCOUNT = 'Create account'
export const SIGN_IN = 'Sign in'
/** The hero visual's alternative text. */
export const HERO_IMAGE_ALT = 'An illustrated student reading a phone at a desk by an open window in the evening.'

// ——— 2. The problem (guide: "What the assistant can and cannot answer"; "Where to start") ———

export const PROBLEM_HEADING = 'Where most students start'
export const PROBLEM_LINES = [
  'It is 10 p.m., the attachment form is due on Friday, and there is no one to ask.',
  'Most career advice you find online was written for somewhere else.',
  'You are not sure what you want, so you do not know where to begin.',
]

// ——— 3. The demo film (§6.24 "The demo") ———

export const DEMO_HEADING = 'See it in under a minute'
export const DEMO_PLAY = 'Play the film'
export const DEMO_PAUSE = 'Pause the film'
/** The film's four chapters in its order (the shot list is in frontend/landing-source/README.md), each with its captions: the film has no sound, so the page offers its words as text. */
export const DEMO_CHAPTERS_LABEL = 'The film’s four chapters'
export const DEMO_CHAPTERS = [
  {
    id: 'direction',
    name: 'Direction',
    captions: [
      'Not sure what you want yet?',
      'Short questions about kinds of work, written for students in Kenya.',
      'See what your answers say. Keep only what sounds like you.',
    ],
  },
  {
    id: 'careers',
    name: 'Careers',
    captions: [
      'Careers close to what you told it.',
      'What the work involves, and how people enter it in Kenya.',
      'Directions beyond its own list, clearly marked.',
    ],
  },
  {
    id: 'cv',
    name: 'CV',
    captions: ['Coach your CV against a real job description.', 'See what is missing, and a project that would show it.'],
  },
  {
    id: 'interview',
    name: 'Interview',
    captions: ['Practise the interview the way your field asks.', 'See which points you covered, and what a strong answer adds.'],
  },
]
/** The card the film ends on, which is said in the fine print under it. */
export const DEMO_END_CARD = 'TunzaCV. Career guidance for Kenyan university students.'
/** Under the chapters: that the film has no sound, and what is real in it and what is not (Decision 159(c) and its recorded deviation). */
export const DEMO_FINE_PRINT = `The film has no sound, and the captions above are its words. Every screen in it is the platform itself, on a real student’s account shown with their permission; the CV and the job advert in it are invented, and the drawings between screens are illustrations. It ends on a card that reads: ${DEMO_END_CARD}`
/** The poster's alternative text, before the film plays. */
export const DEMO_POSTER_ALT = 'The first frame of the film: an illustrated student reading a phone at a desk in the evening.'

// ——— 4. What it does (guide: "The interest check"; "Career recommendations"; "CV coaching"; "Interview practice"; "The careers assistant") ———

export const FEATURES_HEADING = 'What it does'
export const FEATURES = [
  {
    id: 'direction',
    title: 'Find your direction',
    lines: [
      'Answer short questions about kinds of work, written for students in Kenya, from looking after dairy cows to helping a women’s group set up a savings chama.',
      'At the end you see what your answers say, line by line, and keep only the lines that sound like you.',
    ],
    imageAlt: 'An illustration of a path that divides into several, with a sprout growing where it splits.',
    screenAlt: 'A real screen of the platform: what your answers say, with Keep all and Save and finish.',
  },
  {
    id: 'careers',
    title: 'Careers close to what you told it',
    lines: [
      'Careers ranked from your programme, your skills and the work you want, each with what the work involves and how people usually enter it in Kenya.',
      'No scores or percentages: each one says what it shares with the work you want. It can also suggest directions beyond its own list, clearly marked.',
    ],
    imageAlt: 'An illustration of career cards laid out on a table, one picked up.',
    screenAlt: 'A real screen of the platform: the careers for you, each with what it shares with the work you want.',
  },
  {
    id: 'cv',
    title: 'A CV coached for the job you want',
    lines: [
      'Upload your CV, or build one from your record, and coach it against a real job description or a career.',
      'See what the job asks for, what your CV shows of each, and projects built on what you already have that would show what is missing.',
    ],
    imageAlt: 'An illustration of a CV page with some lines ticked and a blank card laid beside it for a new section.',
    screenAlt: 'A real screen of the platform: what your CV shows of each requirement the job asks for.',
  },
  {
    id: 'interview',
    title: 'Interview practice with feedback',
    lines: [
      'Questions asked the way your field interviews: a clinical scenario for a nurse, a technical question for a developer, a panel’s question for a public service job.',
      'After each answer, see which points you covered and which a strong answer would add. It never writes your answer for you.',
    ],
    imageAlt: 'An illustration of two chairs facing each other across a small table, with a notebook open.',
    screenAlt: 'A real screen of the platform: interview feedback with four points covered and one to add.',
  },
]
/** Under the four parts: the assistant is in each of them. */
export const FEATURES_ASSISTANT =
  'The assistant runs through all four. Ask it about careers, courses, attachments or your first months in a job, and it answers from the platform’s checked knowledge base first.'

// ——— 5. How it works (guide: "Your account"; "Setting up your profile in a conversation"; "Where to start") ———

export const STEPS_HEADING = 'How it works'
export const STEPS = [
  { title: 'Create an account', body: 'With your email and a six-digit code, or with Google.' },
  { title: 'Tell it about you', body: 'Your programme, your skills and what you enjoy, in a short form or a few questions from the assistant.' },
  { title: 'Act on what it shows', body: 'Open a career, coach your CV for it, then practise the interview.' },
]

// ——— 6. Trust (guide: "What the assistant can and cannot answer"; "Your data and privacy"; "Your account") ———

export const TRUST_HEADING = 'Clear about what it does with you'
export const TRUST = [
  {
    id: 'free',
    title: 'Free to use',
    body: 'There is nothing to pay to use any part of it.',
  },
  {
    id: 'sources',
    title: 'Kenyan facts come with a source',
    body: 'It never states a Kenyan fee, entry requirement or figure about pay unless a source it found says so, and it shows you the source.',
  },
  {
    id: 'data',
    title: 'Your data, explained before you start',
    body: 'Your name is never sent to the platform’s AI, and nothing you share is used to train any model. The consent statement sets out what is kept and what leaves Kenya, and you can read it before you sign up.',
    link: { label: 'Read the consent statement', to: '/consent' },
  },
  {
    id: 'control',
    title: 'Download it or delete it',
    body: 'Download a copy of everything kept about you at any time. Delete your account and it is removed after 14 days; backup copies go within 30 days after that.',
  },
]

/** Under the hero's button: three of the trust lines' own titles, so the facts a student weighs are on the first screen in the words of the part below. */
export const HERO_FACTS = ['free', 'sources', 'control'].map((id) => TRUST.find((item) => item.id === id).title)

// ——— 7. FAQ (each answer is the guide's; the section it comes from is named) ———

export const FAQ_HEADING = 'Questions'
export const FAQ = [
  {
    // "What this platform is"; "Your account"
    q: 'Who is it for?',
    a: 'University students in Kenya, in any field. You can sign up with any email address, or with Google.',
  },
  {
    // "What this platform is"; "How recommendations are made"
    q: 'Does it decide my career for me?',
    a: 'No. It gives information and practice. It shows no scores, percentages or verdicts on your chances, and it does not replace a careers adviser or counsellor.',
  },
  {
    // "What the assistant can and cannot answer"; "Where the information comes from"
    q: 'Where do its answers come from?',
    a: 'From a checked knowledge base first, including Kenyan sources such as the Kenya National Qualifications Framework. When that does not cover your question, it searches trusted websites, Kenyan government bodies and universities first, and marks those answers "From the web" with each page listed. Some guidance comes from the UK and elsewhere, and it says so.',
  },
  {
    // "Your record and building a CV"; "Will interview practice write my answer for me?"
    q: 'Will it write my CV or my interview answers for me?',
    a: 'No. It coaches your CV and can reword your own lines, but it never writes your education, work history, qualifications or dates. In interview practice it shows what a strong answer covers, and on request it rewrites your own answer more strongly.',
  },
  {
    // "Your data and privacy"
    q: 'What happens to what I tell it?',
    a: 'It is kept on one server under the researcher’s control and seen only by you and the platform’s administrator. To answer you, your questions and profile are sent to an AI model hosted outside Kenya, without your name and with contact details hidden first. The consent statement has the full detail.',
  },
  {
    // "Moving around the platform"
    q: 'Does it work on my phone?',
    a: 'Yes. On a phone you can add TunzaCV to your home screen from the browser’s menu, and it opens like an app. It works only while you are online.',
  },
]

// ——— 8. Closing call ———

export const CLOSING_HEADING = 'Start with a few questions'
export const CLOSING_BODY = 'Create an account, and the assistant will help you set up your profile in a short conversation.'

// ——— 9. Footer (guide: "What this platform is"; §6.24: /consent linked as the privacy policy and the terms) ———

export const FOOTER_ABOUT = 'A careers service for university students in Kenya, built as a final-year research project at Strathmore University.'
export const FOOTER_PRIVACY = 'Privacy and terms'
