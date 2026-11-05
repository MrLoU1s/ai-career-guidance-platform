import { useCallback, useEffect, useLayoutEffect, useMemo, useRef, useState } from 'react'
import { ChevronLeft } from 'lucide-react'
import { Link, Outlet, useLocation, useNavigate } from 'react-router'

import { platformAnswered } from '../platformStatus.js'
import { ConsentGate } from './ConsentGate.jsx'
import { IconButton, IconLink } from './controls.jsx'
import { ErrorBoundary } from './ErrorBoundary.jsx'
import { PlatformBanner } from './PlatformBanner.jsx'
import { ShellContext } from './shell.jsx'
import { ASSISTANT, SITE_NAME, TABS, pageFor, titleOf } from '../routes.js'

/** The product's name, which heads the sidebar (design-system.md §5). Left open by Decision 113(g). */
const PRODUCT_NAME = 'Career Guidance Platform'

/**
 * Moves focus to the new screen's heading after a navigation (T-17), unless the student has already put it somewhere that outlived the
 * navigation (a link in the history column, a field): focus that was on the page's body, or in the navigation that was pressed, goes
 * to the heading. A screen whose heading arrives after its data is waited for, for two seconds at most.
 */
function focusHeading(nav) {
  const active = document.activeElement
  if (active && active !== document.body && !nav?.contains(active)) {
    return undefined
  }
  const place = () => {
    const heading = document.querySelector('h1')
    if (heading === null) {
      return false
    }
    if (!heading.hasAttribute('tabindex')) {
      heading.setAttribute('tabindex', '-1')
    }
    heading.focus({ preventScroll: true })
    return true
  }
  if (place()) {
    return undefined
  }
  const watch = new MutationObserver(() => place() && watch.disconnect())
  watch.observe(document.body, { childList: true, subtree: true })
  const stop = setTimeout(() => watch.disconnect(), 2000)
  return () => {
    watch.disconnect()
    clearTimeout(stop)
  }
}

/**
 * The student's shell (T-01, T-02, T-04, T-17; design-system.md §5 and §19). One navigation of five areas, drawn as a bar at the foot of
 * a phone and as a sidebar from 1024 px; a top bar of 44 px that carries the back arrow of a sub-screen and the screen's name, or, for
 * the assistant, the conversation's own controls; and the screen. The brand line is not in a phone's header, and Sign out is in Profile.
 * The screen's page title is set from the route, focus moves to its heading when it opens, and an address nothing answers shows "Page
 * not found" with a way home.
 */
