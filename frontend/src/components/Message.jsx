import { Fragment, useEffect, useId, useState } from 'react'
import { Link } from 'react-router'
import {
  Check,
  ChevronLeft,
  ChevronRight,
  CircleAlert,
  Copy,
  CornerDownRight,
  Globe,
  Pencil,
  RotateCcw,
  Square,
  ThumbsDown,
  ThumbsUp,
} from 'lucide-react'

import { rateAnswer } from '../api.js'
import { destinationOf } from '../chat/actions.js'
import { blocks, inline } from '../chat/answerText.js'
import {
  ASSISTANT_SAID,
  CANCEL,
  COPIED,
  COPY,
  CREDITS,
  EDIT,
  EDIT_LABEL,
  FROM_KNOWLEDGE_BASE,
  NEXT_VERSION,
  NOT_ANSWERED,
  NO_ANSWER,
  PREVIOUS_VERSION,
  PROGRESS,
  RECOVERING,
  REGENERATE,
  SAVE_EDIT,
  SEND_EDIT_LABEL,
  SOURCES,
  SOURCES_SHEET,
  STEP_COPY,
  STOPPED,
  TRY_AGAIN,
  WEB_BAND,
  WEB_BAND_NOTE,
  WEB_READ,
  YOU_SAID,
  sourceLabel,
  versionOf,
  webLabel,
} from '../chat/copy.js'
import { hideMarkers, splitMarkers } from '../chat/markers.js'
import { Cards } from './Cards.jsx'
import { LogoMark } from './LogoMark.jsx'
import { Button, IconButton, Spinner, buttonClass } from './controls.jsx'
import { Sheet } from './Sheet.jsx'

// The assistant's turn and the student's (design-system.md §8; Decision 115; Sprint 8C.3). Model output is untrusted text: it is read
// into blocks by chat/answerText.js and drawn as plain React elements through React's escaping. No HTML, no markdown renderer, and no
// link made from an address the model wrote (Decision 111(b)); the web pages' addresses are the search's own (Decision 92(h)).

const sourceId = (messageId, position) => `message-${messageId}-source-${position}`
const webId = (messageId, number) => `message-${messageId}-web-${number}`

// Item X3, kept by Decision 92 and drawn as two icons in the action row (Decision 111(a)(8)).
export const RATE_QUESTION = 'Was this helpful?'
export const RATE_YES = 'Helpful'
export const RATE_NO = 'Not helpful'
export const RATE_FAILED = 'Your answer could not be saved. Please try again.'

/** "Helpful" and "Not helpful" (item X3). Pressing the chosen one again takes the vote back. */
function Rating({ conversationId, messageId, helpful, rate }) {
  const [vote, setVote] = useState(helpful ?? null)
  const [busy, setBusy] = useState(false)
  const [failed, setFailed] = useState(false)

  async function choose(value) {
    const next = vote === value ? null : value
    setBusy(true)
    setFailed(false)
    try {
      await rate(conversationId, messageId, next)
      setVote(next)
    } catch {
      setFailed(true)
    } finally {
      setBusy(false)
    }
  }

  return (
    <>
      <div role="group" aria-label={RATE_QUESTION} className="flex items-center">
        {[
          [RATE_YES, true, ThumbsUp],
          [RATE_NO, false, ThumbsDown],
        ].map(([label, value, icon]) => (
          <IconButton
            key={label}
            label={label}
            icon={icon}
            disabled={busy}
            aria-pressed={vote === value}
            selected={vote === value}
            filled={vote === value}
            onClick={() => choose(value)}
          />
        ))}
      </div>
      {failed && (
        <p role="alert" className="basis-full text-subhead text-danger">
          {RATE_FAILED}
        </p>
      )}
    </>
  )
}

/** "‹ 2 of 3 ›" (E3 plan §5.17): the arrows show the branch under another version. */
function Versions({ version, versions, previousVersionId, nextVersionId, disabled, onSwitch }) {
  const shown = versionOf(version, versions)
  return (
    <div role="group" aria-label={`Version ${shown}`} className="flex items-center">
      <IconButton
        label={PREVIOUS_VERSION}
        icon={ChevronLeft}
        disabled={disabled || previousVersionId == null}
        onClick={() => onSwitch(previousVersionId)}
      />
      <span className="text-subhead tabular-nums text-text-secondary">{shown}</span>
      <IconButton
        label={NEXT_VERSION}
        icon={ChevronRight}
        disabled={disabled || nextVersionId == null}
        onClick={() => onSwitch(nextVersionId)}
      />
    </div>
  )
}

