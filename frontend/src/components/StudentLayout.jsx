import { useCallback, useEffect, useLayoutEffect, useMemo, useRef, useState } from 'react'
import { PanelLeftClose, PanelLeftOpen, Settings as SettingsIcon } from 'lucide-react'
import { Link, Outlet, useLocation } from 'react-router'

import { useAttention } from '../attention.js'
import { ADDRESS_NONE, loadIdentity, useIdentity } from '../identity.js'
import { platformAnswered } from '../platformStatus.js'
import { useScrollRestoration } from '../scroll.js'
import { useWide } from '../wide.js'
import { SIDEBAR_DEFAULT, SIDEBAR_MAX, SIDEBAR_MIN, SIDEBAR_STEP, clampWidth, useSidebar } from '../sidebar.js'
import { BackgroundWork } from './BackgroundWork.jsx'
import { ConsentGate } from './ConsentGate.jsx'
import { HISTORY_BUTTON } from '../chat/keyboardOrder.js'
import { Drawer } from './Drawer.jsx'
import { History } from './History.jsx'
import { IconButton, IconLink } from './controls.jsx'
import { ErrorBoundary } from './ErrorBoundary.jsx'
import { LogoMark, Wordmark } from './LogoMark.jsx'
import { PageHeader } from './PageHeader.jsx'
import { PlatformBanner } from './PlatformBanner.jsx'
import { UserAvatar } from './UserAvatar.jsx'
import { ShellContext } from './shell.jsx'
import { ASSISTANT, PROFILE, SETTINGS, SITE_NAME, TABS, isRoot, pageFor, titleOf } from '../routes.js'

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

const HISTORY_DRAWER_HEADING = 'history-drawer-heading'

/** What the You tab says: the student's first name, cut with an ellipsis and never wrapped, or "You" when there is no name or none is to be used. */
function useTabName() {
  const { name, addressAs } = useIdentity()
  const first = (name ?? '').trim().split(/\s+/)[0]
  return first && addressAs !== ADDRESS_NONE ? first : 'You'
}

/**
 * The student's shell (T-01, T-02, T-04, T-17; design-system.md §5 and §19). One navigation of five areas, drawn as a bar at the foot of
 * a phone and as a sidebar from 1024 px; a top bar of 44 px that carries the back arrow of a sub-screen and the screen's name, or, for
 * the assistant, the conversation's own controls; and the screen. The brand line is not in a phone's header, and Sign out is in Profile.
 * From 1024 px the sidebar can be collapsed to a rail of icons and its edge dragged between 240 and 400 px (Decision 145); both are
 * kept on the device (`sidebar.js`). While it is collapsed the tab's history opens as the drawer, as on a phone.
 * The screen's page title is set from the route, focus moves to its heading when it opens, and an address nothing answers shows "Page
 * not found" with a way home.
 */
