import { Gauge, LayoutDashboard, LibraryBig, ScrollText, Users } from 'lucide-react'
import { matchPath } from 'react-router'

// The administrator's addresses and what the admin shell knows about each (Decision 154's console, redesigned; design-system.md §19 for the
// shell it follows). Five areas, one tab or sidebar row each: the tab bar never overflows (tab-bars.md › Best practices: "Avoid overflow
// tabs"). A sixth and seventh screen are pushed from an area and show Back: Look up a person from Accounts, and the two halves of Content
// (what students need, and the careers and knowledge base) share one tab.

export const ADMIN = '/admin'
export const ADMIN_ACCOUNTS = '/admin/accounts'
export const ADMIN_PERSON = '/admin/personal-data'
export const ADMIN_USAGE = '/admin/usage'
export const ADMIN_GAPS = '/admin/gaps'
export const ADMIN_CAREERS = '/admin/careers'
export const ADMIN_ACTIONS = '/admin/actions'

/** The five areas, in the tab bar's and the sidebar's order. `path` is the address the tab opens; `owns` are the other addresses inside it. */
export const ADMIN_AREAS = [
  { label: 'Overview', path: ADMIN, icon: LayoutDashboard, exact: true },
  { label: 'Accounts', path: ADMIN_ACCOUNTS, icon: Users, owns: [ADMIN_PERSON] },
  { label: 'Usage', path: ADMIN_USAGE, icon: Gauge },
  { label: 'Content', path: ADMIN_GAPS, icon: LibraryBig, owns: [ADMIN_CAREERS] },
  { label: 'Activity', path: ADMIN_ACTIONS, icon: ScrollText },
]

/** The two halves of Content, drawn as the same segmented switch on both (as the student's CV tab draws its two sections). */
export const CONTENT_SECTIONS = [
  { to: ADMIN_GAPS, label: 'What students need' },
  { to: ADMIN_CAREERS, label: 'Careers and knowledge base' },
]

const PAGES = [
  { path: ADMIN, title: 'Overview', area: ADMIN },
  { path: ADMIN_ACCOUNTS, title: 'Accounts', area: ADMIN_ACCOUNTS },
  { path: ADMIN_PERSON, title: 'Look up a person', area: ADMIN_ACCOUNTS, back: ADMIN_ACCOUNTS, backLabel: 'Accounts' },
  { path: ADMIN_USAGE, title: 'Usage', area: ADMIN_USAGE },
  { path: ADMIN_GAPS, title: 'What students need', area: ADMIN_GAPS },
  { path: ADMIN_CAREERS, title: 'Careers and knowledge base', area: ADMIN_GAPS },
  { path: ADMIN_ACTIONS, title: 'Activity', area: ADMIN_ACTIONS },
]

/** What the shell knows of an address: its title, the area it belongs to, and, for a pushed screen, where Back goes. */
export function adminPageFor(pathname) {
  const found = PAGES.find((page) => matchPath({ path: page.path, end: true }, pathname)) ?? PAGES[0]
  return { ...found, root: found.back === undefined }
}

export const ADMIN_SITE = 'TunzaCV administrator'