/** Copy: the answer's words without its markers, then a tick for two seconds. */
function CopyAnswer({ content }) {
  const [copied, setCopied] = useState(false)
  useEffect(() => {
    if (!copied) {
      return undefined
    }
    const timer = setTimeout(() => setCopied(false), 2000)
    return () => clearTimeout(timer)
  }, [copied])
  return (
    <IconButton
      label={copied ? COPIED : COPY}
      icon={copied ? Check : Copy}
      onClick={() =>
        navigator.clipboard
          ?.writeText(hideMarkers(content))
          .then(() => setCopied(true))
          .catch(() => {})
      }
    />
  )
}

/** The band where the server's own "From the web" line stands (Decision 92; design-system.md §8.2, item 1). */
function WebBand() {
  return (
    <div className="flex items-start gap-3 rounded-card bg-page px-4 py-3">
      <Globe aria-hidden="true" strokeWidth={1.75} className="size-[1.25em] shrink-0 text-text-secondary" />
      <p className="flex flex-col">
        <span className="text-subhead font-semibold">{WEB_BAND}</span>
        <span className="text-subhead text-text-secondary">{WEB_BAND_NOTE}</span>
      </p>
    </div>
  )
}

/** A citation marker as a small chip with its number; it opens the sources sheet at its source (K-05). */
function Marker({ label, children, onOpen }) {
  return (
    <button
      type="button"
      aria-label={label}
      onClick={onOpen}
      className="relative ml-1 inline-flex min-w-6 items-center justify-center rounded-full bg-page px-1 align-baseline text-footnote font-semibold text-action after:absolute after:-inset-x-3 after:-inset-y-4 after:content-[''] active:bg-fill"
    >
      {children}
    </button>
  )
}

/** One block's text: its bold runs, and its checked markers as chips when the answer is complete (item T1; Decision 66(f)). */
function Inline({ text, linked, messageId, citations, retrievedFrom, webSources, onOpen }) {
  const chipsFor = (piece, key) => {
    if (piece.web !== undefined) {
      const site = webSources.find((source) => source.number === piece.web)?.site ?? ''
      return (
        <Marker key={key} label={webLabel(piece.web, site)} onOpen={() => onOpen(webId(messageId, piece.web))}>
          W{piece.web}
        </Marker>
      )
    }
    return piece.sources.map((position) => (
      <Marker
        key={`${key}-${position}`}
        label={sourceLabel(position, retrievedFrom[position - 1]?.title ?? '')}
        onOpen={() => onOpen(sourceId(messageId, position))}
      >
        {position}
      </Marker>
    ))
  }

  return inline(text).map((run, runIndex) => {
    const pieces = linked ? splitMarkers(run.text, citations, webSources) : [run.text]
    // A run of markers is held to the word before it and the punctuation after it, so a line never starts with a chip or a lone full
    // stop; the space the model left before a marker goes, and the chip keeps a small margin of its own instead.
    const drawn = []
    let index = 0
    while (index < pieces.length) {
      const piece = pieces[index]
      if (typeof piece === 'string') {
        drawn.push(piece)
        index += 1
        continue
      }
      const markers = []
      while (index < pieces.length && typeof pieces[index] !== 'string') {
        markers.push(...[chipsFor(pieces[index], index)].flat())
        index += 1
      }
      let before = ''
      if (typeof drawn[drawn.length - 1] === 'string') {
        const previous = drawn.pop().replace(/\s+$/, '')
        const word = previous.match(/\S+$/)
        before = word ? word[0] : ''
        drawn.push(previous.slice(0, previous.length - before.length))
      }
      let after = ''
      if (typeof pieces[index] === 'string') {
        const punctuation = pieces[index].match(/^[.,;:!?)\]]+/)
        if (punctuation) {
          after = punctuation[0]
          pieces[index] = pieces[index].slice(after.length)
        }
      }
      drawn.push(
        <span key={`glue-${index}`} className="whitespace-nowrap">
          {before}
          {markers}
          {after}
        </span>,
      )
    }
    const nodes = drawn.map((node, position) => (typeof node === 'string' ? <Fragment key={`text-${position}`}>{node}</Fragment> : node))
    return run.bold ? (
      <strong key={runIndex} className="font-semibold">
        {nodes}
      </strong>
    ) : (
      <Fragment key={runIndex}>{nodes}</Fragment>
    )
  })
}

