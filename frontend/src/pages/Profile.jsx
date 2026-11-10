import { useRef, useState } from 'react'
import { BookOpen, Brain, Camera, Compass, Lightbulb, Pencil, ShieldAlert, Star } from 'lucide-react'

import { PhotoSheet } from '../components/PhotoSheet.jsx'
import { Row, RowGroup } from '../components/ListRows.jsx'
import { LoadFailed, Loading, SkeletonCard } from '../components/states.jsx'
import { UserAvatar } from '../components/UserAvatar.jsx'
import { ErrorMessage, inputClass } from '../components/ui.jsx'
import { describe } from '../errors.js'
import { saveIdentity, useIdentity } from '../identity.js'
import { useProfileSummary } from '../profileEditor.js'

/** The first few entries of a list, as a line under a row. */
const preview = (items, none) => (items.length === 0 ? none : items.slice(0, 4).join(', ') + (items.length > 4 ? '…' : ''))

/**
 * You (the redesign, phase 3): a hub, not a long form. The photo (a tap opens a sheet), the name (a tap edits it where it stands; Enter or
 * leaving the box saves it), the programme, then three short lists that each open a focused screen: About you, From your practice and the
 * Assistant's memory. Everything on those screens saves itself (T-21), so there is no Save here either.
 */
export function Profile() {
  const identity = useIdentity()
  const summary = useProfileSummary()
  const [photoOpen, setPhotoOpen] = useState(false)
  const [editing, setEditing] = useState(false)
  const [name, setName] = useState('')
  const [problem, setProblem] = useState(null)
  const photoButton = useRef(null)
  const draft = summary.draft

  async function commit() {
    if (!editing) {
      return
    }
    setEditing(false)
    const next = name.trim()
    if (next === (identity.name ?? '')) {
      return
    }
    try {
      setProblem(null)
      await saveIdentity({ name: next })
    } catch (error) {
      setProblem(describe(error))
    }
  }

  return (
    <div className="flex max-w-content flex-col gap-6">
      <h1 className="sr-only">You</h1>
      <div className="flex flex-col items-center gap-2 pt-2 text-center">
        <button
          ref={photoButton}
          type="button"
          aria-label="Change your photo"
          onClick={() => setPhotoOpen(true)}
          className="relative inline-flex size-[5.25rem] items-center justify-center rounded-full"
        >
          <UserAvatar size="xl" />
          <span aria-hidden="true" className="absolute -right-1 -bottom-1 inline-flex size-8 items-center justify-center rounded-full bg-action text-on-action ring-4 ring-page">
            <Camera strokeWidth={1.75} className="size-4" />
          </span>
        </button>
        {editing ? (
          <>
            <label htmlFor="your-name" className="sr-only">
              Your name
            </label>
            <input
              id="your-name"
              value={name}
              maxLength={80}
              autoFocus
              onChange={(event) => setName(event.target.value)}
              onBlur={commit}
              onKeyDown={(event) => {
                if (event.key === 'Enter') {
                  event.preventDefault()
                  commit()
                }
                if (event.key === 'Escape') {
                  setEditing(false)
                }
              }}
              className={`${inputClass} max-w-content text-center`}
            />
          </>
        ) : (
          <button
            type="button"
            onClick={() => {
              setName(identity.name ?? '')
              setEditing(true)
            }}
            className="inline-flex min-h-11 items-center gap-2 rounded-control px-3 text-title-2"
          >
            {identity.name ?? 'Add your name'}
            <Pencil aria-hidden="true" strokeWidth={1.75} className="size-4 text-text-secondary" />
          </button>
        )}
        <ErrorMessage>{problem}</ErrorMessage>
        <p className="text-subhead text-text-secondary">{draft.programme || 'Add your programme under About you'}</p>
      </div>

      {summary.load === 'loading' && (
        <Loading what="Loading your profile…">
          <SkeletonCard lines={3} />
        </Loading>
      )}
      {summary.load === 'failed' && (
        <LoadFailed what="Your profile" onRetry={summary.fetchProfile}>
          {summary.error}
        </LoadFailed>
      )}

      <RowGroup label="About you">
        <Row
          to="/you/about"
          icon={Star}
          title="Skills, interests, courses"
          subtitle={summary.load === 'ready' ? preview([...draft.declaredSkills, ...draft.interests], 'Nothing added yet') : null}
        />
        <Row
          to="/you/work"
          icon={Compass}
          title="The work I want"
          subtitle={summary.load === 'ready' ? preview(draft.aspiration ? [draft.aspiration] : [], 'Not written yet') : null}
        />
        <Row
          to="/you/limits"
          icon={ShieldAlert}
          title="Limits on your plans"
          subtitle={summary.load === 'ready' ? `${draft.personalConstraints.length} chosen` : null}
        />
      </RowGroup>

      <RowGroup label="From your practice">
        <Row to="/you/stories" icon={BookOpen} title="Stories for interviews" subtitle="Experiences kept from practice and conversations" />
        <Row to="/you/interests" icon={Lightbulb} title="Interest check" subtitle="What you enjoy, as the check saw it" />
      </RowGroup>

      <RowGroup label="Assistant" note="Also under Settings, then Memory. Everything you change saves itself.">
        <Row to="/settings/memory" icon={Brain} title="What I remember about you" subtitle="Goals, strengths, limits and more" />
      </RowGroup>

      {photoOpen && <PhotoSheet onClose={() => setPhotoOpen(false)} returnFocus={() => photoButton.current} />}
    </div>
  )
}
