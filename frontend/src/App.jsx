import { Suspense, lazy } from 'react'
import { Route, Routes, useLocation } from 'react-router'

import { AuthProvider } from './auth/AuthContext.jsx'
import { ChatProvider } from './chat/ChatContext.jsx'
import { HomeRedirect, RequireRole, SignedOutOnly } from './auth/guards.jsx'
import { ErrorBoundary } from './components/ErrorBoundary.jsx'
import { Moved } from './components/Moved.jsx'
import { StudentLayout } from './components/StudentLayout.jsx'
import { lazyScreen } from './lazyScreen.jsx'
import { CreateAccount } from './pages/CreateAccount.jsx'
import { CvCoaching } from './pages/CvCoaching.jsx'
import { Guidance } from './pages/Guidance.jsx'
import { ForgotPassword } from './pages/ForgotPassword.jsx'
import { MyCvs } from './pages/MyCvs.jsx'
import { Record } from './pages/Record.jsx'
import { SetPassword } from './pages/SetPassword.jsx'
import { NotFound } from './pages/NotFound.jsx'
import { Profile } from './pages/Profile.jsx'
import { Recommendations } from './pages/Recommendations.jsx'
import { SignIn } from './pages/SignIn.jsx'

// Screens fetched when first opened (Sprint 8C.5; design-system.md §25): the administrator's and the student's seldom-used ones stay out of the
// first download. The sign-in screens, the record and the emailed link's screen are not among them: SetPassword must take the token out of the
// address the moment the page opens, not after a file has come.
const AdminAccounts = lazyScreen(() => import('./pages/AdminAccounts.jsx'), 'AdminAccounts')
const AdminActions = lazyScreen(() => import('./pages/AdminActions.jsx'), 'AdminActions')
const AdminGaps = lazyScreen(() => import('./pages/AdminGaps.jsx'), 'AdminGaps')
const AdminUsage = lazyScreen(() => import('./pages/AdminUsage.jsx'), 'AdminUsage')
const AdminDatasets = lazyScreen(() => import('./pages/AdminDatasets.jsx'), 'AdminDatasets')
const AdminHome = lazyScreen(() => import('./pages/AdminHome.jsx'), 'AdminHome')
const AdminLayout = lazyScreen(() => import('./components/AdminLayout.jsx'), 'AdminLayout')
const AdminPersonalData = lazyScreen(() => import('./pages/AdminPersonalData.jsx'), 'AdminPersonalData')
const Consent = lazyScreen(() => import('./pages/Consent.jsx'), 'Consent')
const CvCoachingRun = lazyScreen(() => import('./pages/CvCoachingRun.jsx'), 'CvCoachingRun')
const CvVersion = lazyScreen(() => import('./pages/CvVersion.jsx'), 'CvVersion')
const InterestCheck = lazyScreen(() => import('./pages/InterestCheck.jsx'), 'InterestCheck')
const Interview = lazyScreen(() => import('./pages/Interview.jsx'), 'Interview')
const InterviewEarlier = lazyScreen(() => import('./pages/InterviewEarlier.jsx'), 'InterviewEarlier')
const InterviewSession = lazyScreen(() => import('./pages/InterviewSession.jsx'), 'InterviewSession')
const YouAbout = lazyScreen(() => import('./pages/YouAbout.jsx'), 'YouAbout')
const YouInterests = lazyScreen(() => import('./pages/YouPractice.jsx'), 'YouInterests')
const YouLimits = lazyScreen(() => import('./pages/YouLimits.jsx'), 'YouLimits')
const YouStories = lazyScreen(() => import('./pages/YouStories.jsx'), 'YouStories')
const YouWork = lazyScreen(() => import('./pages/YouWork.jsx'), 'YouWork')
const Memory = lazyScreen(() => import('./pages/Memory.jsx'), 'Memory')
const Settings = lazyScreen(() => import('./pages/Settings.jsx'), 'Settings')
const SettingsAbout = lazyScreen(() => import('./pages/SettingsScreens.jsx'), 'SettingsAbout')
const SettingsAccount = lazyScreen(() => import('./pages/SettingsScreens.jsx'), 'SettingsAccount')
const SettingsAppearance = lazyScreen(() => import('./pages/SettingsScreens.jsx'), 'SettingsAppearance')
const SettingsConsent = lazyScreen(() => import('./pages/SettingsScreens.jsx'), 'SettingsConsent')
const SettingsDelete = lazyScreen(() => import('./pages/SettingsScreens.jsx'), 'SettingsDelete')
const SettingsData = lazyScreen(() => import('./pages/SettingsScreens.jsx'), 'SettingsData')
const SettingsDevices = lazyScreen(() => import('./pages/SettingsScreens.jsx'), 'SettingsDevices')
const Sources = lazyScreen(() => import('./pages/Sources.jsx'), 'Sources')

