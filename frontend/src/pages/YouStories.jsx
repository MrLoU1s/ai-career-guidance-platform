import { useCallback, useEffect, useMemo, useState } from 'react'

import { deleteStory, getStories, saveRecordEntry, setAllStoriesState, setStoryState } from '../api.js'
import { Link } from 'react-router'

import { Button, buttonClass } from '../components/controls.jsx'
import { EMPTY_FORM, EntrySheet } from '../components/EntrySheet.jsx'
import { SegmentedControl } from '../components/SegmentedControl.jsx'
import { Sheet } from '../components/Sheet.jsx'
import { usePageHeader } from '../components/shell.jsx'
import { EmptyState, LoadFailed, Loading, SkeletonRows } from '../components/states.jsx'
import { TrashIcon } from '../components/AnimatedIcons.jsx'
import { ErrorMessage } from '../components/ui.jsx'
import { UndoNotice, useUndo } from '../components/UndoNotice.jsx'
import { clearDraft } from '../drafts.js'
import { describe } from '../errors.js'
import * as T from '../recordText.js'

const SHOWN = 5
const day = new Intl.DateTimeFormat('en-GB', { day: 'numeric', month: 'short', year: 'numeric' })
const dayOf = (instant) => (instant ? day.format(new Date(instant)) : '')

/** A group heading for where a story came from: the practice, the conversation, or nothing. */
function originLabel(origin) {
  if (origin?.type === 'practice') {
    return T.fromPractice(origin.title, dayOf(origin.at))
  }
  if (origin?.type === 'conversation') {
    return T.fromConversation(dayOf(origin.at))
  }
  return T.FROM_ELSEWHERE
}
const originKey = (origin) => (origin?.type && origin.id != null ? `${origin.type}:${origin.id}` : 'other')

/**
 * Stories (Sprint 8E.4; second-redesign-plan.md): the experiences the student kept from practice and conversations, on two tabs. "To file"
 * is a plain list grouped by the practice or conversation a story came from, the newest five shown, each with two text actions, "Add to
 * my record" (which opens the add sheet with the story written in, where the student picks Work, Project or Activity) and "Interviews
 * only". "All" is every story as a row of two lines with its state and date; a row opens the whole story in a sheet with its actions,
 * Delete included. One link keeps everything in "To file" for interviews only. A change that only moves a story shows the five-second
 * undo; the request is held on the device until it runs out, so the server never changes if the student undoes it.
 * A story still to file for 30 days is no longer offered in "To file" (the server decides); it stays under "All".
 */
