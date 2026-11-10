import { PicturePanel } from '../components/PicturePanel.jsx'
import { LoadFailed, Loading, SkeletonCard } from '../components/states.jsx'
import { ErrorMessage, FieldError, inputClass } from '../components/ui.jsx'
import { usePageHeader } from '../components/shell.jsx'
import { ASPIRATION_AUTOSAVE, ASPIRATION_CONSENT, ASPIRATION_HINT, ASPIRATION_TITLE } from '../aspiration.js'
import { PROFILE_LIMITS as LIMITS } from '../profileLimits.js'
import { KNOWN_PATHS, useProfileEditor } from '../profileEditor.js'

/**
 * The work I want (the redesign, phase 3): two halves on one screen. The student's own words on top, saved as they type (Decision 73);
 * below, what the assistant understood from the conversations and the interest check, each line one the student can flip, soften or remove.
 */
export function YouWork() {
  const editor = useProfileEditor()
  const { draft, edit, fieldErrors } = editor
  usePageHeader({ subtitle: 'In your words, and what the assistant understood' })

  const aspirationError = fieldErrors.aspiration
  // Anything the server names that the screen has no place for is still shown, never dropped.
  const elsewhere = Object.entries(fieldErrors).filter(([field]) => !KNOWN_PATHS.some((path) => field === path || field.startsWith(`${path}[`)))

  return (
    <div className="flex max-w-content flex-col gap-6">
      <h1 className="sr-only">The work I want</h1>
      {editor.load === 'loading' && (
        <Loading what="Loading your profile…">
          <SkeletonCard lines={3} />
        </Loading>
      )}
      {editor.load === 'failed' && (
        <LoadFailed what="Your profile" onRetry={editor.fetchProfile}>
          {editor.loadError}
        </LoadFailed>
      )}
      {editor.load === 'ready' && (
        <section className="flex flex-col gap-3">
          <h2 className="text-subhead font-semibold text-text-secondary">
            <label htmlFor="aspiration">{ASPIRATION_TITLE}</label>
          </h2>
          <textarea
            id="aspiration"
            rows={4}
            value={draft.aspiration}
            onChange={(event) => edit({ aspiration: event.target.value }, 'aspiration')}
            aria-invalid={Boolean(aspirationError)}
            aria-describedby={`aspiration-hint aspiration-consent aspiration-autosave${aspirationError ? ' aspiration-error' : ''}`}
            className={inputClass}
          />
          <p id="aspiration-hint" className="text-footnote text-text-secondary">
            {ASPIRATION_HINT} Up to {LIMITS.maxAspirationLength} characters; {draft.aspiration.length} so far.
          </p>
          <p id="aspiration-consent" className="text-footnote text-text-secondary">
            {ASPIRATION_CONSENT}
          </p>
          <p id="aspiration-autosave" className="text-footnote text-text-secondary">
            {ASPIRATION_AUTOSAVE}
          </p>
          <FieldError id="aspiration-error">{aspirationError}</FieldError>
          <div aria-live="polite" className="flex flex-col gap-2">
            <ErrorMessage>{editor.error?.message ?? null}</ErrorMessage>
            {elsewhere.map(([field, message]) => (
              <FieldError key={field}>{`${field}: ${message}`}</FieldError>
            ))}
          </div>
          <p role="status" className="text-subhead text-text-secondary">
            {editor.busy !== null ? 'Saving…' : editor.saved !== null ? 'Saved' : ''}
          </p>
        </section>
      )}
      <PicturePanel />
    </div>
  )
}
