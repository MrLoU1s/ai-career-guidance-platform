import { LogOut, ShieldCheck } from 'lucide-react'

import { useAuth } from '../auth/AuthContext.jsx'
import { NOT_AVAILABLE_YET, PublicPage, cardClass } from '../components/ui.jsx'

// The administrator's landing page (screen S5). Decision 54 gives the administrator screens for the existing
// use cases UC-07 to UC-10; until they are built (task 5.12, and Sprint 2 for the careers screen) each is
// listed here as "Not available yet", the same pattern as the student modules (Decision 52(b)). Nothing here
// links anywhere or shows any data.
export const ADMIN_INTRO = 'Administrator functions are being built in stages. These are the ones planned.'

export const ADMIN_SECTIONS = [
  { title: 'Accounts', description: 'Create student accounts, and deactivate or reactivate them.' },
  { title: 'Personal data', description: "Delete one user's personal data, or purge all participants' data." },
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
          {ADMIN_SECTIONS.map((section) => (
            <li key={section.title} aria-disabled="true" className="flex flex-col gap-2 py-4">
              <span className="font-heading text-xl font-semibold text-muted-ink">{section.title}</span>
              <span className="text-muted-ink">{section.description}</span>
              <span className="text-sm font-semibold text-muted-ink">{NOT_AVAILABLE_YET}</span>
            </li>
          ))}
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