/** The answer's words as blocks: paragraphs, headings, lists and the web band (Decision 111(b)). */
function AnswerBody({ content, ...markerProps }) {
  return blocks(content).map((block, index) => {
    switch (block.kind) {
      case 'web':
        return <WebBand key={index} />
      case 'heading':
        return (
          <h4 key={index} className="text-headline font-semibold">
            <Inline text={block.text} {...markerProps} />
          </h4>
        )
      case 'list': {
        const List = block.ordered ? 'ol' : 'ul'
        return (
          <List
            key={index}
            start={block.ordered && block.start !== 1 ? block.start : undefined}
            className={`flex flex-col gap-2 pl-6 ${block.ordered ? 'list-decimal' : 'list-disc'}`}
          >
            {block.items.map((item, itemIndex) => (
              <li key={itemIndex} className="break-words pl-1">
                <Inline text={item} {...markerProps} />
              </li>
            ))}
          </List>
        )
      }
      default:
        return (
          <p key={index} className="whitespace-pre-line break-words">
            <Inline text={block.text} {...markerProps} />
          </p>
        )
    }
  })
}

/** The sources under an answer: one chip per source, opening the sheet at it, and the one link to the credits (Decision 48(f)). */
function SourcesRow({ messageId, retrievedFrom, webSources, onOpen }) {
  const chip =
    'inline-flex h-8 max-w-full items-center gap-2 rounded-full bg-grouped px-3 text-subhead text-action group-active:bg-fill'
  return (
    <div className="flex flex-col gap-1 border-t border-separator pt-3">
      <h4 className="text-footnote font-semibold text-text-secondary">{SOURCES}</h4>
      <ul className="flex flex-wrap gap-x-2">
        {retrievedFrom.map((document, index) => (
          <li key={document.documentId} className="min-w-0 max-w-full">
            <button
              type="button"
              aria-label={sourceLabel(index + 1, document.title)}
              onClick={() => onOpen(sourceId(messageId, index + 1))}
              className="group flex min-h-11 min-w-0 max-w-full items-center"
            >
              <span className={chip}>
                <span className="font-semibold tabular-nums">{index + 1}</span>
                <span className="truncate">{document.title}</span>
              </span>
            </button>
          </li>
        ))}
        {webSources.map((source) => (
          <li key={source.number} className="min-w-0 max-w-full">
            <button
              type="button"
              aria-label={webLabel(source.number, source.site)}
              onClick={() => onOpen(webId(messageId, source.number))}
              className="group flex min-h-11 min-w-0 max-w-full items-center"
            >
              <span className={chip}>
                <span className="font-semibold tabular-nums">W{source.number}</span>
                <span className="truncate">{source.site}</span>
              </span>
            </button>
          </li>
        ))}
      </ul>
      <Link to="/sources" className="inline-flex min-h-11 items-center self-start text-subhead text-action underline-offset-4 hover:underline rounded-control active:bg-fill active:duration-0">
        {CREDITS}
      </Link>
    </div>
  )
}

