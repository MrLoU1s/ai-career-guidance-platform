import { LogOut, ShieldCheck } from 'lucide-react'

import { useAuth } from '../auth/AuthContext.jsx'
import { Brand } from '../components/ui.jsx'

// The administrator's landing page (screen S5; Decision 53, D8). FR-07 and FR-08 state "Not output:
// administrator screens", so this page says so truthfully and offers sign-out only.
export const ADMIN_TEXT =
  "This app has no administrator screens. Maintaining the careers data and the knowledge base, and managing " +
  "accounts, are done through the platform's API, and those functions are being built in stages."

export function AdminHome() {
  const { signOut } = useAuth()
  return (
    <main className="flex min-h-screen flex-col items-center px-4 py-16">
      <div className="flex w-full max-w-xl flex-col gap-8">
        <Brand />
        <section className="flex flex-col gap-6 rounded-2xl border border-border-tint bg-surface p-8 shadow-soft">
          <h1 className="flex items-center gap-2 text-3xl">
            <ShieldCheck aria-hidden="true" className="size-8 text-primary" />
            Signed in as an administrator
          </h1>
          <p className="text-muted-ink">{ADMIN_TEXT}</p>
          <button
            type="button"
            onClick={signOut}
            className="flex items-center gap-2 self-start rounded-lg border border-primary px-4 py-2 text-ink transition duration-200 hover:bg-muted-bg"
          >
            <LogOut aria-hidden="true" className="size-5 text-primary" />
            Sign out
          </button>
        </section>
      </div>
    </main>
  )
}
