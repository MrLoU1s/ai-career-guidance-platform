import { useCallback, useEffect, useState } from 'react'
import { LogOut, ShieldCheck } from 'lucide-react'

import { getOverview, setSignUp } from '../api.js'
import { ADMIN_INTRO, ADMIN_SECTIONS, fullness, tokens } from '../adminText.js'
import { useAuth } from '../auth/AuthContext.jsx'
import { PublicPage, TextLink, cardClass, ErrorMessage, noteClass, secondaryButtonClass } from '../components/ui.jsx'
import { Switch } from '../components/controls.jsx'
import { describe } from '../errors.js'

export { ADMIN_INTRO, ADMIN_SECTIONS }

/** One number with its limit: the words say how full it is, so the state never rests on colour alone. */
function Limit({ label, used, limit, unit }) {
  const { share, word } = fullness(used, limit)
  return (
    <div className="flex min-w-0 flex-col gap-2 rounded-card bg-page p-4">
      <span className="text-subhead text-text-secondary">{label}</span>
      <span className="text-title-3 tabular-nums">
        {unit === 'tokens' ? tokens(used) : used} <span className="text-text-secondary">of {unit === 'tokens' ? tokens(limit) : limit}</span>
      </span>
      <span aria-hidden="true" className="h-1.5 overflow-hidden rounded-full bg-fill">
        <span className="block h-full rounded-full bg-action" style={{ width: `${Math.min(100, Math.round(share * 100))}%` }} />
      </span>
      <span className="text-subhead text-text-secondary">{word}</span>
    </div>
  )
}

function Count({ label, value }) {
  return (
    <div className="flex min-w-0 flex-col gap-2 rounded-card bg-page p-4">
      <span className="text-subhead text-text-secondary">{label}</span>
      <span className="text-title-3 tabular-nums">{value}</span>
    </div>
  )
}

// The administrator's landing page (screen S5 as changed by Decision 55 and Decision 154): the numbers for today, the switch for sign-up, and
// the pages. Everything here is a count; nothing names a student or shows anything a student wrote.
export function AdminHome() {
  const { signOut } = useAuth()
  const [overview, setOverview] = useState(null)
  const [loadError, setLoadError] = useState(null)
  const [switchError, setSwitchError] = useState(null)
  const [switching, setSwitching] = useState(false)

  const load = useCallback(async () => {
    setLoadError(null)
    try {
      setOverview(await getOverview())
    } catch (failure) {
      setLoadError(describe(failure))
    }
  }, [])

  useEffect(() => {
    load()
  }, [load])

  async function toggleSignUp(open) {
    setSwitching(true)
    setSwitchError(null)
    try {
      const signUp = await setSignUp(open)
      setOverview((current) => ({ ...current, signUp }))
    } catch (failure) {
      setSwitchError(describe(failure))
    } finally {
      setSwitching(false)
    }
  }

  return (
    <PublicPage wide>
      <section className={cardClass}>
        <h1 className="flex items-center gap-2 text-title-1">
          <ShieldCheck aria-hidden="true" strokeWidth={1.75} className="size-[1em] shrink-0" />
          Signed in as an administrator
        </h1>
        <p className="text-text-secondary">{ADMIN_INTRO}</p>

        <section aria-labelledby="today-title" className="flex flex-col gap-4">
          <h2 id="today-title" className="text-title-2">
            Today
          </h2>
          {loadError && (
            <div className="flex flex-col items-start gap-4">
              <ErrorMessage>{loadError}</ErrorMessage>
              <button type="button" onClick={load} className={secondaryButtonClass}>
                Try again
              </button>
            </div>
          )}
          {!loadError && overview === null && <p className="text-text-secondary">Loading today's numbers…</p>}
          {overview && (
            <>
              <div className="grid grid-cols-[repeat(auto-fit,minmax(11rem,1fr))] gap-3">
                <Limit label="Tokens used today" used={overview.tokens.usedToday} limit={overview.tokens.dailyBudget} unit="tokens" />
                <Limit label="Account emails, last 24 hours" used={overview.emails.sentLastDay} limit={overview.emails.limit} />
                <Count label="New accounts today" value={overview.accounts.newToday} />
                <Count label="Student accounts" value={overview.accounts.students} />
                <Count label="Deletions waiting" value={overview.accounts.pendingDeletion} />
                <Count label="Deactivated" value={overview.accounts.deactivated} />
              </div>
              <div className="flex flex-col gap-2 rounded-card bg-page p-4">
                <Switch
                  id="sign-up-switch"
                  checked={overview.signUp.open}
                  disabled={switching}
                  onChange={toggleSignUp}
                >
                  <span className="font-semibold">Anyone can create an account</span>
                  <span className="block text-subhead text-text-secondary">
                    {overview.signUp.open
                      ? 'Sign-up is open.'
                      : 'Sign-up is paused. People with accounts still sign in. Everyone who tries to join sees the same message.'}
                    {overview.signUp.setHere ? ' Set here, so it overrides the server setting.' : ' This is the server setting.'}
                  </span>
                </Switch>
                <div aria-live="polite">
                  <ErrorMessage>{switchError}</ErrorMessage>
                </div>
              </div>
              <p className={noteClass}>
                Knowledge base {overview.versions.knowledgeBase ?? 'not loaded'} · careers {overview.versions.careers ?? 'not loaded'} · consent
                version {overview.versions.consent}
              </p>
            </>
          )}
        </section>

        <ul className="flex flex-col divide-y divide-separator border-y border-separator">
          {ADMIN_SECTIONS.map((section) => (
            <li key={section.title} className="flex flex-col gap-2 py-4">
              <span className="text-headline">
                <TextLink to={section.path}>{section.title}</TextLink>
              </span>
              <span className="text-text-secondary">{section.description}</span>
            </li>
          ))}
        </ul>
        <button type="button" onClick={() => signOut()} className={secondaryButtonClass + ' self-start'}>
          <LogOut aria-hidden="true" strokeWidth={1.75} className="size-[1.25em]" />
          Sign out
        </button>
      </section>
    </PublicPage>
  )
}