// Sprint 8C.3's preview of the assistant's turn (Decision 114(f)): development builds only. In a production build import.meta.env.DEV
// is false, so the route and the dynamic import are both dropped and the preview's code never ships.
const TurnPreview = import.meta.env.DEV ? lazy(() => import('./preview/TurnPreview.jsx')) : null
// 8C.4's composites, the same way (design-system.md §17).
const CompositesPreview = import.meta.env.DEV ? lazy(() => import('./preview/CompositesPreview.jsx')) : null
// 8C.4's conversation layer, the same way (design-system.md §18).
const ConversationPreview = import.meta.env.DEV ? lazy(() => import('./preview/ConversationPreview.jsx')) : null
// the administrator's console, signed in and answered from sample data (development builds only; Decision 154's redesign)
const AdminPreview = import.meta.env.DEV ? lazy(() => import('./preview/AdminPreview.jsx')) : null

/**
 * A boundary around a whole page (T-26; design-system.md §20): the student's shell, the administrator's layout and the signed-out screens
 * each fail on their own, with "Try again" and a way to start again. A screen inside the shell has its own, inside the shell, so the
 * navigation keeps working. Another address lets a failed page try again by itself.
 */
function Guarded({ children }) {
  const { pathname } = useLocation()
  return (
    <ErrorBoundary scope="page" resetKey={pathname}>
      {children}
    </ErrorBoundary>
  )
}

