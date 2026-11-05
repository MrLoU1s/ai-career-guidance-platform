import { LogOut, ShieldCheck } from 'lucide-react'

import { useAuth } from '../auth/AuthContext.jsx'
import { PublicPage, TextLink, cardClass } from '../components/ui.jsx'
import { buttonClass } from '../components/controls.jsx'

// The administrator's landing page (screen S5 as changed by Decision 55). Decision 54 gives the administrator
// screens for the existing use cases UC-07 to UC-10. Accounts and Personal data (task 5.12) and the careers and
// knowledge-base screen (task 5.3, Stage 4) all link to their screens. Nothing here shows any data.
export const ADMIN_INTRO = 'Choose an administrator function.'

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
    path: '/admin/careers',
  },
]

export function AdminHome() {
  const { signOut } = useAuth()
  return (
    <PublicPage wide>
      <section className={cardClass}>
        <h1 className="flex items-center gap-2 text-title-1">
          <ShieldCheck aria-hidden="true" strokeWidth={1.75} className="size-[1em] shrink-0" />
          Signed in as an administrator
        </h1>
        <p className="text-text-secondary">{ADMIN_INTRO}</p>
        <ul className="flex flex-col divide-y divide-separator border-y border-separator">
          {ADMIN_SECTIONS.map((section) => (
            <li key={section.title} className="flex flex-col gap-2 py-4">
              <span className="text-headline">
                <TextLink to={section.path}>{section.title}</TextLink>
              </span>
              <span className="text-text-secondary">{section.description}</span>
            </li>
          ))}
        </ul>
        <button
          type="button"
          onClick={() => signOut()}
          className={buttonClass('secondary', 'self-start')}
        >
          <LogOut aria-hidden="true" strokeWidth={1.75} className="size-[1.25em]" />
          Sign out
        </button>
      </section>
    </PublicPage>
  )
}
