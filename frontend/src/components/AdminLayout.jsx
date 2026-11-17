import { LogOut } from 'lucide-react'
import { Link, NavLink, Outlet, useLocation } from 'react-router'

import { useAuth } from '../auth/AuthContext.jsx'
import { ErrorBoundary } from './ErrorBoundary.jsx'
import { ADMIN_SECTIONS } from '../adminText.js'
import { Brand } from './ui.jsx'

const linkClass = ({ isActive }) =>
  `block whitespace-nowrap rounded-control px-4 py-2 transition-colors duration-(--duration-fast) ease-standard hover:bg-fill ${
    isActive ? 'bg-fill font-semibold text-action' : 'text-text'
  }`

/**
 * The header shared by the administrator's screens (Decision 55, Part 4): the brand and the role, a way back to the
 * administrator page, and sign-out. There is deliberately no student navigation and nothing that names a student.
 */
export function AdminLayout() {
  const { signOut } = useAuth()
  const { pathname } = useLocation()
  return (
    <div className="min-h-dvh">
      <header className="border-b border-separator bg-page">
        <div className="mx-auto flex max-w-wide flex-wrap items-center justify-between gap-4 px-4 py-4 lg:px-8">
          <div className="flex flex-wrap items-center gap-x-4 gap-y-1">
            <Link to="/admin" className="rounded-control">
              <Brand />
            </Link>
            <span className="text-text-secondary">Administrator</span>
          </div>
          <nav aria-label="Administrator">
            <ul className="flex flex-wrap items-center gap-2">
              <li>
                <NavLink to="/admin" end className={linkClass}>
                  Administrator page
                </NavLink>
              </li>
              {ADMIN_SECTIONS.map((section) => (
                <li key={section.path}>
                  <NavLink to={section.path} className={linkClass}>
                    {section.title}
                  </NavLink>
                </li>
              ))}
              <li className="border-separator sm:border-l sm:pl-2">
                <button
                  type="button"
                  onClick={() => signOut()}
                  className="flex items-center gap-2 rounded-control px-4 py-2 text-text transition-colors duration-(--duration-fast) ease-standard hover:bg-fill"
                >
                  <LogOut aria-hidden="true" strokeWidth={1.75} className="size-[1.25em]" />
                  Sign out
                </button>
              </li>
            </ul>
          </nav>
        </div>
      </header>
      <main className="mx-auto flex max-w-wide flex-col gap-8 px-4 py-8 lg:px-8">
        <ErrorBoundary scope="screen" resetKey={pathname}>
          <Outlet />
        </ErrorBoundary>
      </main>
    </div>
  )
}
