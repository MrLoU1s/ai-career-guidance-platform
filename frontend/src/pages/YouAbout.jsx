import { ChevronDown } from 'lucide-react'

import { EntryGroup } from '../components/EntryGroup.jsx'
import { LoadFailed, Loading, SkeletonCard } from '../components/states.jsx'
import { ErrorMessage, FieldError, inputClass } from '../components/ui.jsx'
import { usePageHeader } from '../components/shell.jsx'
import { PROFILE_LIMITS as LIMITS } from '../profileLimits.js'
import { KNOWN_PATHS, errorsFor, useProfileEditor } from '../profileEditor.js'

/** One accordion group: its name, how many it holds, and a chevron. Only one is open at a time (a details group shares a name). */
function Group({ id, title, count, children, open = false }) {
  return (
    <details name="about-groups" open={open} className="group border-t border-separator first:border-t-0">
      <summary className="flex min-h-14 cursor-pointer list-none items-center gap-2 px-1 [&::-webkit-details-marker]:hidden">
        <h2 id={`${id}-title`} className="grow font-semibold">
          {title}
        </h2>
        <span className="text-subhead text-text-secondary">{count}</span>
        <ChevronDown aria-hidden="true" strokeWidth={1.75} className="size-5 text-text-secondary transition-transform duration-(--duration-fast) group-open:rotate-180" />
      </summary>
      <div className="pb-4">{children}</div>
    </details>
  )
}

/**
 * About you (the redesign, phase 3): the programme, then skills, interests and courses as groups that open one at a time, each with its
 * count. The hints are said once, as a footnote inside the group. Everything saves itself a moment after the last change (T-21).
 */
export function YouAbout() {
  const editor = useProfileEditor()
  const { draft, edit, fieldErrors } = editor
  usePageHeader({ subtitle: editor.busy !== null ? 'Saving…' : 'Saves itself' })

  if (editor.load === 'loading') {
    return (
      <div className="flex max-w-content flex-col gap-4">
        <h1 className="sr-only">Skills, interests, courses</h1>
        <Loading what="Loading your profile…">
          <SkeletonCard lines={3} />
        </Loading>
      </div>
    )
  }
  if (editor.load === 'failed') {
    return (
      <div className="flex max-w-content flex-col gap-4">
        <h1 className="sr-only">Skills, interests, courses</h1>
        <LoadFailed what="Your profile" onRetry={editor.fetchProfile}>
          {editor.loadError}
        </LoadFailed>
      </div>
    )
  }

  const skills = errorsFor(fieldErrors, 'declaredSkills')
  const interests = errorsFor(fieldErrors, 'interests')
  const courses = errorsFor(fieldErrors, 'courseHistory.courses')
  const programmeError = fieldErrors['courseHistory.programme']
  const problem = editor.error?.message ?? null
  // Anything the server names that the screen has no place for is still shown, never dropped.
  const elsewhere = Object.entries(fieldErrors).filter(([field]) => !KNOWN_PATHS.some((path) => field === path || field.startsWith(`${path}[`)))

  return (
    <div className="flex max-w-content flex-col gap-4">
      <h1 className="sr-only">Skills, interests, courses</h1>
      <div className="flex flex-col gap-2 rounded-card bg-grouped p-4">
        <label htmlFor="programme" className="text-subhead font-semibold text-text-secondary">
          Programme
        </label>
        <input
          id="programme"
          type="text"
          value={draft.programme}
          onChange={(event) => edit({ programme: event.target.value }, 'courseHistory.programme')}
          aria-invalid={Boolean(programmeError)}
          aria-describedby={`programme-hint${programmeError ? ' programme-error' : ''}`}
          className={`${inputClass} in-[.bg-grouped]:bg-page`}
        />
        <p id="programme-hint" className="text-footnote text-text-secondary">
          Needed for recommendations. Up to {LIMITS.maxProgrammeLength} characters.
        </p>
        <FieldError id="programme-error">{programmeError}</FieldError>
      </div>

      <div className="rounded-card bg-grouped px-4">
        <Group id="skills" title="Skills" count={draft.declaredSkills.length} open>
          <EntryGroup
            bare
            id="skills"
            title="Skills"
            entries={draft.declaredSkills}
            onChange={(entries) => edit({ declaredSkills: entries }, 'declaredSkills')}
            addLabel="Add a skill"
            hint={`One skill per entry, up to ${LIMITS.maxSkillLength} characters. Up to ${LIMITS.maxSkills} skills.`}
            error={skills.list}
            entryErrors={skills.entries}
          />
        </Group>
        <Group id="interests" title="Interests" count={draft.interests.length}>
          <EntryGroup
            bare
            id="interests"
            title="Interests"
            entries={draft.interests}
            onChange={(entries) => edit({ interests: entries }, 'interests')}
            addLabel="Add an interest"
            hint={`One interest per entry, up to ${LIMITS.maxInterestLength} characters. Up to ${LIMITS.maxInterests} interests.`}
            error={interests.list}
            entryErrors={interests.entries}
          />
        </Group>
        <Group id="courses" title="Courses" count={draft.courses.length}>
          <EntryGroup
            bare
            id="courses"
            title="Course history"
            entries={draft.courses}
            onChange={(entries) => edit({ courses: entries }, 'courseHistory.courses')}
            addLabel="Add a course name"
            hint={`Optional, up to ${LIMITS.maxCourseLength} characters each. Up to ${LIMITS.maxCourses} courses.`}
            error={courses.list}
            entryErrors={courses.entries}
          />
        </Group>
      </div>

      <div aria-live="polite" className="flex flex-col gap-2">
        <ErrorMessage>{problem}</ErrorMessage>
        {elsewhere.map(([field, message]) => (
          <FieldError key={field}>{`${field}: ${message}`}</FieldError>
        ))}
        <p role="status" className="text-subhead text-text-secondary">
          {editor.busy !== null ? 'Saving…' : editor.saved !== null ? 'Saved' : ''}
        </p>
      </div>
    </div>
  )
}