export function YouStories() {
  usePageHeader({ subtitle: 'Kept from practice and conversations' })
  const [shelf, setShelf] = useState({ state: 'loading', toFile: [], all: [], memoryOn: true, error: null })
  const [tab, setTab] = useState('file')
  const [older, setOlder] = useState(false)
  const [opened, setOpened] = useState(null)
  const [adding, setAdding] = useState(null)
  const [problem, setProblem] = useState(null)
  // the change held for the five seconds: which stories it moves and to where, shown from the press
  const [held, setHeld] = useState(null)
  const undo = useUndo({ returnFocus: () => document.getElementById('stories-tabs') })

  const load = useCallback(() => {
    return getStories()
      .then((found) =>
        setShelf({ state: 'ready', toFile: found.toFile ?? [], all: found.all ?? [], memoryOn: found.memoryOn !== false, error: null }),
      )
      .catch((error) => setShelf((current) => ({ ...current, state: 'failed', error: describe(error) })))
  }, [])

  useEffect(() => {
    load()
  }, [load])

  function retry() {
    setShelf((current) => ({ ...current, state: 'loading', error: null }))
    return load()
  }

  /** The story as it now stands: its held move shown, a deletion hidden. */
  const view = useCallback(
    (story) => {
      if (undo.hides(`delete-${story.id}`)) {
        return null
      }
      if (held && undo.hides(held.key) && held.ids.has(story.id)) {
        return { ...story, state: held.state }
      }
      return story
    },
    [undo, held],
  )
  const all = useMemo(() => shelf.all.map(view).filter(Boolean), [shelf.all, view])
  const toFile = useMemo(() => shelf.toFile.map(view).filter((story) => story && story.state === 'to-file'), [shelf.toFile, view])

  function keepForInterviews(stories, words, key) {
    setProblem(null)
    const ids = new Set(stories.map((story) => story.id))
    setHeld({ key, ids, state: 'interviews' })
    undo.remove({
      key,
      words,
      commit: () => (stories.length === 1 ? setStoryState(stories[0].id, 'interviews') : setAllStoriesState('interviews')).then(load),
      onFailed: (error) => setProblem(describe(error)),
    })
  }

  function remove(story) {
    setProblem(null)
    undo.remove({
      key: `delete-${story.id}`,
      words: T.STORY_DELETED,
      commit: () => deleteStory(story.id).then(load),
      onFailed: (error) => setProblem(describe(error)),
    })
  }

  // grouped by where a story came from, in the order of the newest story of each group
  const shownToFile = older ? toFile : toFile.slice(0, SHOWN)
  const groups = []
  for (const story of shownToFile) {
    const key = originKey(story.origin)
    let group = groups.find((candidate) => candidate.key === key)
    if (!group) {
      group = { key, label: originLabel(story.origin), stories: [] }
      groups.push(group)
    }
    group.stories.push(story)
  }

  const tabs = [
    { value: 'file', label: T.TAB_TO_FILE },
    { value: 'all', label: T.TAB_ALL },
  ]

  return (
    <div className="flex max-w-content flex-col gap-4">
      <h1 className="sr-only">{T.STORIES_HEADING}</h1>
      <p className="text-text-secondary">{T.STORIES_HELP}</p>
      <div id="stories-tabs" tabIndex={-1}>
        <SegmentedControl kind="views" label={T.STORIES_HEADING} options={tabs} value={tab} onChange={setTab} idPrefix="stories" panelId={() => 'stories-panel'} />
      </div>
      {shelf.state === 'loading' && (
        <Loading what={T.LOADING_STORIES}>
          <SkeletonRows rows={3} />
        </Loading>
      )}
      {shelf.state === 'failed' && (
        <LoadFailed what="Your stories" onRetry={retry}>
          {shelf.error}
        </LoadFailed>
      )}
      <ErrorMessage>{problem}</ErrorMessage>
      {shelf.state === 'ready' && !shelf.memoryOn && (
        <EmptyState
          action={
            <Link to="/settings/memory" className={buttonClass('secondary')}>
              {T.OPEN_MEMORY}
            </Link>
          }
        >
          {T.STORIES_NEED_MEMORY}
        </EmptyState>
      )}

      {shelf.state === 'ready' && shelf.memoryOn && (
        <div id="stories-panel" role="tabpanel" aria-labelledby={`stories-tab-${tab}`} className="flex flex-col gap-4">
          {tab === 'file' && (
            <>
              {toFile.length === 0 && (
                <EmptyState>{shelf.all.length === 0 ? T.NO_STORIES : T.NOTHING_TO_FILE}</EmptyState>
              )}
              {toFile.length > 1 && (
                <button
                  type="button"
                  onClick={() => keepForInterviews(toFile, T.ALL_FOR_INTERVIEWS_DONE, 'keep-all')}
                  className="min-h-11 self-start rounded-control font-semibold text-action underline underline-offset-4 active:bg-fill"
                >
                  {T.keepAllForInterviews(toFile.length)}
                </button>
              )}
              {groups.map((group) => (
                <section key={group.key} aria-label={group.label} className="flex flex-col gap-1">
                  <h2 className="text-subhead font-semibold text-text-secondary">{group.label}</h2>
                  <ul className="flex flex-col divide-y divide-separator rounded-card bg-grouped px-4">
                    {group.stories.map((story) => (
                      <li key={story.id} className="flex flex-col gap-1 py-3">
                        <p className="wrap-anywhere">{story.text}</p>
                        <div className="flex flex-wrap gap-x-4">
                          <button
                            type="button"
                            onClick={() => setAdding(story)}
                            className="min-h-11 rounded-control font-semibold text-action active:bg-fill"
                            aria-label={`${T.ADD_STORY}: ${story.text}`}
                          >
                            {T.ADD_STORY}
                          </button>
                          <button
                            type="button"
                            onClick={() => keepForInterviews([story], T.STORY_FOR_INTERVIEWS_DONE, `state-${story.id}`)}
                            className="min-h-11 rounded-control font-semibold text-action active:bg-fill"
                            aria-label={`${T.INTERVIEWS_ONLY}: ${story.text}`}
                          >
                            {T.INTERVIEWS_ONLY}
                          </button>
                        </div>
                      </li>
                    ))}
                  </ul>
                </section>
              ))}
              {toFile.length > SHOWN && !older && (
                <button type="button" onClick={() => setOlder(true)} className="min-h-11 self-start rounded-control font-semibold text-action active:bg-fill">
                  {T.showOlder(toFile.length - SHOWN)}
                </button>
              )}
            </>
          )}
          {tab === 'all' && (
            <>
              {all.length === 0 && <EmptyState>{T.NO_STORIES}</EmptyState>}
              {all.length > 0 && (
                <ul aria-label={T.TAB_ALL} className="flex flex-col divide-y divide-separator rounded-card bg-grouped">
                  {all.map((story) => (
                    <li key={story.id}>
                      <button
                        type="button"
                        onClick={() => setOpened(story)}
                        className="flex min-h-14 w-full flex-col items-start gap-1 px-4 py-3 text-left transition-colors duration-(--duration-fast) ease-standard active:bg-fill active:duration-0"
                      >
                        <span className="line-clamp-2 wrap-anywhere">{story.text}</span>
                        <span className="text-footnote text-text-secondary">
                          {T.STATE_LABELS[story.state] ?? story.state} · {dayOf(story.changedAt)}
                        </span>
                      </button>
                    </li>
                  ))}
                </ul>
              )}
            </>
          )}
        </div>
      )}

      {opened && (
        <Sheet title={T.STORY_SHEET_TITLE} onClose={() => setOpened(null)}>
          <div className="flex flex-col gap-4">
            <p className="whitespace-pre-line wrap-anywhere">{opened.text}</p>
            <p className="text-subhead text-text-secondary">
              {originLabel(opened.origin)} · {T.STATE_LABELS[opened.state] ?? opened.state} · {dayOf(opened.changedAt)}
            </p>
            <div className="flex flex-wrap gap-2">
              {opened.state !== 'in-record' && (
                <Button
                  onClick={() => {
                    setAdding(opened)
                    setOpened(null)
                  }}
                >
                  {T.ADD_STORY}
                </Button>
              )}
              {opened.state !== 'interviews' && (
                <Button
                  onClick={() => {
                    keepForInterviews([opened], T.STORY_FOR_INTERVIEWS_DONE, `state-${opened.id}`)
                    setOpened(null)
                  }}
                >
                  {T.INTERVIEWS_ONLY}
                </Button>
              )}
              <Button
                kind="destructive"
                onClick={() => {
                  remove(opened)
                  setOpened(null)
                }}
              >
                <TrashIcon aria-hidden="true" className="size-[1.25em]" />
                {T.DELETE}
              </Button>
            </div>
          </div>
        </Sheet>
      )}

      {adding && (
        <EntrySheet
          title={T.FORM_ADD_HEADING}
          kinds={['work', 'project', 'activity']}
          draftKey={`record.story.${adding.id}`}
          initial={{ ...EMPTY_FORM, kind: 'work', lines: adding.text }}
          onClose={() => setAdding(null)}
          onSave={async (body) => {
            // shown as in the record from the press, and sent when the five seconds pass: Undo sends nothing (Decision 138)
            const story = adding
            const key = `record-${story.id}`
            setAdding(null)
            setOpened(null)
            setProblem(null)
            setHeld({ key, ids: new Set([story.id]), state: 'in-record' })
            undo.remove({
              key,
              words: T.ADDED_TO_RECORD,
              commit: () =>
                saveRecordEntry(body, 'story')
                  .then(() => setStoryState(story.id, 'in-record'))
                  // what was typed stays on the device through an Undo, and goes once the entry is saved
                  .then(() => clearDraft(`record.story.${story.id}`))
                  .then(load),
              onFailed: (error) => setProblem(describe(error) ?? Object.values(error?.fieldErrors ?? {})[0] ?? null),
            })
          }}
        />
      )}
      <UndoNotice undo={undo} />
    </div>
  )
}
