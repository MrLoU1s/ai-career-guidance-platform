import { useState } from 'react'
import { LogOut, Menu, X } from 'lucide-react'
import { Link, NavLink, Outlet, useLocation } from 'react-router'

import { useAuth } from '../auth/AuthContext.jsx'
import { Brand } from './ui.jsx'

/** Shown beside a module whose sprint has not landed (Decision 53, D1; Decision 52(a), (b)). */
export const NOT_AVAILABLE_YET = 'Not available yet'

// Every student screen, in the order Figures 4.10, 4.11 and 4.15 draw them (G-f point 4).
// A module without a path is not built yet: it is plain text, never a link, and has no page behind it.
export const STUDENT_NAV = [
  { label: 'Dashboard', path: '/dashboard' },
  { label: 'Guidance', path: '/guidance' },
  { label: 'Recommendations', path: null },
  { label: 'CV Review', path: null },
  { label: 'Interview Practice', path: null },
  { label: 'Profile', path: '/profile' },
]

const linkClass = ({ isActive }) =>
  `block rounded-lg px-4 py-2 text-ink transition duration-200 hover:bg-muted-bg ${
    isActive ? 'bg-muted-bg font-semibold shadow-[inset_0_-2px_0_var(--color-primary)]' : ''
  }`

/** The shared header and navigation on every signed-in student screen (S6). */
export function StudentLayout() {
  const { signOut } = useAuth()
  const [menuOpen, setMenuOpen] = useState(false)
  const location = useLocation()
  const [openedAt, setOpenedAt] = useState(location.pathname)

  // Moving to another screen closes the small-screen menu.
  if (menuOpen && openedAt !== location.pathname) {
    setMenuOpen(false)
  }

  return (
    <div className="min-h-screen">
      <header className="border-b border-border-tint bg-surface">
        <div className="mx-auto flex max-w-7xl flex-wrap items-center justify-between gap-4 px-4 py-4 lg:px-8">
          <Link to="/dashboard" className="rounded-lg">
            <Brand />
          </Link>
          <button
            type="button"
            className="flex items-center gap-2 rounded-lg px-4 py-2 text-ink xl:hidden"
            aria-expanded={menuOpen}
            aria-controls="student-nav"
            onClick={() => {
              setOpenedAt(location.pathname)
              setMenuOpen((open) => !open)
            }}
          >
            {menuOpen ? <X aria-hidden="true" className="size-5" /> : <Menu aria-hidden="true" className="size-5" />}
            Menu
          </button>
          <nav
            id="student-nav"
            aria-label="Main"
            className={`${menuOpen ? 'block' : 'hidden'} w-full xl:block xl:w-auto`}
          >
            <ul className="flex flex-col gap-2 xl:flex-row xl:items-center">
              {STUDENT_NAV.map((item) => (
                <li key={item.label}>
                  {item.path ? (
                    <NavLink to={item.path} className={linkClass}>
                      {item.label}
                    </NavLink>
                  ) : (
                    <span aria-disabled="true" className="block px-4 py-1 text-muted-ink">
                      {item.label}
                      <span className="block text-sm">{NOT_AVAILABLE_YET}</span>
                    </span>
                  )}
                </li>
              ))}
              <li className="border-border-tint xl:ml-2 xl:border-l xl:pl-2">
                <button
                  type="button"
                  onClick={signOut}
                  className="flex w-full items-center gap-2 rounded-lg px-4 py-2 text-ink transition duration-200 hover:bg-muted-bg"
                >
                  <LogOut aria-hidden="true" className="size-5 text-primary" />
                  Sign out
                </button>
              </li>
            </ul>
          </nav>
        </div>
      </header>
      <main className="mx-auto max-w-7xl px-4 py-8 lg:px-8">
        <Outlet />
      </main>
    </div>
  )
}
