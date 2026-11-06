import { LogOut, UserRound } from 'lucide-react'

import { useAuth } from '../auth/AuthContext.jsx'
import { buttonClass } from './controls.jsx'

/** Sign out (T-01): it left the navigation, which is five areas, for the account section of Settings (it was Profile's until Decision 128). */
export function AccountPanel() {
  const { signOut } = useAuth()
  return (
    <section aria-labelledby="account-title" className="flex flex-col gap-3 rounded-card bg-grouped p-6">
      <h2 id="account-title" className="flex items-center gap-3 text-title-2">
        <UserRound aria-hidden="true" strokeWidth={1.75} className="size-[1em] shrink-0 text-action" />
        Account
      </h2>
      <div>
        <button type="button" onClick={() => signOut()} className={`${buttonClass('secondary')} gap-2`}>
          <LogOut aria-hidden="true" strokeWidth={1.75} className="size-[1.25em]" />
          Sign out
        </button>
      </div>
    </section>
  )
}
