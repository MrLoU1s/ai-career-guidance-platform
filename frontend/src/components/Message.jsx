import { Fragment, useState } from 'react'
import { Link } from 'react-router'

import { rateAnswer } from '../api.js'
import { destinationOf } from '../chat/actions.js'
import {
  CANCEL,
  EDIT,
  EDIT_LABEL,
  NEXT_VERSION,
  PREVIOUS_VERSION,
  REGENERATE,
  SAVE_EDIT,
  STOPPED,
  WEB_READ,
  WEB_SOURCES,
  versionOf,
} from '../chat/copy.js'
import { hideMarkers, splitMarkers } from '../chat/markers.js'
import { Cards } from './Cards.jsx'
import { TextLink } from './ui.jsx'

/**
 * Model output is untrusted text (the specification's rule R3). It is shown as plain paragraphs, split where the
 * text has a blank line, through React's escaping: no HTML, no markdown, no links made from what the model wrote.
 */
export function paragraphs(content) {
  return content
    .split(/\n{2,}/)
    .map((paragraph) => paragraph.trim())
    .filter((paragraph) => paragraph !== '')
}

const sourceId = (messageId, position) => `message-${messageId}-source-${position}`
const webId = (messageId, number) => `message-${messageId}-web-${number}`

// Item X3: connective copy (Decision 52(a)) for the vote under an answer.
export const RATE_QUESTION = 'Was this helpful?'
export const RATE_YES = 'Helpful'
export const RATE_NO = 'Not helpful'
export const RATE_FAILED = 'Your answer could not be saved. Please try again.'

/**
 * "Helpful / not helpful" under an answer built from documents (item X3). Pressing the vote again takes it back. The vote is the
 * student's own, kept with the message; a "not helpful" also adds one to a count that holds no name and no text, which tells the
 * researcher what the knowledge base is missing.
 */
function Rating({ conversationId, messageId, helpful }) {
  const [vote, setVote] = useState(helpful ?? null)
  const [busy, setBusy] = useState(false)
  const [failed, setFailed] = useState(false)

  async function choose(value) {
    const next = vote === value ? null : value
    setBusy(true)
    setFailed(false)
    try {
      await rateAnswer(conversationId, messageId, next)
      setVote(next)
    } catch {
      setFailed(true)
    } finally {
      setBusy(false)
    }
  }

  const pill =
    'rounded-full border border-primary px-4 py-1 text-ink transition duration-150 hover:bg-muted-bg disabled:cursor-not-allowed disabled:opacity-60'
  return (
    <div role="group" aria-label={RATE_QUESTION} className="flex flex-wrap items-center gap-2 text-muted-ink">
      <span>{RATE_QUESTION}</span>
      {[
        [RATE_YES, true],
        [RATE_NO, false],
      ].map(([label, value]) => (
        <button
          key={label}
          type="button"
          disabled={busy}
          aria-pressed={vote === value}
          onClick={() => choose(value)}
          className={`${pill} ${vote === value ? 'bg-tint' : 'bg-surface'}`}
        >
          {label}
        </button>
      ))}
      {failed && (
        <span role="alert" className="text-destructive">
          {RATE_FAILED}
        </span>
      )}
    </div>
  )
}

/** Takes the student to the entry of the sources line that a marker points at, and puts the keyboard focus there. */
function goToSource(event, id) {
  const entry = document.getElementById(id)
  if (entry !== null) {
    event.preventDefault()
    entry.scrollIntoView?.({ block: 'nearest' })
    entry.focus()
  }
}

/**
 * A paragraph of an answer with its checked markers shown as links (item T1; Decision 66(f)). A marker is shown as [k], k
 * being the position of its passage's document in the numbered sources line, and links to that entry; two passages of one
 * document show the same number once. The pieces come from plain text, so no markup the model wrote is ever rendered.
 */
