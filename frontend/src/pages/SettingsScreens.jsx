import { useEffect, useRef, useState } from 'react'
import { Camera, KeyRound, Mail } from 'lucide-react'

import { downloadMyData, requestPasswordReset } from '../api.js'
import { useAuth } from '../auth/AuthContext.jsx'
import { AccountDeletionPanel } from '../components/AccountDeletionPanel.jsx'
import { CodeStep } from '../components/CodeStep.jsx'
import { AppearanceSettings } from '../components/AppearanceSettings.jsx'
import { ConsentStatement } from '../components/ConsentStatement.jsx'
import { LogoMark, Wordmark } from '../components/LogoMark.jsx'
import { Row, RowGroup } from '../components/ListRows.jsx'
import { PhotoSheet } from '../components/PhotoSheet.jsx'
import { SegmentedControl } from '../components/SegmentedControl.jsx'
import { SessionsPanel } from '../components/SessionsPanel.jsx'
import { usePageHeader } from '../components/shell.jsx'
import { UserAvatar } from '../components/UserAvatar.jsx'
import { ErrorMessage, inputClass, noteClass, secondaryButtonClass } from '../components/ui.jsx'
import { describe } from '../errors.js'
import { loadIdentity, saveIdentity, useIdentity } from '../identity.js'

/** Account (the redesign, phase 5): the photo, the name, the email, the password and how the app addresses the student. */
export function SettingsAccount() {
  const identity = useIdentity()
  const [photoOpen, setPhotoOpen] = useState(false)
  const [name, setName] = useState(null)
  const [problem, setProblem] = useState(null)
  const [reset, setReset] = useState(null)
  const photoButton = useRef(null)
  usePageHeader({ subtitle: 'Name, photo, email, password' })
  useEffect(() => {
    loadIdentity()
  }, [])

  async function keep(change) {
    setProblem(null)
    try {
      await saveIdentity(change)
    } catch (error) {
      setProblem(describe(error))
    }
  }

  async function sendLink() {
    setReset(null)
    setProblem(null)
    try {
      // Decision 134: a six-digit code, not a link; the next step asks for it here, then the password is chosen
      await requestPasswordReset(identity.email)
      setReset(identity.email)
    } catch (error) {
      setProblem(describe(error))
    }
  }

  const shown = name ?? identity.name ?? ''
  if (reset) {
    return (
      <div className="flex max-w-content flex-col gap-6">
        <CodeStep email={reset} purpose="reset" onResend={() => requestPasswordReset(reset)} onBack={() => setReset(null)} />
      </div>
    )
  }
  return (
    <div className="flex max-w-content flex-col gap-6">
      <h1 className="sr-only">Account</h1>
      <div className="flex flex-col items-center gap-3 pt-2">
        <UserAvatar size="xl" />
        <button
          ref={photoButton}
          type="button"
          onClick={() => setPhotoOpen(true)}
          className="inline-flex min-h-11 items-center gap-2 rounded-full bg-grouped px-4 text-subhead font-semibold text-action active:bg-fill"
        >
          <Camera aria-hidden="true" strokeWidth={1.75} className="size-4" />
          Change photo
        </button>
      </div>

      <section className="flex flex-col gap-2">
        <h2 className="px-1 text-subhead font-semibold text-text-secondary">Profile</h2>
        <div className="flex flex-col gap-1 rounded-card bg-grouped px-4 py-3">
          <label htmlFor="account-name" className="text-subhead text-text-secondary">
            Name
          </label>
          <input
            id="account-name"
            value={shown}
            maxLength={80}
            onChange={(event) => setName(event.target.value)}
            onBlur={() => {
              if (name !== null && name.trim() !== (identity.name ?? '')) {
                keep({ name: name.trim() })
              }
              setName(null)
            }}
            onKeyDown={(event) => event.key === 'Enter' && event.currentTarget.blur()}
            className={`${inputClass} in-[.bg-grouped]:bg-page`}
          />
        </div>
        <RowGroup>
          <Row icon={Mail} title="Email" subtitle={identity.email ?? '…'} chevron={false} onClick={undefined} />
          <Row icon={KeyRound} title="Password" subtitle="Send me a code to choose a new one" chevron={false} onClick={sendLink} />
        </RowGroup>
        <div aria-live="polite" className="flex flex-col gap-1 px-1">
          <ErrorMessage>{problem}</ErrorMessage>
        </div>
        <p className="px-1 text-footnote text-text-secondary">Your name and photo appear in the app only. They are never sent to the language model.</p>
      </section>

      <section className="flex flex-col gap-2">
        <h2 className="px-1 text-subhead font-semibold text-text-secondary">Address you as</h2>
        <SegmentedControl
          label="Address you as"
          value={identity.addressAs}
          onChange={(addressAs) => keep({ addressAs })}
          options={[
            { value: 'FIRST_NAME', label: 'First name' },
            { value: 'FULL_NAME', label: 'Full name' },
            { value: 'NONE', label: 'Nothing' },
          ]}
        />
      </section>
      {photoOpen && <PhotoSheet onClose={() => setPhotoOpen(false)} returnFocus={() => photoButton.current} />}
    </div>
  )
}