export function StudentLayout() {
  const location = useLocation()
  const page = pageFor(location.pathname)
  const [slot, setSlot] = useState(null)
  const [claims, setClaims] = useState(0)
  const [title, setTitle] = useState(null)
  const nav = useRef(null)
  const first = useRef(true)

  // A screen that draws its own top bar says so, and the default (back arrow and name) steps aside until it leaves.
  const claim = useCallback(() => {
    setClaims((count) => count + 1)
    return () => setClaims((count) => count - 1)
  }, [])
  const shell = useMemo(() => ({ slot, claim, setTitle }), [slot, claim])

  // Another screen's calls decide afresh whether the platform is answering (T-32): what failed on the last one is not held against this.
  useEffect(() => {
    platformAnswered()
  }, [location.pathname])

  // The page's title in the browser's tab and history (T-17, WCAG 2.4.2).
  const pageTitle = title ?? page.title
  useEffect(() => {
    document.title = `${pageTitle} · ${SITE_NAME}`
  }, [pageTitle])

  // Focus goes to the new screen's heading, but not on the first draw (the page has just loaded) and not between two conversations of
  // the assistant, which is one screen whose conversation changed under the student's own hands (T-17).
  const seen = useRef(page.path)
  useEffect(() => {
    if (first.current) {
      first.current = false
      return undefined
    }
    if (seen.current === page.path && page.pinned) {
      return undefined
    }
    seen.current = page.path
    return focusHeading(nav.current)
  }, [location.pathname, page.path, page.pinned])

  // The height the navigation takes at the foot of a phone, so that what is pinned above it (the composer, the undo notice) and the
  // page's own end clear it: `--shell-bottom` is that height, and 0 where the navigation is a sidebar (design-system.md §19).
  useLayoutEffect(() => {
    const bar = nav.current
    const root = document.documentElement
    const measure = () => {
      const fixed = bar && getComputedStyle(bar).position === 'fixed'
      root.style.setProperty('--shell-bottom', fixed ? `${bar.offsetHeight}px` : '0px')
    }
    measure()
    const watch = typeof ResizeObserver === 'undefined' || !bar ? null : new ResizeObserver(measure)
    watch?.observe(bar)
    window.addEventListener('resize', measure)
    return () => {
      watch?.disconnect()
      window.removeEventListener('resize', measure)
      root.style.removeProperty('--shell-bottom')
    }
  }, [])

  const barVisibleOnLaptop = claims > 0 || page.back !== undefined
  const backTo = page.back === 'history' ? page.backTo : page.back

  return (
    <ConsentGate>
      <ShellContext.Provider value={shell}>
        <div className="min-h-dvh lg:flex">
          <nav
            ref={nav}
            aria-label="Main"
            className={
              'fixed inset-x-0 bottom-0 z-40 border-t border-separator bg-page pb-[env(safe-area-inset-bottom)] lg:inset-x-auto lg:bottom-auto ' +
              'lg:sticky lg:top-0 lg:flex lg:h-dvh lg:w-60 lg:shrink-0 lg:flex-col lg:gap-4 lg:border-t-0 lg:border-r ' +
              'lg:px-2 lg:py-6 lg:pb-6'
            }
          >
            <Link
              to={ASSISTANT}
              className="hidden rounded-control px-4 py-2 text-headline wrap-anywhere transition-colors duration-(--duration-fast) ease-standard active:bg-fill active:duration-0 lg:block"
            >
              {PRODUCT_NAME}
            </Link>
            <ul className="flex lg:flex-col lg:gap-1">
              {TABS.map((tab) => {
                const exact = location.pathname === tab.path
                const current = page.area === tab.path
                const Icon = tab.icon
                return (
                  <li key={tab.path} className="min-w-0 flex-1 lg:flex-none">
                    <Link
                      to={tab.path}
                      aria-current={exact ? 'page' : current ? 'true' : undefined}
                      className={
                        'flex min-h-[3.0625rem] flex-col items-center justify-center gap-1 rounded-control px-1 py-1 text-footnote font-semibold ' +
                        'wrap-anywhere transition-colors duration-(--duration-fast) ease-standard active:bg-fill active:duration-0 ' +
                        'lg:min-h-11 lg:flex-row lg:justify-start lg:gap-3 lg:px-4 lg:py-2 lg:text-body ' +
                        (current ? 'text-action' : 'text-text-secondary lg:text-text')
                      }
                    >
                      <Icon aria-hidden="true" strokeWidth={1.75} className="size-6 shrink-0 lg:size-[1.25em]" />
                      {tab.label}
                    </Link>
                  </li>
                )
              })}
            </ul>
          </nav>
          <div className="flex min-w-0 grow flex-col">
            <header
              className={`sticky top-0 z-30 border-b border-separator bg-page pt-[env(safe-area-inset-top)] ${
                barVisibleOnLaptop ? '' : 'lg:hidden'
              }`}
            >
              <div className="mx-auto flex min-h-11 w-full max-w-wide items-center gap-1 px-2 md:px-4">
                {claims === 0 && (
                  <>
                    {page.back !== undefined && (
                      <BackLink to={backTo} history={page.back === 'history'} label={`Back to ${titleOf(backTo)}`} />
                    )}
                    <p className="min-w-0 grow px-2 text-headline wrap-anywhere">{page.title}</p>
                  </>
                )}
                {/* what a screen draws into the bar (ShellBar) lands here, among the bar's own items */}
                <div ref={setSlot} className="contents" />
              </div>
            </header>
            <main id="main" className="flex grow flex-col pb-(--shell-bottom)">
              <div className={`mx-auto flex w-full max-w-wide grow flex-col px-4 md:px-6 ${page.pinned ? 'pt-6' : 'py-8'}`}>
                {/* one banner when several calls fail because nothing answered, in place of a red line in every list (T-32) */}
                <div className="empty:hidden pb-4">
                  <PlatformBanner />
                </div>
                {/* a screen that fails to draw leaves the navigation and the bar working (T-26); another address lets the next one try */}
                <ErrorBoundary scope="screen" resetKey={location.pathname}>
                  <Outlet />
                </ErrorBoundary>
              </div>
            </main>
          </div>
        </div>
      </ShellContext.Provider>
    </ConsentGate>
  )
}

/** The back arrow of a sub-screen, in the top bar (T-04): to its parent, or, for a reference page, to wherever the student came from. */
function BackLink({ to, history, label }) {
  const location = useLocation()
  const navigate = useNavigate()
  if (history && location.key !== 'default') {
    // a page that was opened from somewhere goes back there, as the browser's own back does
    return <IconButton label={label} icon={ChevronLeft} onClick={() => navigate(-1)} />
  }
  return <IconLink to={to} label={label} icon={ChevronLeft} />
}