function WithMarkers({ text, messageId, citations, retrievedFrom, webSources }) {
  return splitMarkers(text, citations, webSources).map((piece, index) =>
    typeof piece === 'string' ? (
      <Fragment key={index}>{piece}</Fragment>
    ) : piece.web !== undefined ? (
      <a
        key={index}
        href={`#${webId(messageId, piece.web)}`}
        aria-label={`Web source W${piece.web}: ${webSources.find((source) => source.number === piece.web)?.site ?? ''}`}
        onClick={(event) => goToSource(event, webId(messageId, piece.web))}
        className="rounded font-semibold text-ink underline underline-offset-2 transition duration-150 hover:bg-muted-bg"
      >
        [W{piece.web}]
      </a>
    ) : (
      <Fragment key={index}>
        {piece.sources.map((position) => (
          <a
            key={position}
            href={`#${sourceId(messageId, position)}`}
            aria-label={`Source ${position}: ${retrievedFrom[position - 1]?.title ?? ''}`}
            onClick={(event) => goToSource(event, sourceId(messageId, position))}
            className="rounded font-semibold text-ink underline underline-offset-2 transition duration-150 hover:bg-muted-bg"
          >
            [{position}]
          </a>
        ))}
      </Fragment>
    ),
  )
}

/** A question can be at most this long (AskRequest.MAX_LENGTH). */
const MAX_EDIT_LENGTH = 2000

/**
 * The student's message opened for editing in place (E3 plan §5.17): Save asks the edited words from the message's place, and the
 * earlier version is kept. Enter saves, Shift+Enter starts a new line, and a key that is composing text is left alone (K-02).
 */
function EditInPlace({ messageId, content, onSave, onCancel }) {
  const [text, setText] = useState(content)
  const id = `edit-${messageId}`
  const ready = text.trim() !== '' && text.trim() !== content.trim()
  const save = () => {
    if (ready) {
      onSave(text.trim())
    }
  }
  return (
    <div className="flex flex-col gap-2">
      <label htmlFor={id} className="sr-only">
        {EDIT_LABEL}
      </label>
      <textarea
        id={id}
        rows={3}
        maxLength={MAX_EDIT_LENGTH}
        value={text}
        autoFocus
        onChange={(event) => setText(event.target.value)}
        onKeyDown={(event) => {
          if (event.key === 'Enter' && !event.shiftKey && !event.nativeEvent.isComposing) {
            event.preventDefault()
            save()
          }
          if (event.key === 'Escape') {
            onCancel()
          }
        }}
        className="w-full rounded-lg border border-border-tint bg-surface px-4 py-2 text-ink"
      />
      <div className="flex flex-wrap gap-2">
        <button type="button" onClick={save} disabled={!ready} className="min-h-11 rounded-lg border px-4 py-2 disabled:opacity-60">
          {SAVE_EDIT}
        </button>
        <button type="button" onClick={onCancel} className="min-h-11 rounded-lg border px-4 py-2">
          {CANCEL}
        </button>
      </div>
    </div>
  )
}

/**
 * One message of a conversation (Figure 4.11). Under an answer that was built from documents, one numbered line names them,
 * in rank order, as plain text, and ends with the single link to the source credits (FR-03; Decision 48(f), D3); the
 * markers in the answer link to its entries (item T1). A reply built from no document, the "not covered" reply above all,
 * is an ordinary message with no such line. Under an answer the platform has next steps for, one to three buttons follow,
 * in the server's words (item A2): a link into a module, or "Tell me more" (item X2), which asks for a fuller answer here.
 * Cards the platform built (recommendations, a career's facts, a comparison, a profile change on offer) follow the text (items
 * A1 and A3). A question that could mean several careers carries one button per career (item U4), which asks it again about that
 * career. A step in a flow (item G1) offers its choices as buttons that send their words (`SAY`), and a button can begin a flow
 * (`START`). An answer still being written (`pending`) shows no raw markers; they appear when the stored message replaces it.
 */