// The routes of the frontend screen specification (rule R5). Interview Practice is FR-06, built on the assistant engine as
// item G3 of task 5.13 (Decision 64; Decision 69(c)): a start-and-list screen and one screen for a session. Accounts and
// Personal data are task 5.12 (Decision 55); Recommendations and the administrator's careers and knowledge-base screen are
// task 5.3, Stages 3 and 4 (Decisions 54 and 56); CV coaching is version 2's rebuild of task 5.4 (Decision 98).
// The router itself (BrowserRouter, or MemoryRouter in tests) wraps this component.
export function App() {
  return (
    <AuthProvider>
      <ChatProvider>
        <Guarded>
          <Routes>
            <Route
              path="/sign-in"
              element={
                <SignedOutOnly>
                  <SignIn />
                </SignedOutOnly>
              }
            />
            <Route
              path="/create-account"
              element={
                <SignedOutOnly>
                  <CreateAccount />
                </SignedOutOnly>
              }
            />
            <Route
              path="/forgot-password"
              element={
                <SignedOutOnly>
                  <ForgotPassword />
                </SignedOutOnly>
              }
            />
            {TurnPreview !== null && (
              <Route
                path="/_preview/turn"
                element={
                  <Suspense fallback={null}>
                    <TurnPreview />
                  </Suspense>
                }
              />
            )}
            {CompositesPreview !== null && (
              <Route
                path="/_preview/composites"
                element={
                  <Suspense fallback={null}>
                    <CompositesPreview />
                  </Suspense>
                }
              />
            )}
            {ConversationPreview !== null && (
              <Route
                path="/_preview/conversation"
                element={
                  <Suspense fallback={null}>
                    <ConversationPreview />
                  </Suspense>
                }
              />
            )}
            {AdminPreview !== null && (
              <Route
                path="/_preview/admin"
                element={
                  <Suspense fallback={null}>
                    <AdminPreview />
                  </Suspense>
                }
              />
            )}
            {/* Open to anyone, signed in or not: the full consent statement, which Google's consent screen links to (Decision 140). */}
            <Route path="/consent" element={<Consent />} />
            {/* Open to anyone: the emailed link's token decides what happens (FR-11, FR-12). */}
            <Route path="/set-password" element={<SetPassword />} />
            <Route
              element={
                <RequireRole role="ADMINISTRATOR">
                  <AdminLayout />
                </RequireRole>
              }
            >
              <Route path="/admin" element={<AdminHome />} />
              <Route path="/admin/accounts" element={<AdminAccounts />} />
              <Route path="/admin/usage" element={<AdminUsage />} />
              <Route path="/admin/gaps" element={<AdminGaps />} />
              <Route path="/admin/actions" element={<AdminActions />} />
              <Route path="/admin/personal-data" element={<AdminPersonalData />} />
              <Route path="/admin/careers" element={<AdminDatasets />} />
            </Route>
            <Route
              element={
                <RequireRole role="STUDENT">
                  <StudentLayout />
                </RequireRole>
              }
            >
              {/* The addresses follow the five tabs (Sprint 8C.4, layer 5; ui-redesign-triage.md §4 choice 1). One route with an optional
                  conversation, so opening a conversation keeps the same screen mounted. */}
              <Route path="/assistant/:conversationId?" element={<Guidance />} />
              <Route path="/sources" element={<Sources />} />
              {/* Decision 148: the list and a career's detail are one screen; the detail is a child address, so the list keeps its state */}
              <Route path="/careers" element={<Recommendations />}>
                <Route index element={null} />
                <Route path="beyond/:position" element={null} />
                <Route path=":careerId" element={null} />
              </Route>
              <Route path="/careers/interests" element={<InterestCheck />} />
              <Route path="/cv" element={<CvCoaching />} />
              {/* FR-13: the CVs made from the record, the CV tab's second section (Decision 111; Sprint 8E.4); before the run's own route.
                  The record itself moved to You, and its old address redirects. */}
              <Route path="/cv/mine" element={<MyCvs />} />
              <Route path="/cv/record" element={<Moved to="/you/record" />} />
              <Route path="/cv/versions/:versionId" element={<CvVersion />} />
              <Route path="/cv/:coachingRunId" element={<CvCoachingRun />} />
              <Route path="/interview" element={<Interview />} />
              <Route path="/interview/earlier/:conversationId" element={<InterviewEarlier />} />
              <Route path="/interview/:sessionId" element={<InterviewSession />} />
              <Route path="/you" element={<Profile />} />
              <Route path="/you/record" element={<Record />} />
              <Route path="/you/about" element={<YouAbout />} />
              <Route path="/you/work" element={<YouWork />} />
              <Route path="/you/limits" element={<YouLimits />} />
              <Route path="/you/stories" element={<YouStories />} />
              <Route path="/you/interests" element={<YouInterests />} />
              <Route path="/profile" element={<Moved to="/you" />} />
              <Route path="/settings" element={<Settings />} />
              <Route path="/settings/memory" element={<Memory />} />
              <Route path="/settings/account" element={<SettingsAccount />} />
              <Route path="/settings/appearance" element={<SettingsAppearance />} />
              <Route path="/settings/devices" element={<SettingsDevices />} />
              <Route path="/settings/consent" element={<SettingsConsent />} />
              <Route path="/settings/data" element={<SettingsData />} />
              <Route path="/settings/delete" element={<SettingsDelete />} />
              <Route path="/settings/about" element={<SettingsAbout />} />
              {/* The old addresses, kept so that a bookmark, an old message's link or a card's saved link still arrives (IA-09; Decision 98
                  for /cv-review). The Dashboard is gone (T-02): the assistant is the first screen. */}
              <Route path="/dashboard" element={<Moved to="/assistant" />} />
              <Route path="/guidance/:conversationId?" element={<Moved to={({ conversationId }) => (conversationId ? `/assistant/${conversationId}` : '/assistant')} />} />
              <Route path="/recommendations" element={<Moved to="/careers" />} />
              <Route path="/interests" element={<Moved to="/careers/interests" />} />
              <Route path="/cv-coaching" element={<Moved to="/cv" />} />
              <Route path="/cv-coaching/record" element={<Moved to="/you/record" />} />
              <Route path="/cv-coaching/cv/:versionId" element={<Moved to={({ versionId }) => `/cv/versions/${versionId}`} />} />
              <Route path="/cv-coaching/:coachingRunId" element={<Moved to={({ coachingRunId }) => `/cv/${coachingRunId}`} />} />
              <Route path="/cv-review/*" element={<Moved to="/cv" />} />
              {/* An address nothing answers (T-17): a page that says so, in the shell, with a way home */}
              <Route path="*" element={<NotFound />} />
            </Route>
            <Route path="/" element={<HomeRedirect />} />
          </Routes>
        </Guarded>
      </ChatProvider>
    </AuthProvider>
  )
}
