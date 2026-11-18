import { BriefcaseBusiness, CircleUser, FileText, Handshake, MessageCircle } from 'lucide-react'
import { matchPath } from 'react-router'

// The student's addresses and what the shell knows about each (Sprint 8C.4, layer 5; ui-redesign-triage.md §4 choice 1; design-system.md
// §19). The addresses follow the five tabs, and the old ones redirect (App.jsx), so a saved link or an old message still arrives (IA-09).

/** The five areas, in the tab bar's and the sidebar's order (T-01; design-system.md §6 gives the icons). */
export const TABS = [
  { label: 'Assistant', path: '/assistant', icon: MessageCircle },
  { label: 'Careers', path: '/careers', icon: BriefcaseBusiness },
  { label: 'CV', path: '/cv', icon: FileText },
  { label: 'Interview', path: '/interview', icon: Handshake },
  { label: 'You', path: '/you', icon: CircleUser, avatar: true },
]

/** The four areas the sidebar lists; the fifth tab, the student, is the sidebar's foot (Sprint 8E.1; second-redesign-plan.md). */
export const AREAS = TABS.filter((tab) => !tab.avatar)

export const ASSISTANT = '/assistant'
export const CAREERS = '/careers'
export const INTERESTS = '/careers/interests'
export const CV = '/cv'
// My record moved from the CV tab to You (Sprint 8E.4); the CV tab's second section is My CVs
export const RECORD = '/you/record'
export const STORIES = '/you/stories'
export const MY_CVS = '/cv/mine'
export const INTERVIEW = '/interview'
export const PROFILE = '/you'
export const SETTINGS = '/settings'
export const ABOUT_YOU = '/you/about'
export const WORK_I_WANT = '/you/work'

/** The CV tab's two sections (T-04; Decision 111; Sprint 8E.4): coaching a CV, and the CVs made from the record. */
export const CV_SECTIONS = [
  { to: CV, label: 'Coaching' },
  { to: MY_CVS, label: 'My CVs' },
]

export const conversationPath = (conversationId) => `${ASSISTANT}/${conversationId}`
/** A catalogue career's detail on Careers (Decision 148), and a direction's, by its place (from 1) in the student's current directions. */
export const careerPath = (careerId) => `${CAREERS}/${encodeURIComponent(careerId)}`
export const directionPath = (position) => `${CAREERS}/beyond/${position}`
export const coachingRunPath = (coachingRunId) => `${CV}/${coachingRunId}`
export const cvVersionPath = (versionId) => `${CV}/versions/${versionId}`
export const interviewPath = (sessionId) => `${INTERVIEW}/${sessionId}`

/**
 * The product's name, written once for the screens (the brand line, the sidebar's head), and the same word as the short form every page
 * carries in its tab's title ("Careers · TunzaCV"). Muiyuro chose it on 2026-11-06 (Decision 129); the other places it stands are the
 * backend's `AccountMailer` (the emails) and `index.html` (the page's own title).
 */
export const PRODUCT_NAME = 'TunzaCV'
export const SITE_NAME = 'TunzaCV'

/**
 * What the shell knows of each screen: its title (the tab's title, and the top bar's words on a phone), the area it belongs to (the
 * tab that shows as current), where its back arrow goes (none for a top-level screen; `'history'` for a reference page that goes back to
 * wherever the student came from) and whether it fills the screen and pins something to its foot (the assistant's composer). Order
 * matters: the first pattern that matches is the page.
 */
