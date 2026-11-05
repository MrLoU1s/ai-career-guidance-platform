import { Suspense, lazy } from 'react'
import { Navigate, Route, Routes } from 'react-router'

import { AuthProvider } from './auth/AuthContext.jsx'
import { ChatProvider } from './chat/ChatContext.jsx'
import { HomeRedirect, RequireRole, SignedOutOnly } from './auth/guards.jsx'
import { AdminLayout } from './components/AdminLayout.jsx'
import { StudentLayout } from './components/StudentLayout.jsx'
import { AdminAccounts } from './pages/AdminAccounts.jsx'
import { AdminDatasets } from './pages/AdminDatasets.jsx'
import { AdminHome } from './pages/AdminHome.jsx'
import { AdminPersonalData } from './pages/AdminPersonalData.jsx'
import { CreateAccount } from './pages/CreateAccount.jsx'
import { CvCoaching } from './pages/CvCoaching.jsx'
import { CvCoachingRun } from './pages/CvCoachingRun.jsx'
import { CvVersion } from './pages/CvVersion.jsx'
import { Dashboard } from './pages/Dashboard.jsx'
import { ForgotPassword } from './pages/ForgotPassword.jsx'
import { Guidance } from './pages/Guidance.jsx'
import { InterestCheck } from './pages/InterestCheck.jsx'
import { Interview } from './pages/Interview.jsx'
import { InterviewEarlier } from './pages/InterviewEarlier.jsx'
import { InterviewSession } from './pages/InterviewSession.jsx'
import { Profile } from './pages/Profile.jsx'
import { Recommendations } from './pages/Recommendations.jsx'
import { Record } from './pages/Record.jsx'
import { SetPassword } from './pages/SetPassword.jsx'
import { SignIn } from './pages/SignIn.jsx'
import { Sources } from './pages/Sources.jsx'

// Sprint 8C.3's preview of the assistant's turn (Decision 114(f)): development builds only. In a production build import.meta.env.DEV
// is false, so the route and the dynamic import are both dropped and the preview's code never ships.
const TurnPreview = import.meta.env.DEV ? lazy(() => import('./preview/TurnPreview.jsx')) : null
// 8C.4's composites, the same way (design-system.md §17).
const CompositesPreview = import.meta.env.DEV ? lazy(() => import('./preview/CompositesPreview.jsx')) : null
// 8C.4's conversation layer, the same way (design-system.md §18).
const ConversationPreview = import.meta.env.DEV ? lazy(() => import('./preview/ConversationPreview.jsx')) : null

// The routes of the frontend screen specification (rule R5). Interview Practice is FR-06, built on the assistant engine as
// item G3 of task 5.13 (Decision 64; Decision 69(c)): a start-and-list screen and one screen for a session. Accounts and
// Personal data are task 5.12 (Decision 55); Recommendations and the administrator's careers and knowledge-base screen are
// task 5.3, Stages 3 and 4 (Decisions 54 and 56); CV coaching is version 2's rebuild of task 5.4 (Decision 98).
// The router itself (BrowserRouter, or MemoryRouter in tests) wraps this component.
export function App() {
  return (
    <AuthProvider>
      <ChatProvider>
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
            {/* Open to anyone: the emailed link's token decides what happens (FR-11, FR-12). */}
            <Route path="/set-password" element={<SetPassword />} />
            <Route
              path="/admin"
              element={
                <RequireRole role="ADMINISTRATOR">
                  <AdminHome />
                </RequireRole>
              }
            />
            <Route
              element={
                <RequireRole role="ADMINISTRATOR">
                  <AdminLayout />
                </RequireRole>
              }
            >
              <Route path="/admin/accounts" element={<AdminAccounts />} />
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
              <Route path="/dashboard" element={<Dashboard />} />
              {/* One route with an optional conversation, so opening a conversation keeps the same screen mounted. */}
              <Route path="/guidance/:conversationId?" element={<Guidance />} />
              <Route path="/sources" element={<Sources />} />
              <Route path="/recommendations" element={<Recommendations />} />
              <Route path="/cv-coaching" element={<CvCoaching />} />
              {/* FR-13: the record and the CVs built from it, under CV coaching (Decision 108(a)); before the run's own route */}
              <Route path="/cv-coaching/record" element={<Record />} />
              <Route path="/cv-coaching/cv/:versionId" element={<CvVersion />} />
              <Route path="/cv-coaching/:coachingRunId" element={<CvCoachingRun />} />
              {/* The old address, kept so a bookmark or an old message's link still arrives (Decision 98). */}
              <Route path="/cv-review/*" element={<Navigate to="/cv-coaching" replace />} />
              <Route path="/interview" element={<Interview />} />
              <Route path="/interview/earlier/:conversationId" element={<InterviewEarlier />} />
              <Route path="/interview/:sessionId" element={<InterviewSession />} />
              {/* Decision 83: a screen of its own, not in the navigation; the conversation, Profile, Recommendations and Dashboard open it. */}
              <Route path="/interests" element={<InterestCheck />} />
              <Route path="/profile" element={<Profile />} />
            </Route>
            <Route path="*" element={<HomeRedirect />} />
          </Routes>
      </ChatProvider>
    </AuthProvider>
  )
}