export function Message({
  messageId,
  sender,
  content,
  retrievedFrom = [],
  citations = [],
  webSources = [],
  rateable = null,
  actions = [],
  cards = [],
  afterActions = null,
  helpful = null,
  onMore,
  onChoose,
  onSay,
  onStart,
  onConfirm,
  onRewrite,
  conversationId = null,
  moreDisabled = false,
  pending = false,
  version = 1,
  versions = 1,
  previousVersionId = null,
  nextVersionId = null,
  stopped = false,
  regenerable = false,
  showRegenerate = false,
  onEdit,
  onSwitch,
  onRegenerate,
}) {
  const [editing, setEditing] = useState(false)
  const student = sender === 'STUDENT'
  // The buttons are shown in the order the server gave them: a step of a flow fixes the order of its choices (Decision 83(g)(1), (4)).
  // Each kind does what its screen can do: `MORE` asks for a fuller answer; `REWRITE` asks for a stronger version of an interview
  // answer; `SAY` says its own words as the student's next message; `QUESTION` says a fixed question the platform holds for it (the
  // label is what the button says, the question is what is sent: Decision 83(g)(4)); `START` begins a flow; `ASK` is one of the
  // careers a question might mean; `OPEN` goes to a module of this application. A kind this screen cannot act on is not shown.
  const pill =
    'inline-block rounded-full border border-primary bg-surface px-4 py-1 text-ink transition duration-150 hover:bg-muted-bg disabled:cursor-not-allowed disabled:opacity-60'
  const press = (key, label, onPress) => (
    <li key={key}>
      <button type="button" onClick={onPress} disabled={moreDisabled} className={pill}>
        {label}
      </button>
    </li>
  )
  const rendered = actions
    .map((action, position) => {
      if (typeof action?.label !== 'string') {
        return null
      }
      const key = `${position}-${action.kind}-${action.label}`
      switch (action.kind) {
        case 'MORE':
          return onMore === undefined ? null : press(key, action.label, onMore)
        case 'REWRITE':
          return onRewrite === undefined ? null : press(key, action.label, onRewrite)
        case 'SAY':
          return onSay === undefined ? null : press(key, action.label, () => onSay(action.label))
        case 'QUESTION':
          return onSay === undefined || typeof action.question !== 'string' ? null : press(key, action.label, () => onSay(action.question))
        case 'START':
          return onStart === undefined ? null : press(key, action.label, () => onStart(action))
        case 'ASK':
          return onChoose === undefined ? null : press(key, action.label, () => onChoose(action))
        case 'OPEN': {
          const destination = destinationOf(action, { conversationId })
          return destination === null ? null : (
            <li key={key}>
              <Link {...destination} className={pill}>
                {action.label}
              </Link>
            </li>
          )
        }
        default:
          return null
      }
    })
    .filter((item) => item !== null)
  const shown = !student && pending ? hideMarkers(content) : content
  const linked = !student && !pending && messageId !== undefined && (retrievedFrom.length > 0 || webSources.length > 0)
  // "Was this helpful?" goes under an answer the server says can be rated (Decision 92); an older reply has no flag, so its sources say
  const canRate = !student && !pending && messageId !== undefined && (rateable ?? retrievedFrom.length > 0)
  return (
    <li className={`flex ${student ? 'justify-end' : 'justify-start'}`}>
      <div
        className={`flex max-w-full flex-col gap-4 rounded-2xl px-6 py-4 lg:max-w-3xl ${
          student ? 'bg-muted-bg' : 'border border-border-tint bg-surface shadow-soft'
        } ${pending ? 'text-muted-ink' : ''}`}
      >
        {editing && (
          <EditInPlace
            messageId={messageId}
            content={content}
            onCancel={() => setEditing(false)}
            onSave={(words) => {
              setEditing(false)
              onEdit(messageId, words)
            }}
          />
        )}
        {!editing && paragraphs(shown).map((paragraph, index) => (
          <p key={index} className="whitespace-pre-line break-words">
            {linked ? (
              <WithMarkers
                text={paragraph}
                messageId={messageId}
                citations={citations}
                retrievedFrom={retrievedFrom}
                webSources={webSources}
              />
            ) : (
              paragraph
            )}
          </p>
        ))}
        {!student && !pending && <Cards cards={cards} onConfirm={onConfirm} />}
        {retrievedFrom.length > 0 && (
          <p className="flex flex-wrap items-baseline gap-x-2 gap-y-1 border-t border-border-tint pt-2 text-muted-ink">
            <span className="font-semibold text-ink">Retrieved from:</span>
            <span>
              {retrievedFrom.map((document, index) => (
                <Fragment key={document.documentId}>
                  {index > 0 && '; '}
                  <span id={sourceId(messageId, index + 1)} tabIndex={-1} className="rounded">
                    [{index + 1}] {document.title}
                  </span>
                </Fragment>
              ))}
            </span>
            <TextLink to="/sources">Sources and credits</TextLink>
          </p>
        )}
        {!student && webSources.length > 0 && (
          <div className="flex flex-col gap-1 border-t border-border-tint pt-2 text-muted-ink">
            <span className="font-semibold text-ink">{WEB_SOURCES}</span>
            <ul className="flex flex-col gap-1">
              {webSources.map((source) => (
                <li key={source.number} id={webId(messageId, source.number)} tabIndex={-1} className="break-words rounded">
                  [W{source.number}] {source.site}:{' '}
                  {/* the address the search returned, never one the model wrote (Decision 92(h)) */}
                  <a
                    href={source.url}
                    target="_blank"
                    rel="noopener noreferrer nofollow"
                    className="text-ink underline underline-offset-2 transition duration-150 hover:bg-muted-bg"
                  >
                    {source.title}
                  </a>
                  {source.readOn ? `, ${WEB_READ} ${source.readOn}` : ''}
                </li>
              ))}
            </ul>
          </div>
        )}
        {canRate && conversationId !== null && <Rating conversationId={conversationId} messageId={messageId} helpful={helpful} />}
        {rendered.length > 0 && (
          <ul aria-label="Next steps" className="flex flex-wrap gap-2">
            {rendered}
          </ul>
        )}
        {/* A line the platform put below a step's buttons (Decision 83(g)(1), (4)); it belongs to the buttons, so it goes with them. */}
        {typeof afterActions === 'string' && afterActions !== '' && rendered.length > 0 && <p>{afterActions}</p>}
        {/* E3 (plan §5.17): an answer the student stopped says so, and can be written again */}
        {!student && !pending && stopped && <p className="text-muted-ink">{STOPPED}</p>}
        {!pending && !editing && (
          <MessageControls
            student={student}
            canEdit={student && messageId !== undefined && onEdit !== undefined}
            canRegenerate={!student && showRegenerate && regenerable && onRegenerate !== undefined}
            version={version}
            versions={versions}
            previousVersionId={previousVersionId}
            nextVersionId={nextVersionId}
            disabled={moreDisabled}
            onEdit={() => setEditing(true)}
            onRegenerate={() => onRegenerate(messageId)}
            onSwitch={onSwitch}
          />
        )}
      </div>
    </li>
  )
}

