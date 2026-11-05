import { useState } from 'react'
import { LogOut, Menu, X } from 'lucide-react'
import { Link, NavLink, Outlet, useLocation } from 'react-router'

import { useAuth } from '../auth/AuthContext.jsx'
import { ConsentGate } from './ConsentGate.jsx'
import { Brand } from './ui.jsx'

// Every student screen, in the order Figures 4.10, 4.11 and 4.15 draw them (G-f point 4). All four modules are built.
export const STUDENT_NAV = [
  { label: 'Dashboard', path: '/dashboard' },
  { label: 'Guidance', path: '/guidance' },
  { label: 'Recommendations', path: '/recommendations' },
  { label: 'CV Coaching', path: '/cv-coaching' },
  { label: 'Interview Practice', path: '/interview' },
  { label: 'Profile', path: '/profile' },
]

const linkClass = ({ isActive }) =>
  `block whitespace-nowrap rounded-control px-4 py-2 transition-colors duration-(--duration-fast) ease-standard hover:bg-fill ${
    isActive ? 'bg-fill font-semibold text-action' : 'text-text'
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
    <ConsentGate>
      <div className="flex min-h-dvh flex-col">
        <header className="border-b border-separator bg-page">
          <div className="mx-auto flex max-w-wide flex-wrap items-center justify-between gap-4 px-4 py-4 lg:px-8">
            <Link to="/dashboard" className="rounded-control">
              <Brand />
            </Link>
            <button
              type="button"
              className="flex items-center gap-2 rounded-control px-4 py-2 text-text xl:hidden"
              aria-expanded={menuOpen}
              aria-controls="student-nav"
              onClick={() => {
                setOpenedAt(location.pathname)
                setMenuOpen((open) => !open)
              }}
            >
              {menuOpen ? <X aria-hidden="true" strokeWidth={1.75} className="size-[1.25em]" /> : <Menu aria-hidden="true" strokeWidth={1.75} className="size-[1.25em]" />}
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
                    <NavLink to={item.path} className={linkClass}>
                      {item.label}
                    </NavLink>
                  </li>
                ))}
                <li className="border-separator xl:ml-2 xl:border-l xl:pl-2">
                  <button
                    type="button"
                    onClick={signOut}
                    className="flex w-full items-center gap-2 whitespace-nowrap rounded-control px-4 py-2 text-text transition-colors duration-(--duration-fast) ease-standard hover:bg-fill"
                  >
                    <LogOut aria-hidden="true" strokeWidth={1.75} className="size-[1.25em]" />
                    Sign out
                  </button>
                </li>
              </ul>
            </nav>
          </div>
        </header>
        {/* A column that fills what the header leaves, so that a screen can pin something to the foot of the page (the composer, T-07) */}
        <main className="mx-auto flex w-full max-w-wide grow flex-col px-4 py-8 lg:px-8">
          <Outlet />
        </main>
      </div>
    </ConsentGate>
  )
}
