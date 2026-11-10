import { Checkbox, choiceRowClass } from '../components/controls.jsx'
import { LoadFailed, Loading, SkeletonCard } from '../components/states.jsx'
import { ErrorMessage, FieldError } from '../components/ui.jsx'
import { usePageHeader } from '../components/shell.jsx'
import { errorsFor, useProfileEditor } from '../profileEditor.js'
import { PROFILE_NOTICE, ROUTE_PREFERENCES } from '../routePreferences.js'

/** Limits on your plans (the redesign, phase 3): the ways in the student would not take, ticked, saved as they tick. */
export function YouLimits() {
  const editor = useProfileEditor()
  usePageHeader({ subtitle: 'Ways in you would not take' })
  const preferences = errorsFor(editor.fieldErrors, 'personalConstraints')

  return (
    <div className="flex max-w-content flex-col gap-4">
      <h1 className="sr-only">Limits on your plans</h1>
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
        <section aria-label="Limits on your plans" className="flex flex-col gap-4">
          <fieldset className="flex flex-col gap-1 rounded-card bg-grouped p-4">
            <legend className="sr-only">Ways in you would take</legend>
            {ROUTE_PREFERENCES.map((preference) => (
              <label key={preference.id} htmlFor={`preference-${preference.id}`} className={choiceRowClass}>
                <Checkbox
                  id={`preference-${preference.id}`}
                  checked={editor.draft.personalConstraints.includes(preference.id)}
                  onChange={(event) => editor.togglePreference(preference.id, event.target.checked)}
                />
                {preference.label}
              </label>
            ))}
          </fieldset>
          <p className="text-footnote text-text-secondary">{PROFILE_NOTICE}</p>
          <div aria-live="polite" className="flex flex-col gap-2">
            <FieldError>{preferences.list}</FieldError>
            {Object.entries(preferences.entries).map(([index, message]) => (
              <FieldError key={index}>{message}</FieldError>
            ))}
            <ErrorMessage>{editor.error?.message ?? null}</ErrorMessage>
          </div>
          <p role="status" className="text-subhead text-text-secondary">
            {editor.busy !== null ? 'Saving…' : editor.saved !== null ? 'Saved' : ''}
          </p>
        </section>
      )}
    </div>
  )
}
