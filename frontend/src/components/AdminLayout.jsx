import { useEffect, useLayoutEffect, useRef, useState } from 'react'
import { ChevronLeft, LogOut, ShieldCheck } from 'lucide-react'
import { Link, NavLink, Outlet, useLocation } from 'react-router'

import { ADMIN, ADMIN_AREAS, ADMIN_SITE, adminPageFor } from '../adminRoutes.js'
import { useAuth } from '../auth/AuthContext.jsx'
import { useScrollRestoration } from '../scroll.js'
import { AdminPageContext } from './adminPage.js'
import { IconButton, IconLink } from './controls.jsx'
import { ErrorBoundary } from './ErrorBoundary.jsx'
import { LogoMark, Wordmark } from './LogoMark.jsx'

/**
 * The administrator's shell (the console's redesign; design-system.md §19, which it follows): five areas as a floating glass bar at the foot
 * of a phone and as a sidebar from 1024 px, a top bar that names the screen (and, on a pushed screen, takes Back), and the screen. Nothing
 * here names a student, and there is no student navigation. The administrator reaches Sign out from the bar on a phone and from the foot of
 * the sidebar on a wide screen, so it is never more than one press away (`tab-bars.md`: a tab bar navigates, it does not act).
 */
export function AdminLayout() {
  const location = useLocation()
  const page = adminPageFor(location.pathname)
  const { signOut } = useAuth()
  const [bar, setBar] = useState(null)
  const first = useRef(true)

  useScrollRestoration(true, page.path)

  // The browser's tab says where the administrator is
  useEffect(() => {
    document.title = `${page.title} · ${ADMIN_SITE}`
  }, [page.title])

  // Focus goes to the new screen's heading after a move, not on the first draw (T-17; WCAG 2.4.2), unless focus is already on the page
  useEffect(() => {
    if (first.current) {
      first.current = false
      return undefined
    }
    const active = document.activeElement
    if (active && active !== document.body && !bar?.contains(active)) {
      return undefined
    }
    const heading = document.querySelector('h1')
    if (heading) {
      heading.setAttribute('tabindex', '-1')
      heading.focus({ preventScroll: true })
    }
    return undefined
  }, [location.pathname, bar])

  // What is pinned above the floating bar of a phone must clear it: `--shell-bottom` is its height, and 0 where it is a sidebar
  useLayoutEffect(() => {
    const root = document.documentElement
    if (!bar) {
      return undefined
    }
    const measure = () => {
      const style = getComputedStyle(bar)
      const fixed = style && style.position === 'fixed'
      const lift = fixed ? Number.parseFloat(style.bottom) || 0 : 0
      root.style.setProperty('--shell-bottom', fixed ? `${bar.offsetHeight + lift}px` : '0px')
    }
    measure()
    const watch = typeof ResizeObserver === 'undefined' ? null : new ResizeObserver(measure)
    watch?.observe(bar)
    window.addEventListener('resize', measure)
    return () => {
      watch?.disconnect()
      window.removeEventListener('resize', measure)
      root.style.removeProperty('--shell-bottom')
    }
  }, [bar])

  const skip = (event) => {
    event.preventDefault()
    document.getElementById('main')?.focus()
  }

  return (
    <AdminPageContext.Provider value={{ root: page.root }}>
      <a
        href="#main"
        onClick={skip}
        className="sr-only focus:not-sr-only focus:fixed focus:top-4 focus:left-4 focus:z-50 focus:rounded-control focus:bg-page focus:px-4 focus:py-3 focus:font-semibold focus:text-action"
      >
        Skip to content
      </a>
      <div className="min-h-dvh lg:flex">
        <nav
          ref={setBar}
          aria-label="Administrator"
          className={
            'glass glass-pill fixed inset-x-0 bottom-0 z-40 border-t border-separator bg-page pb-[env(safe-area-inset-bottom)] lg:inset-x-auto lg:bottom-auto ' +
            'lg:sticky lg:top-0 lg:flex lg:h-dvh lg:w-64 lg:shrink-0 lg:flex-col lg:gap-4 lg:border-t-0 lg:border-r lg:px-2 lg:py-6 lg:pb-6'
          }
        >
          <div className="hidden lg:flex lg:flex-col lg:gap-1">
            <Link to={ADMIN} className="flex min-h-11 items-center gap-3 rounded-control px-4 py-2 text-headline transition-colors duration-(--duration-fast) ease-standard active:bg-fill active:duration-0">
              <LogoMark size={28} />
              <Wordmark size={20} />
            </Link>
            <p className="px-4 text-footnote text-text-secondary">Administrator</p>
          </div>
          <ul className="flex lg:flex-col lg:gap-1">
            {ADMIN_AREAS.map((area) => {
              const Icon = area.icon
              const current = area.path === page.area
              return (
                <li key={area.path} className="min-w-0 flex-1 lg:flex-none">
                  <NavLink
                    to={area.path}
                    end={Boolean(area.exact)}
                    aria-current={current ? (location.pathname === area.path ? 'page' : 'true') : undefined}
                    className={
                      'flex min-h-bar flex-col items-center justify-center gap-1 rounded-control px-1 py-1 text-bar ' +
                      'transition-colors duration-(--duration-fast) ease-standard active:bg-fill active:duration-0 ' +
                      'lg:min-h-11 lg:flex-row lg:justify-start lg:gap-3 lg:px-4 lg:py-2 lg:text-body ' +
                      (current ? 'tab-current font-semibold text-text lg:bg-grouped' : 'font-semibold text-text-secondary lg:text-text')
                    }
                  >
                    <Icon aria-hidden="true" strokeWidth={current ? 2.25 : 1.75} className={`size-bar-icon shrink-0 lg:size-[1.25em] ${current ? 'tab-glow text-action' : ''}`} />
                    <span className="tab-label min-w-0 max-w-full truncate">{area.label}</span>
                  </NavLink>
                </li>
              )
            })}
          </ul>
          <div className="hidden items-center gap-1 lg:mt-auto lg:flex lg:border-t lg:border-separator lg:pt-2">
            <span className="flex min-h-11 min-w-0 grow items-center gap-3 px-3 text-text">
              <span aria-hidden="true" className="inline-flex size-8 shrink-0 items-center justify-center rounded-full bg-fill text-text-secondary">
                <ShieldCheck strokeWidth={1.75} className="size-[1.125rem]" />
              </span>
              <span className="min-w-0 truncate">Signed in</span>
            </span>
            <IconButton label="Sign out" icon={LogOut} onClick={() => signOut()} />
          </div>
        </nav>

        <div className="flex min-w-0 grow flex-col">
          <header className={`glass sticky top-0 z-30 border-b border-separator bg-page pt-[env(safe-area-inset-top)] ${page.root ? 'lg:hidden' : ''}`}>
            <div className="mx-auto flex min-h-13 w-full max-w-wide items-center gap-1 px-2 md:px-4">
              {page.back ? <IconLink to={page.back} label={`Back to ${page.backLabel}`} icon={ChevronLeft} className="text-action" /> : <span aria-hidden="true" className="w-2 shrink-0" />}
              <p aria-hidden="true" className="min-w-0 grow truncate px-2 text-bar-title font-semibold">
                {page.title}
              </p>
              <IconButton label="Sign out" icon={LogOut} onClick={() => signOut()} className="text-text-secondary lg:hidden" />
            </div>
          </header>
          <main id="main" tabIndex={-1} className="flex grow flex-col pb-(--shell-bottom) focus:outline-none">
            <div className="mx-auto flex w-full max-w-wide grow flex-col gap-6 px-4 py-6 md:px-6 md:py-8">
              <ErrorBoundary scope="screen" resetKey={location.pathname}>
                <Outlet />
              </ErrorBoundary>
            </div>
          </main>
        </div>
      </div>
    </AdminPageContext.Provider>
  )
}