/** The sheet of an answer's sources, opened at the one pressed, which takes the focus (K-05). Web addresses are the search's (K-06). */
function SourcesSheet({ messageId, retrievedFrom, webSources, focusId, onClose }) {
  const row = 'flex gap-3 rounded-control border-b border-separator py-3 last:border-b-0'
  return (
    <Sheet title={SOURCES_SHEET} onClose={onClose} initialFocus={() => document.getElementById(focusId)}>
      <ol className="flex flex-col">
        {retrievedFrom.map((document, index) => (
          <li key={document.documentId} id={sourceId(messageId, index + 1)} tabIndex={-1} className={row}>
            <span className="w-8 shrink-0 text-subhead font-semibold tabular-nums text-text-secondary">{index + 1}</span>
            <span className="flex flex-col">
              <span className="text-body font-semibold">{document.title}</span>
              <span className="text-subhead text-text-secondary">{FROM_KNOWLEDGE_BASE}</span>
            </span>
          </li>
        ))}
        {webSources.map((source) => (
          <li key={source.number} id={webId(messageId, source.number)} tabIndex={-1} className={row}>
            <span className="w-8 shrink-0 text-subhead font-semibold tabular-nums text-text-secondary">W{source.number}</span>
            <span className="flex min-w-0 flex-col">
              {/* the address the search returned, never one the model wrote (Decision 92(h)) */}
              <a
                href={source.url}
                target="_blank"
                rel="noopener noreferrer nofollow"
                className="text-body font-semibold break-words text-action underline underline-offset-4"
              >
                {source.title}
              </a>
              <span className="text-subhead text-text-secondary">
                {source.site}
                {source.readOn ? ` · ${WEB_READ} ${source.readOn}` : ''}
              </span>
            </span>
          </li>
        ))}
      </ol>
      <Link to="/sources" className="mt-2 inline-flex min-h-11 items-center text-subhead text-action underline-offset-4 hover:underline rounded-control active:bg-fill active:duration-0">
        {CREDITS}
      </Link>
    </Sheet>
  )
}

/** What the assistant is doing before its first word (K-01): the step's words after a small spinner, never dots alone. */
export function StatusLine({ children }) {
  return (
    <p role="status" className="flex items-center gap-2 text-subhead text-text-secondary">
      <Spinner />
      {children}
    </p>
  )
}

/** A question can be at most this long (AskRequest.MAX_LENGTH). */
const MAX_EDIT_LENGTH = 2000

/**
 * The student's message opened for editing in place (E3 plan §5.17), in a field styled like the composer: Send asks the edited words
 * from the message's place, and the earlier version is kept. Enter sends, Shift+Enter starts a new line, a key composing text is left
 * alone (K-02), and Escape cancels.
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
    <div className="flex w-full flex-col gap-2">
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
        className="w-full resize-none rounded-card border border-edge bg-page px-4 py-3 text-body text-text"
      />
      <div className="flex flex-wrap justify-end gap-2">
        <Button kind="secondary" onClick={onCancel}>
          {CANCEL}
        </Button>
        <Button kind="primary" onClick={save} disabled={!ready} aria-label={SEND_EDIT_LABEL}>
          {SAVE_EDIT}
        </Button>
      </div>
    </div>
  )
}

/**
 * An answer that did not arrive (T-08; design-system.md §8.4, "Error part-way"): the question stays in the thread, and under it the
 * reason in the server's own words when it sent some, with "Try again", which asks it again. The server stores a question and its answer
 * together, so a question that got no answer is not stored and asking again repeats nothing.
 */
export function FailedTurn({ question = null, message, onRetry, disabled = false }) {
  const labelId = useId()
  return (
    <>
      {question && <Message sender="STUDENT" content={question} pending />}
      <li data-turn="answer" className="flex scroll-mt-12">
        <article aria-labelledby={labelId} className="flex w-full max-w-answer flex-col gap-3">
          <h3 id={labelId} className="sr-only">
            {ASSISTANT_SAID}
          </h3>
          <p role="alert" className="flex items-start gap-2 text-subhead text-danger">
            <CircleAlert aria-hidden="true" strokeWidth={1.75} className="size-[1.25em] shrink-0" />
            <span className="flex flex-col">
              <span className="font-semibold">{NOT_ANSWERED}</span>
              {message && message !== NOT_ANSWERED && message !== NO_ANSWER && <span>{message}</span>}
            </span>
          </p>
          <Button kind="secondary" className="self-start" onClick={onRetry} disabled={disabled}>
            <RotateCcw aria-hidden="true" strokeWidth={1.75} className="size-[1.25em]" />
            {TRY_AGAIN}
          </Button>
        </article>
      </li>
    </>
  )
}