export const PAGES = [
  { path: `${ASSISTANT}/:conversationId?`, title: 'Assistant', area: ASSISTANT, pinned: true },
  { path: '/sources', title: 'Sources and credits', area: ASSISTANT, back: 'history', backTo: ASSISTANT },
  { path: CAREERS, title: 'Careers', area: CAREERS, screen: CAREERS },
  // opened from the Careers tab or from a conversation: its arrow goes back to whichever it came from, and to Careers when opened directly
  { path: INTERESTS, title: 'Interest check', area: CAREERS, back: 'history', backTo: CAREERS },
  // Decision 148: a career's detail and a direction's, at addresses of their own, over the list (a sheet) or beside it (a panel). They are
  // the Careers screen still (`screen`): the bar stays the root's, and moving between them neither scrolls the list nor moves focus to its
  // heading. After the interest check, so that `/careers/interests` is never read as a career.
  { path: `${CAREERS}/beyond/:position`, title: 'Careers', area: CAREERS, root: true, screen: CAREERS },
  { path: `${CAREERS}/:careerId`, title: 'Careers', area: CAREERS, root: true, screen: CAREERS },
  { path: CV, title: 'CV', area: CV },
  { path: MY_CVS, title: 'My CVs', area: CV, root: true },
  { path: `${CV}/versions/:versionId`, title: 'CV version', area: CV, back: MY_CVS },
  { path: `${CV}/:coachingRunId`, title: 'Coaching', area: CV, back: CV },
  { path: INTERVIEW, title: 'Interview', area: INTERVIEW },
  { path: `${INTERVIEW}/earlier/:conversationId`, title: 'Earlier practice', area: INTERVIEW, back: INTERVIEW },
  { path: `${INTERVIEW}/:sessionId`, title: 'Practice session', area: INTERVIEW, back: INTERVIEW },
  { path: PROFILE, title: 'You', area: PROFILE },
  { path: ABOUT_YOU, title: 'Skills, interests, courses', area: PROFILE, back: PROFILE },
  { path: WORK_I_WANT, title: 'The work I want', area: PROFILE, back: PROFILE },
  { path: `${PROFILE}/limits`, title: 'Limits on your plans', area: PROFILE, back: PROFILE },
  { path: RECORD, title: 'My record', area: PROFILE, back: PROFILE },
  { path: STORIES, title: 'Stories', area: PROFILE, back: PROFILE },
  { path: `${PROFILE}/interests`, title: 'Interest check', area: PROFILE, back: PROFILE },
  // reached from the You hub and from Settings: its arrow goes back to wherever the student came from
  { path: `${SETTINGS}/memory`, title: 'Memory', area: PROFILE, back: 'history', backTo: PROFILE },
  { path: `${SETTINGS}/account`, title: 'Account', area: PROFILE, back: SETTINGS },
  { path: `${SETTINGS}/appearance`, title: 'Appearance', area: PROFILE, back: SETTINGS },
  { path: `${SETTINGS}/devices`, title: 'Signed-in devices', area: PROFILE, back: SETTINGS },
  { path: `${SETTINGS}/consent`, title: 'Consent statement', area: PROFILE, back: SETTINGS },
  { path: `${SETTINGS}/data`, title: 'Download my data', area: PROFILE, back: SETTINGS },
  { path: `${SETTINGS}/delete`, title: 'Delete my account', area: PROFILE, back: SETTINGS },
  { path: `${SETTINGS}/about`, title: 'TunzaCV', area: PROFILE, back: SETTINGS },
  // a page of the Profile area, reached from the Profile and the sidebar's foot (design-system.md §24); not a sixth tab
  { path: SETTINGS, title: 'Settings', area: PROFILE, back: PROFILE },
]

/** An address nothing answers (T-17: "Page not found", with a way home). */
export const NOT_FOUND = { title: 'Page not found', area: null, back: ASSISTANT }

/** Whether a page is one of the five areas' own screens (the root header) and not a screen pushed from one (the pushed header with Back). */
export const isRoot = (page) =>
  page.root === true || (page.back === undefined && page.area === page.path) || page.path === `${ASSISTANT}/:conversationId?`

/** The page an address is, or the not-found page. */
export function pageFor(pathname) {
  return PAGES.find((page) => matchPath({ path: page.path, end: true }, pathname)) ?? NOT_FOUND
}

/** The title of the page behind a back arrow, for its accessible name ("Back to CV"). */
export function titleOf(path) {
  const page = pageFor(path)
  return page === NOT_FOUND ? 'the previous screen' : page.title
}
