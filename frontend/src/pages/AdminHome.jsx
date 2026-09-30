import { LogOut, ShieldCheck } from 'lucide-react'

import { useAuth } from '../auth/AuthContext.jsx'
import { NOT_AVAILABLE_YET, PublicPage, TextLink, cardClass } from '../components/ui.jsx'

// The administrator's landing page (screen S5 as changed by Decision 55). Decision 54 gives the administrator
// screens for the existing use cases UC-07 to UC-10. Accounts and Personal data are built (task 5.12) and link
// to their screens; the careers screen belongs to Sprint 2, so it stays "Not available yet", the same pattern
// as the student modules (Decision 52(b)). Nothing here shows any data.
export const ADMIN_INTRO = 'Administrator functions are being built in stages. These are the ones planned.'

export const ADMIN_SECTIONS = [
  {
    title: 'Accounts',
    description: 'See who can sign in, create a student account, and deactivate or reactivate one.',
    path: '/admin/accounts',
  },
  {
    title: 'Personal data',
    description: "Delete one person's data, or all students' data.",
    path: '/admin/personal-data',
  },
  {
    title: 'Careers data and knowledge base',
    description: 'See the current versions and re-import them from the repository copy.',
  },
]

export function AdminHome() {
  const { signOut } = useAuth()
  return (
    <PublicPage wide>
      <section className={cardClass}>
        <h1 className="flex items-center gap-2 text-3xl">
          <ShieldCheck aria-hidden="true" className="size-8 text-primary" />
          Signed in as an administrator
        </h1>
        <p className="text-muted-ink">{ADMIN_INTRO}</p>
        <ul className="flex flex-col divide-y divide-border-tint border-y border-border-tint">
          {ADMIN_SECTIONS.map((section) =>
            section.path ? (
              <li key={section.title} className="flex flex-col gap-2 py-4">
                <span className="font-heading text-xl">
                  <TextLink to={section.path}>{section.title}</TextLink>
                </span>
                <span className="text-muted-ink">{section.description}</span>
              </li>
            ) : (
              <li key={section.title} aria-disabled="true" className="flex flex-col gap-2 py-4">
                <span className="font-heading text-xl font-semibold text-muted-ink">{section.title}</span>
                <span className="text-muted-ink">{section.description}</span>
                <span className="text-sm font-semibold text-muted-ink">{NOT_AVAILABLE_YET}</span>
              </li>
            ),
          )}
        </ul>
        <button
          type="button"
          onClick={() => signOut()}
          className="flex items-center gap-2 self-start rounded-lg border border-primary px-4 py-2 text-ink transition duration-200 hover:bg-muted-bg"
        >
          <LogOut aria-hidden="true" className="size-5 text-primary" />
          Sign out
        </button>
      </section>
    </PublicPage>
  )
}
