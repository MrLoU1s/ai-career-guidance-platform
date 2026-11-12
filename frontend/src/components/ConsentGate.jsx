import { useEffect, useState } from 'react'

import { acceptConsent, getConsent } from '../api.js'
import { useAuth } from '../auth/AuthContext.jsx'
import { CONSENT_CHECKBOX_LABEL, CONSENT_NEEDED } from '../consent.js'
import { CONSENT_CHANGES, changesSince } from '../consentChanges.js'
import { describe } from '../errors.js'
import { ConsentStatement } from './ConsentStatement.jsx'
import { Checkbox, choiceRowClass } from './controls.jsx'
import { MissingNote, useMissing } from './missing.jsx'
import { Brand, ErrorMessage, PrimaryButton, secondaryButtonClass } from './ui.jsx'

export const RECONSENT_TITLE = 'The consent statement has changed'
// What has changed is said under "What has changed", one sentence for each version the student has not agreed to (consentChanges.js): the
// server tells the card which version the account last agreed to (Decision 126; T-16). The statement itself is below it, in full.
export const RECONSENT_CHANGED_HEADING = 'What has changed'
export const RECONSENT_CHANGED = CONSENT_CHANGES[8]
export const RECONSENT_INTRO =
  'Read the statement below and agree to continue. Your account and everything saved in it are as you left them.'
export const RECONSENT_STATEMENT_TITLE = 'The full statement'

/**
 * Holds back the student screens until the signed-in student has agreed to the current consent statement (v2 plan 6.3).
 * An account that agreed to an older version sees the new statement at its next sign-in. The server refuses the model to such an
 * account in any case, so this screen explains the refusal rather than being the only guard. While the answer is awaited the
 * screens are shown, since they only read what the student already has; if the status cannot be read they stay, and the
 * server's refusal stands.
 */
export function ConsentGate({ children }) {
  const { signOut } = useAuth()
  const [state, setState] = useState('checking')
  const [agreed, setAgreed] = useState(false)
  const [changes, setChanges] = useState([])
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState(null)
  const toAgree = useMissing([{ field: 'reconsent', missing: !agreed, say: CONSENT_NEEDED }])

  useEffect(() => {
    let live = true
    getConsent()
      .then((status) => {
        if (live) {
          setChanges(changesSince(status?.agreedVersion, status?.version))
          setState(status?.agreed === false ? 'needed' : 'ok')
        }
      })
      .catch(() => live && setState('ok'))
    return () => {
      live = false
    }
  }, [])

  async function accept(event) {
    event.preventDefault()
    if (busy || toAgree.check()) {
      return
    }
    setBusy(true)
    setError(null)
    try {
      await acceptConsent()
      setState('ok')
    } catch (failure) {
      setError(describe(failure))
      setBusy(false)
    }
  }

  if (state !== 'needed') {
    return children
  }
  return (
    <main className="flex min-h-dvh flex-col items-center px-4 py-12">
      <div className="flex w-full max-w-reading flex-col gap-8">
        <Brand />
        <form noValidate onSubmit={accept} className="flex flex-col gap-6 rounded-card bg-grouped p-4 sm:p-8">
          <h1 className="text-title-1">{RECONSENT_TITLE}</h1>
          <section aria-labelledby="reconsent-changed" className="flex flex-col gap-2">
            <h2 id="reconsent-changed" className="text-title-2">
              {RECONSENT_CHANGED_HEADING}
            </h2>
            {changes.length === 1 ? (
              <p>{changes[0]}</p>
            ) : (
              <ul className="flex list-disc flex-col gap-2 pl-6">
                {changes.map((sentence) => (
                  <li key={sentence}>{sentence}</li>
                ))}
              </ul>
            )}
          </section>
          <p>{RECONSENT_INTRO}</p>
          <div aria-live="polite">
            <ErrorMessage>{error}</ErrorMessage>
          </div>
          <ConsentStatement id="reconsent-statement" titleId="reconsent-title" title={RECONSENT_STATEMENT_TITLE} surface="page" />
          {/* the way to agree stays at the foot of the screen while the statement is read (Decision 131), so it is never a long scroll away */}
          <div className="sticky bottom-0 -mx-4 flex flex-col gap-3 border-t border-separator bg-grouped px-4 py-3 sm:-mx-8 sm:px-8">
          <div className="flex flex-col gap-2">
            <label htmlFor="reconsent" className={choiceRowClass}>
              <Checkbox
                id="reconsent"
                checked={agreed}
                onChange={(event) => setAgreed(event.target.checked)}
                {...toAgree.field('reconsent', 'reconsent-statement')}
              />
              {CONSENT_CHECKBOX_LABEL}
            </label>
            <MissingNote need={toAgree} field="reconsent" />
          </div>
          <PrimaryButton type="submit" busy={busy}>
            {busy ? 'Saving…' : 'Agree and continue'}
          </PrimaryButton>
          </div>
          <button type="button" className={secondaryButtonClass} onClick={signOut}>
            Sign out instead
          </button>
        </form>
      </div>
    </main>
  )
}