/**
 * The controls under a message (E3 plan §5.17): Edit under the student's own, Regenerate under the latest answer, and the arrows
 * under a message with versions. All are disabled while an answer is being written (§5.13), so nothing moves under it.
 */
function MessageControls({
  canEdit,
  canRegenerate,
  version,
  versions,
  previousVersionId,
  nextVersionId,
  disabled,
  onEdit,
  onRegenerate,
  onSwitch,
}) {
  const arrows = versions > 1 && onSwitch !== undefined
  if (!canEdit && !canRegenerate && !arrows) {
    return null
  }
  const control = 'min-h-11 min-w-11 rounded-lg border px-3 py-1 disabled:cursor-not-allowed disabled:opacity-60'
  return (
    <div className="flex flex-wrap items-center gap-2 text-muted-ink">
      {arrows && (
        <div role="group" aria-label={`Version ${versionOf(version, versions)}`} className="flex items-center gap-1">
          <button
            type="button"
            aria-label={PREVIOUS_VERSION}
            disabled={disabled || previousVersionId == null}
            onClick={() => onSwitch(previousVersionId)}
            className={control}
          >
            ‹
          </button>
          <span>{versionOf(version, versions)}</span>
          <button
            type="button"
            aria-label={NEXT_VERSION}
            disabled={disabled || nextVersionId == null}
            onClick={() => onSwitch(nextVersionId)}
            className={control}
          >
            ›
          </button>
        </div>
      )}
      {canEdit && (
        <button type="button" disabled={disabled} onClick={onEdit} className={control}>
          {EDIT}
        </button>
      )}
      {canRegenerate && (
        <button type="button" disabled={disabled} onClick={onRegenerate} className={control}>
          {REGENERATE}
        </button>
      )}
    </div>
  )
}
