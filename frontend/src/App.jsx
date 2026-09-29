import { Route, Routes } from 'react-router'

import { AuthProvider } from './auth/AuthContext.jsx'
import { HomeRedirect, RequireRole, SignedOutOnly } from './auth/guards.jsx'
import { StudentLayout } from './components/StudentLayout.jsx'
import { AdminHome } from './pages/AdminHome.jsx'
import { Dashboard } from './pages/Dashboard.jsx'
import { GuidancePending, ProfilePending } from './pages/Pending.jsx'
import { SignIn } from './pages/SignIn.jsx'

// The routes of the frontend screen specification (rule R5). There is deliberately no route for
// Recommendations, CV Review, Interview Practice or any administrator function (Decision 53, D1 and D8).
// The router itself (BrowserRouter, or MemoryRouter in tests) wraps this component.
export function App() {
  return (
    <AuthProvider>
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
          path="/admin"
          element={
            <RequireRole role="ADMINISTRATOR">
              <AdminHome />
            </RequireRole>
          }
        />
        <Route
          element={
            <RequireRole role="STUDENT">
              <StudentLayout />
            </RequireRole>
          }
        >
          <Route path="/dashboard" element={<Dashboard />} />
          <Route path="/guidance" element={<GuidancePending />} />
          <Route path="/profile" element={<ProfilePending />} />
        </Route>
        <Route path="*" element={<HomeRedirect />} />
      </Routes>
    </AuthProvider>
  )
}