/** Appearance (the redesign, phase 5). */
export function SettingsAppearance() {
  usePageHeader({ subtitle: 'Look, accent, typeface, density' })
  return (
    <>
      <h1 className="sr-only">Appearance</h1>
      <AppearanceSettings />
    </>
  )
}

/** Signed-in devices (the redesign, phase 5). */
export function SettingsDevices() {
  usePageHeader({ subtitle: 'See them, or sign out of all' })
  return (
    <div className="flex max-w-content flex-col gap-4">
      <h1 className="sr-only">Signed-in devices</h1>
      <SessionsPanel />
    </div>
  )
}

/** The consent statement, in full and as it stands (the redesign, phase 5; it is the statement the student agreed to). */
export function SettingsConsent() {
  usePageHeader({ subtitle: 'What is kept and what leaves the server' })
  return (
    <div className="flex max-w-content flex-col gap-4">
      <h1 className="sr-only">Consent statement</h1>
      <ConsentStatement id="settings-consent" titleId="settings-consent-title" title="The full statement" />
    </div>
  )
}

/** The words of "Download my data" (Decision 154), kept here so the screen and its test say the same. */
export const DATA_DOWNLOADED = 'Your copy was downloaded. Keep it somewhere private: it holds what you wrote.'

/**
 * Download my data (Decision 154): the student's own copy of everything the platform holds about them, as one file. It is built when asked and
 * kept nowhere. Because it holds everything, it needs a sign-in from the last few minutes, and it can be asked for once an hour; the server
 * says which when it refuses, and the words are shown as sent.
 */
export function SettingsData() {
  usePageHeader({ subtitle: 'A copy of everything kept about you' })
  const { signOut } = useAuth()
  const [busy, setBusy] = useState(false)
  const [done, setDone] = useState(false)
  const [problem, setProblem] = useState(null)
  const [needsSignIn, setNeedsSignIn] = useState(false)

  async function download() {
    setBusy(true)
    setDone(false)
    setProblem(null)
    setNeedsSignIn(false)
    try {
      const blob = await downloadMyData()
      const link = document.createElement('a')
      const url = URL.createObjectURL(blob)
      link.href = url
      link.download = `tunzacv-my-data-${new Date().toISOString().slice(0, 10)}.json`
      document.body.appendChild(link)
      link.click()
      link.remove()
      URL.revokeObjectURL(url)
      setDone(true)
    } catch (failure) {
      setNeedsSignIn(failure?.status === 403)
      setProblem(describe(failure))
    } finally {
      setBusy(false)
    }
  }

  return (
    <div className="flex max-w-content flex-col gap-6">
      <h1 className="sr-only">Download my data</h1>
      <p className="text-text-secondary">
        One file with everything TunzaCV keeps about your account: what you wrote or chose (your profile, record, CV versions, conversations,
        what the assistant remembers, your interest check and interview practice), what the platform made for you, and the size of the calls
        made on your behalf. It holds no password and nothing about anyone else.
      </p>
      <p className="text-text-secondary">
        It is built when you ask and is not kept on the server. Because it holds so much, you need to have signed in within the last 15
        minutes, and you can download it once an hour.
      </p>
      <div aria-live="polite" className="flex flex-col gap-3">
        <ErrorMessage>{problem}</ErrorMessage>
        {done && (
          <p role="status" className={noteClass}>
            {DATA_DOWNLOADED}
          </p>
        )}
      </div>
      <div className="flex flex-wrap gap-3">
        <button type="button" disabled={busy} onClick={download} className={secondaryButtonClass}>
          {busy ? 'Preparing your copy…' : 'Download my data'}
        </button>
        {needsSignIn && (
          <button type="button" onClick={() => signOut()} className={secondaryButtonClass}>
            Sign out to sign in again
          </button>
        )}
      </div>
    </div>
  )
}

/** Delete my account (the redesign, phase 5): the same two steps as before, a sheet that names the date, then the press. */
export function SettingsDelete() {
  usePageHeader({ subtitle: 'Restorable for 14 days' })
  return (
    <div className="flex max-w-content flex-col gap-4">
      <h1 className="sr-only">Delete my account</h1>
      <AccountDeletionPanel />
    </div>
  )
}

/** TunzaCV (the redesign, phase 6): the mark, the name and the app icon, in the accent the student chose. */
export function SettingsAbout() {
  usePageHeader({ subtitle: 'The mark, the name and the app icon' })
  return (
    <div className="flex max-w-content flex-col gap-6">
      <h1 className="sr-only">TunzaCV</h1>
      <div className="flex flex-col items-center gap-4 rounded-card bg-grouped p-8">
        <LogoMark size={96} />
        <Wordmark size={30} />
      </div>
      <p className="text-text-secondary">
        A sprout rising from a baseline. Tunza is Swahili for nurture; the baseline is the first line of a page, so the mark reads as a career grown
        from your CV. It takes the accent you chose in Appearance.
      </p>
      <RowGroup label="Where it appears">
        <Row leading={<LogoMark size={28} />} title="Headers and the tab bar" subtitle="The mark alone, in your accent" chevron={false} />
        <Row leading={<Wordmark size={17} />} title="Sign-in and sign-up" subtitle="The mark and the name, stacked" chevron={false} />
      </RowGroup>
    </div>
  )
}