export function StudentLayout() {
  const location = useLocation()
  const page = pageFor(location.pathname)
  const [slot, setSlot] = useState(null)
  const [claims, setClaims] = useState(0)
  const [title, setTitle] = useState(null)
  const [subtitle, setSubtitle] = useState(null)
  const [progress, setProgress] = useState(null)
  // the history of the tab the student is in, handed over by its root screen, and whether its drawer is open (Sprint 8E.2)
  const [historySource, setHistory] = useState(null)
  const [historyOpen, setHistoryOpen] = useState(false)
  const wide = useWide()
  const { collapsed, width, set: setSidebar } = useSidebar()
  // the history is drawn in the sidebar only while the sidebar is open; collapsed, it is the drawer
  const sideHistory = wide && !collapsed
  const nav = useRef(null)
  // The navigation as an element, kept in state as well: the consent gate takes the navigation out of the page while the statement shows and
  // puts a new one in when the student agrees, and what is measured below must be the bar that is in the page now. Measured once, at mount,
  // it was the one taken out, so `--shell-bottom` stayed 0 for the rest of the session and the floating bar covered the foot of every
  // screen and every pinned button until a reload (found 2026-11-15, after the consent version rose to 11).
  const [bar, setBar] = useState(null)
  const holdNav = useCallback((element) => {
    nav.current = element
    setBar(element)
  }, [])
  const first = useRef(true)
  const tabName = useTabName()

  // A new screen opens at its top and Back returns to where the student was (T-22); the assistant places its own view (design-system.md §8.4)
  useScrollRestoration(!page.pinned, page.screen ?? null)

  // A screen that draws its own top bar says so, and the default (back arrow and name) steps aside until it leaves.
  const claim = useCallback(() => {
    setClaims((count) => count + 1)
    return () => setClaims((count) => count - 1)
  }, [])
  const closeHistory = useCallback(() => setHistoryOpen(false), [])
  const shell = useMemo(() => ({ slot, claim, setTitle, setSubtitle, setProgress, setHistory, closeHistory }), [slot, claim, closeHistory])

  // The student's name (for the initials in the tab bar) is read once the shell opens (Decision 132); a failed read leaves the app without one.
  useEffect(() => {
    loadIdentity()
  }, [])

  // Another screen's calls decide afresh whether the platform is answering (T-32): what failed on the last one is not held against this.
  useEffect(() => {
    platformAnswered()
  }, [location.pathname])

  // A history belongs to its tab: another tab's screen never shows it, and the drawer closes with the move (Sprint 8E.2).
  useEffect(() => {
    setHistoryOpen(false)
    setHistory((held) => (held !== null && held.area !== page.area ? null : held))
  }, [page.area, location.pathname])

  // The page's title in the browser's tab and history (T-17, WCAG 2.4.2).
  // A tab that is hidden while something finishes (an answer, a coaching run, a practice session) says so in its title until the student
  // is back (T-23, IX-31).
  const waiting = useAttention()
  const pageTitle = title ?? page.title
  useEffect(() => {
    document.title = `${waiting > 0 ? `(${waiting}) ` : ''}${pageTitle} · ${SITE_NAME}`
  }, [pageTitle, waiting])

  // Focus goes to the new screen's heading, but not on the first draw (the page has just loaded) and not between two conversations of
  // the assistant, which is one screen whose conversation changed under the student's own hands (T-17).
  const seen = useRef(page.path)
  const seenScreen = useRef(page.screen)
  useEffect(() => {
    if (first.current) {
      first.current = false
      return undefined
    }
    if (seen.current === page.path && page.pinned) {
      return undefined
    }
    // one screen at two addresses (Careers and a career's detail, Decision 148): the detail places focus itself
    const sameScreen = page.screen !== undefined && seenScreen.current === page.screen
    seen.current = page.path
    seenScreen.current = page.screen
    if (sameScreen) {
      return undefined
    }
    return focusHeading(nav.current)
  }, [location.pathname, page.path, page.pinned])

  // The height the navigation takes at the foot of a phone, so that what is pinned above it (the composer, the undo notice) and the
  // page's own end clear it: `--shell-bottom` is that height, and 0 where the navigation is a sidebar (design-system.md §19).
  useLayoutEffect(() => {
    const root = document.documentElement
    if (!bar) {
      return undefined
    }
    const measure = () => {
      const style = getComputedStyle(bar)
      const fixed = style && style.position === 'fixed'
      // the floating pill (glass on, Decision 147) stands 12 px and the safe area off the bottom: what is pinned above it clears that too
      const lift = fixed ? Number.parseFloat(style.bottom) || 0 : 0
      root.style.setProperty('--shell-bottom', fixed ? `${bar.offsetHeight + lift}px` : '0px')
    }
    measure()
    const watch = typeof ResizeObserver === 'undefined' ? null : new ResizeObserver(measure)
    watch?.observe(bar)
    // glass on or off changes the bar's shape without always changing its size
    const flip = typeof MutationObserver === 'undefined' ? null : new MutationObserver(measure)
    flip?.observe(root, { attributes: true, attributeFilter: ['data-glass'] })
    window.addEventListener('resize', measure)
    return () => {
      watch?.disconnect()
      flip?.disconnect()
      window.removeEventListener('resize', measure)
      root.style.removeProperty('--shell-bottom')
    }
  }, [bar])

  // Every screen has the one header (the redesign, phase 1): the root variant on the five areas, the pushed one with Back on every screen
  // reached from them, and the live one while a task shows its progress. The assistant is pinned and draws its own controls into it.
  const root = isRoot(page)
  const variant = root ? 'root' : progress ? 'live' : 'pushed'
  const barHasContent = claims > 0 || !page.pinned
  const history = historySource !== null && historySource.area === page.area ? historySource : null
  const historyButton =
    root && history ? { id: HISTORY_BUTTON, label: history.openLabel, onOpen: () => setHistoryOpen(true), always: collapsed } : null

  // The sidebar's edge (Decision 145): dragged with the pointer, moved with the arrow keys, Home and End, and put back by a double-click.
  const startResize = (event) => {
    if (event.button !== 0) {
      return
    }
    event.preventDefault()
    const startX = event.clientX
    const startWidth = width
    const move = (moved) => setSidebar({ width: clampWidth(startWidth + moved.clientX - startX) }, false)
    const stop = (ended) => {
      window.removeEventListener('pointermove', move)
      window.removeEventListener('pointerup', stop)
      window.removeEventListener('pointercancel', stop)
      setSidebar({ width: clampWidth(startWidth + ended.clientX - startX) })
    }
    window.addEventListener('pointermove', move)
    window.addEventListener('pointerup', stop)
    window.addEventListener('pointercancel', stop)
  }
  const resizeByKey = (event) => {
    const next = { ArrowRight: width + SIDEBAR_STEP, ArrowLeft: width - SIDEBAR_STEP, Home: SIDEBAR_MIN, End: SIDEBAR_MAX }[event.key]
    if (next !== undefined) {
      event.preventDefault()
      setSidebar({ width: clampWidth(next) })
    }
  }
  const backTo = page.back === 'history' ? page.backTo : page.back
  // the student's own area: the You screens, but not Settings, which has its own gear
  const inYou = page.area === PROFILE && page.path !== SETTINGS && !page.path.startsWith(`${SETTINGS}/`)
  const back = !root && page.back !== undefined ? { to: backTo, label: `Back to ${titleOf(backTo)}` } : null

  return (
    <ConsentGate>
      <BackgroundWork>
      <ShellContext.Provider value={shell}>
        {/* the first stop on every screen: past the navigation and the bar, to the screen itself (T-24; WCAG 2.4.1) */}
        <a
          href="#main"
          onClick={skipToContent}
          className="sr-only focus:not-sr-only focus:fixed focus:top-4 focus:left-4 focus:z-50 focus:rounded-control focus:bg-page focus:px-4 focus:py-3 focus:font-semibold focus:text-action focus:shadow-float"
        >
          Skip to content
        </a>
        {historyOpen && history && !sideHistory && (
          <Drawer title={history.title} headingId={HISTORY_DRAWER_HEADING} onClose={() => setHistoryOpen(false)}>
            <History source={history} heading={false} onNavigate={() => setHistoryOpen(false)} />
          </Drawer>
        )}
        <div className="min-h-dvh lg:flex">
          <nav
            ref={holdNav}
            aria-label="Main"
            data-collapsed={collapsed ? 'true' : undefined}
            style={{ '--sidebar-width': collapsed ? 'var(--spacing-rail)' : `${width}px` }}
            className={
              'glass glass-pill fixed inset-x-0 bottom-0 z-40 border-t border-separator bg-page pb-[env(safe-area-inset-bottom)] lg:inset-x-auto lg:bottom-auto ' +
              'lg:sticky lg:top-0 lg:flex lg:h-dvh lg:w-(--sidebar-width) lg:shrink-0 lg:flex-col lg:gap-4 lg:border-t-0 lg:border-r ' +
              'lg:px-2 lg:py-6 lg:pb-6'
            }
          >
            {/* the mark and the name, and the control that collapses the sidebar to a rail of icons or opens it again (Decision 145) */}
            <div className={`hidden lg:flex lg:items-center ${collapsed ? 'lg:flex-col lg:gap-2' : 'lg:gap-1'}`}>
              <Link
                to={ASSISTANT}
                title={collapsed ? SITE_NAME : undefined}
                className={
                  'flex min-h-11 min-w-0 items-center rounded-control py-2 text-headline wrap-anywhere transition-colors duration-(--duration-fast) ' +
                  `ease-standard active:bg-fill active:duration-0 ${collapsed ? 'justify-center px-2' : 'grow px-4'}`
                }
              >
                <LogoMark size={28} className={collapsed ? '' : 'mr-3'} />
                {!collapsed && <Wordmark size={20} />}
              </Link>
              <IconButton
                label={collapsed ? 'Expand the sidebar' : 'Collapse the sidebar'}
                icon={collapsed ? PanelLeftOpen : PanelLeftClose}
                aria-expanded={!collapsed}
                onClick={() => setSidebar({ collapsed: !collapsed })}
              />
            </div>
            <ul className="flex lg:flex-col lg:gap-1">
              {TABS.map((tab) => {
                const exact = location.pathname === tab.path
                const current = page.area === tab.path
                const Icon = tab.icon
                return (
                  <li key={tab.path} className={`min-w-0 flex-1 lg:flex-none ${tab.avatar ? 'lg:hidden' : ''}`}>
                    <Link
                      to={tab.path}
                      aria-current={exact ? 'page' : current ? 'true' : undefined}
                      title={collapsed ? tab.label : undefined}
                      className={
                        'flex min-h-bar flex-col items-center justify-center gap-1 rounded-control px-1 py-1 text-bar ' +
                        'transition-colors duration-(--duration-fast) ease-standard active:bg-fill active:duration-0 ' +
                        `lg:min-h-11 lg:flex-row lg:gap-3 lg:py-2 lg:text-body ${collapsed ? 'lg:justify-center lg:px-2' : 'lg:justify-start lg:px-4'} ` +
                        (current ? 'tab-current font-semibold text-text lg:bg-grouped' : 'font-semibold text-text-secondary lg:text-text')
                      }
                    >
                      {/* only the icon changes on the selected tab: the action colour, a heavier line and a soft glow; the label goes to full strength */}
                      {tab.avatar ? (
                        <UserAvatar size="sm" ring={current} className="lg:size-[1.25em]" />
                      ) : (
                        <Icon
                          aria-hidden="true"
                          strokeWidth={current ? 2.25 : 1.75}
                          className={`size-bar-icon shrink-0 lg:size-[1.25em] ${current ? 'tab-glow text-action' : ''}`}
                        />
                      )}
                      <span className={`tab-label min-w-0 max-w-full truncate ${collapsed ? 'lg:sr-only' : ''}`}>{tab.avatar ? tabName : tab.label}</span>
                    </Link>
                  </li>
                )
              })}
            </ul>
            {/* the history of the tab the student is in, beneath the navigation from 1024 px (Sprint 8E.2); below that it is the drawer */}
            {sideHistory && history && (
              <div aria-label={history.title} role="region" className="hidden min-h-0 grow flex-col overflow-y-auto lg:flex">
                <History source={history} compact />
              </div>
            )}
            {/* the student, with Settings beside, at the sidebar's foot from 1024 px (Sprint 8E.1; design-system.md §24). A phone reaches the
                student by the last tab and Settings from the You screen's bar. */}
            <div className={`hidden items-center gap-1 lg:mt-auto lg:flex lg:border-t lg:border-separator lg:pt-2 ${collapsed ? 'lg:flex-col' : ''}`}>
              <Link
                to={PROFILE}
                aria-current={inYou ? (location.pathname === PROFILE ? 'page' : 'true') : undefined}
                title={collapsed ? tabName : undefined}
                className={
                  'flex min-h-11 min-w-0 items-center gap-3 rounded-control py-2 text-text transition-colors ' +
                  `duration-(--duration-fast) ease-standard active:bg-fill active:duration-0 ${inYou ? 'tab-current font-semibold' : ''} ` +
                  (collapsed ? 'justify-center px-2' : 'grow px-3')
                }
              >
                <UserAvatar size="sm" ring={inYou} />
                <span className={`tab-label min-w-0 truncate ${collapsed ? 'lg:sr-only' : ''}`}>{tabName}</span>
              </Link>
              <IconLink
                to={SETTINGS}
                label="Settings"
                icon={SettingsIcon}
                aria-current={location.pathname === SETTINGS ? 'page' : undefined}
                className={location.pathname === SETTINGS ? 'text-action' : ''}
              />
            </div>
            {/* the edge: dragged, or moved by the keyboard, between 240 and 400 px; a double-click puts it back (Decision 145) */}
            {!collapsed && (
              <div
                role="separator"
                aria-orientation="vertical"
                aria-label="Resize the sidebar"
                aria-valuemin={SIDEBAR_MIN}
                aria-valuemax={SIDEBAR_MAX}
                aria-valuenow={width}
                tabIndex={0}
                title="Drag to resize; double-click to reset"
                onPointerDown={startResize}
                onDoubleClick={() => setSidebar({ width: SIDEBAR_DEFAULT })}
                onKeyDown={resizeByKey}
                className="absolute inset-y-0 -right-1 hidden w-2 cursor-col-resize hover:bg-separator focus-visible:bg-action focus-visible:outline-none lg:block"
              />
            )}
          </nav>
          <div className="flex min-w-0 grow flex-col">
            <header
              className={`glass sticky top-0 z-30 border-b border-separator bg-page pt-[env(safe-area-inset-top)] ${barHasContent ? '' : 'hidden'}`}
            >
              <PageHeader
                variant={variant}
                title={title ?? page.title}
                subtitle={subtitle}
                progress={progress}
                back={back}
                showDefault={claims === 0}
                settingsTo={page.path === PROFILE ? SETTINGS : null}
                history={historyButton}
                slotRef={setSlot}
              />
            </header>
            <main id="main" tabIndex={-1} className="flex grow flex-col pb-(--shell-bottom) focus:outline-none">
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
      </BackgroundWork>
    </ConsentGate>
  )
}

/** "Skip to content" (T-24): focus goes to the screen's own region, without a new entry in the history, which a link to "#main" would make. */
function skipToContent(event) {
  event.preventDefault()
  document.getElementById('main')?.focus()
}