/**
 * One turn of a conversation (Figure 4.11; design-system.md §8 and §23). The student's turn is a bubble on the right (`fill`) with Edit and
 * its versions under it. The assistant's turn is the assistant's mark and a bubble on the left (`grouped`) holding its words: the status line
 * before its first word and the web band where the server's "From the web" line stands are inside it; under it, on the page, its cards, its sources as chips that open a sheet, its state
 * ("Stopped", or "Connection lost. Trying again…"), then the action row (versions, Copy, Regenerate, the two ratings), the follow-up
 * questions as rows and the next steps as buttons, the last two under the latest answer only (K-04). While an answer is written
 * (`pending`) it is drawn in its final style and colour, the markers are held back until the stored message knows where they point, and
 * the action row's height is kept, so nothing above moves when it is done (T-06).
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
  step = null,
  recovering = false,
  expectSources = false,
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
  rate = rateAnswer,
  startEditing = false,
}) {
  const [editing, setEditing] = useState(startEditing)
  const [sheet, setSheet] = useState(null)
  const labelId = useId()
  const student = sender === 'STUDENT'
  const arrows = versions > 1 && onSwitch !== undefined

  if (student) {
    const canEdit = messageId !== undefined && onEdit !== undefined && !pending
    return (
      <li data-turn="question" className="flex flex-col items-end gap-1">
        <article aria-labelledby={labelId} className={editing ? 'w-full' : 'max-w-[85%] lg:max-w-[75%]'}>
          <h3 id={labelId} className="sr-only">
            {YOU_SAID}
          </h3>
          {editing ? (
            <EditInPlace
              messageId={messageId}
              content={content}
              onCancel={() => setEditing(false)}
              onSave={(words) => {
                setEditing(false)
                onEdit(messageId, words)
              }}
            />
          ) : (
            <p data-bubble="user" className="rounded-bubble rounded-br-control bg-fill px-4 py-3 text-body whitespace-pre-line break-words">{content}</p>
          )}
        </article>
        {!editing && (canEdit || arrows) && (
          <div className="-mr-3 flex items-center">
            {arrows && (
              <Versions
                version={version}
                versions={versions}
                previousVersionId={previousVersionId}
                nextVersionId={nextVersionId}
                disabled={moreDisabled}
                onSwitch={onSwitch}
              />
            )}
            {canEdit && <IconButton label={EDIT} icon={Pencil} disabled={moreDisabled} onClick={() => setEditing(true)} />}
          </div>
        )}
      </li>
    )
  }

  // The buttons in the order the server gave them: a step of a flow fixes the order of its choices (Decision 83(g)(1), (4)). `SAY` says
  // its own words as the student's next message and `QUESTION` a fixed question the platform holds for it: both are drawn as follow-up
  // rows. `MORE`, `REWRITE`, `START` (a flow) and `ASK` (one of the careers a question might mean) are buttons; `OPEN` goes to a module.
  // A kind this screen cannot act on is not shown.
  const rows = []
  const buttons = []
  actions.forEach((action, position) => {
    if (typeof action?.label !== 'string') {
      return
    }
    const key = `${position}-${action.kind}-${action.label}`
    const row = (onPress) =>
      rows.push(
        <li key={key}>
          <button
            type="button"
            onClick={onPress}
            disabled={moreDisabled}
            className="flex min-h-11 w-full items-center gap-3 border-b border-separator py-2 text-left text-body active:bg-fill disabled:cursor-not-allowed disabled:opacity-40"
          >
            <CornerDownRight aria-hidden="true" strokeWidth={1.75} className="size-[1.25em] shrink-0 text-action" />
            <span className="break-words">{action.label}</span>
          </button>
        </li>,
      )
    const button = (onPress) =>
      buttons.push(
        <li key={key}>
          <Button kind="secondary" onClick={onPress} disabled={moreDisabled} className="text-left">
            {action.label}
          </Button>
        </li>,
      )
    switch (action.kind) {
      case 'SAY':
        if (onSay !== undefined) row(() => onSay(action.label))
        break
      case 'QUESTION':
        if (onSay !== undefined && typeof action.question === 'string') row(() => onSay(action.question))
        break
      case 'MORE':
        if (onMore !== undefined) button(onMore)
        break
      case 'REWRITE':
        if (onRewrite !== undefined) button(onRewrite)
        break
      case 'START':
        if (onStart !== undefined) button(() => onStart(action))
        break
      case 'ASK':
        if (onChoose !== undefined) button(() => onChoose(action))
        break
      case 'OPEN': {
        const destination = destinationOf(action, { conversationId })
        if (destination !== null) {
          buttons.push(
            <li key={key}>
              <Link {...destination} className={buttonClass('secondary')}>
                {action.label}
              </Link>
            </li>,
          )
        }
        break
      }
      default:
        break
    }
  })

  const shown = pending ? hideMarkers(content) : content
  const linked = !pending && messageId !== undefined && (retrievedFrom.length > 0 || webSources.length > 0)
  // "Was this helpful?" goes under an answer the server says can be rated (Decision 92); an older reply has no flag, so its sources say
  const canRate = !pending && messageId !== undefined && conversationId !== null && (rateable ?? retrievedFrom.length > 0)
  const canRegenerate = !pending && showRegenerate && regenerable && onRegenerate !== undefined
  const markerProps = { linked, messageId, citations, retrievedFrom, webSources, onOpen: setSheet }
  const working = pending && shown === ''

  return (
    <li data-turn="answer" className="flex scroll-mt-12 flex-col gap-1 md:flex-row md:gap-2">
      {/* the assistant's mark: the product's leaf in a disc in the accent, above the bubble on a phone (where its width is the reader's) and beside it from
          768 px, so a reader sees who is speaking and never takes it for a person */}
      <span data-avatar aria-hidden="true" className="flex size-7 shrink-0 items-center justify-center rounded-full bg-action text-on-action md:mt-1">
        <LogoMark size={18} tile={false} />
      </span>
      <article aria-labelledby={labelId} className="flex w-full max-w-answer min-w-0 flex-col gap-4 text-reading">
        <h3 id={labelId} className="sr-only">
          {ASSISTANT_SAID}
        </h3>
        {(shown !== '' || (working && !recovering)) && (
          // the words are in a bubble of their own; what hangs from them (cards, sources, actions, next steps) stands under it
          <div data-bubble="assistant" className="flex flex-col gap-4 rounded-bubble rounded-bl-control bg-grouped px-4 py-3 font-response">
            {working && !recovering && <StatusLine>{STEP_COPY[step] ?? PROGRESS}</StatusLine>}
            <AnswerBody content={shown} {...markerProps} />
          </div>
        )}
        {!pending && <Cards cards={cards} onConfirm={onConfirm} />}
        {linked && <SourcesRow messageId={messageId} retrievedFrom={retrievedFrom} webSources={webSources} onOpen={setSheet} />}
        {/* the sources row's line is kept while the answer is written, when the assistant has searched the knowledge base (T-06) */}
        {pending && expectSources && <div aria-hidden="true" className="min-h-11" />}
        {recovering && <StatusLine>{RECOVERING}</StatusLine>}
        {!pending && stopped && (
          <p className="flex items-center gap-2 text-subhead text-text-secondary">
            <Square aria-hidden="true" strokeWidth={1.75} fill="currentColor" className="size-[0.875em]" />
            {STOPPED}
          </p>
        )}
        {pending ? (
          // the action row's height, kept from the first word so that nothing moves when the answer is done
          <div aria-hidden="true" className="h-11" />
        ) : (
          <div className="-ml-3 flex flex-wrap items-center">
            {arrows && (
              <Versions
                version={version}
                versions={versions}
                previousVersionId={previousVersionId}
                nextVersionId={nextVersionId}
                disabled={moreDisabled}
                onSwitch={onSwitch}
              />
            )}
            {content !== '' && <CopyAnswer content={content} />}
            {canRegenerate && (
              <IconButton label={REGENERATE} icon={RotateCcw} disabled={moreDisabled} onClick={() => onRegenerate(messageId)} />
            )}
            {canRate && <Rating conversationId={conversationId} messageId={messageId} helpful={helpful} rate={rate} />}
          </div>
        )}
        {!pending && rows.length > 0 && <ul aria-label="Suggested replies" className="flex flex-col border-t border-separator">{rows}</ul>}
        {!pending && buttons.length > 0 && (
          <ul aria-label="Next steps" className="flex flex-wrap gap-2">
            {buttons}
          </ul>
        )}
        {/* A line the platform put below a step's buttons (Decision 83(g)(1), (4)); it belongs to the buttons, so it goes with them. */}
        {!pending && typeof afterActions === 'string' && afterActions !== '' && rows.length + buttons.length > 0 && (
          <p className="text-subhead text-text-secondary">{afterActions}</p>
        )}
      </article>
      {sheet !== null && (
        <SourcesSheet
          messageId={messageId}
          retrievedFrom={retrievedFrom}
          webSources={webSources}
          focusId={sheet}
          onClose={() => setSheet(null)}
        />
      )}
    </li>
  )
}
