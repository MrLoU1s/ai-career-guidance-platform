import { LogOut } from 'lucide-react'
import { Link, NavLink, Outlet } from 'react-router'

import { useAuth } from '../auth/AuthContext.jsx'
import { Brand } from './ui.jsx'

const linkClass = ({ isActive }) =>
  `block rounded-lg px-4 py-2 text-ink transition duration-200 hover:bg-muted-bg ${
    isActive ? 'bg-muted-bg font-semibold shadow-[inset_0_-2px_0_var(--color-primary)]' : ''
  }`

/**
 * The header shared by the administrator's screens (Decision 55, Part 4): the brand and the role, a way back to the
 * administrator page, and sign-out. There is deliberately no student navigation and nothing that names a student.
 */
export function AdminLayout() {
  const { signOut } = useAuth()
  return (
    <div className="min-h-screen">
      <header className="border-b border-border-tint bg-surface">
        <div className="mx-auto flex max-w-5xl flex-wrap items-center justify-between gap-4 px-4 py-4 lg:px-8">
          <div className="flex flex-wrap items-center gap-x-4 gap-y-1">
            <Link to="/admin" className="rounded-lg">
              <Brand />
            </Link>
            <span className="text-muted-ink">Administrator</span>
          </div>
          <nav aria-label="Administrator">
            <ul className="flex flex-wrap items-center gap-2">
              <li>
                <NavLink to="/admin" end className={linkClass}>
                  Administrator page
                </NavLink>
              </li>
              <li className="border-border-tint sm:border-l sm:pl-2">
                <button
                  type="button"
                  onClick={() => signOut()}
                  className="flex items-center gap-2 rounded-lg px-4 py-2 text-ink transition duration-200 hover:bg-muted-bg"
                >
                  <LogOut aria-hidden="true" className="size-5 text-primary" />
                  Sign out
                </button>
              </li>
            </ul>
          </nav>
        </div>
      </header>
      <main className="mx-auto flex max-w-5xl flex-col gap-8 px-4 py-8 lg:px-8">
        <Outlet />
      </main>
    </div>
  )
}
