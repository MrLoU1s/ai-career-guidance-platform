import { Fragment } from 'react'
import { Link } from 'react-router'

import { destinationOf } from '../chat/actions.js'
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
function WithMarkers({ text, messageId, citations, retrievedFrom }) {
  return splitMarkers(text, citations).map((piece, index) =>
    typeof piece === 'string' ? (
      <Fragment key={index}>{piece}</Fragment>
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
  actions = [],
  cards = [],
  onMore,
  onChoose,
  onSay,
  onStart,
  onConfirm,
  moreDisabled = false,
  pending = false,
}) {
  const student = sender === 'STUDENT'
  const buttons = actions.map((action) => ({ action, destination: destinationOf(action) })).filter((b) => b.destination !== null)
  const more = onMore !== undefined && actions.some((action) => action?.kind === 'MORE')
  const says = onSay === undefined ? [] : actions.filter((action) => action?.kind === 'SAY' && typeof action.label === 'string')
  const starts = onStart === undefined ? [] : actions.filter((action) => action?.kind === 'START' && typeof action.label === 'string')
  const choices = onChoose === undefined ? [] : actions.filter((action) => action?.kind === 'ASK' && typeof action.label === 'string')
  const shown = !student && pending ? hideMarkers(content) : content
  const linked = !student && !pending && messageId !== undefined && retrievedFrom.length > 0
  return (
    <li className={`flex ${student ? 'justify-end' : 'justify-start'}`}>
      <div
        className={`flex max-w-full flex-col gap-4 rounded-2xl px-6 py-4 lg:max-w-3xl ${
          student ? 'bg-muted-bg' : 'border border-border-tint bg-surface shadow-soft'
        } ${pending ? 'text-muted-ink' : ''}`}
      >
        {paragraphs(shown).map((paragraph, index) => (
          <p key={index} className="whitespace-pre-line break-words">
            {linked ? (
              <WithMarkers text={paragraph} messageId={messageId} citations={citations} retrievedFrom={retrievedFrom} />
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
        {(more || buttons.length > 0 || choices.length > 0 || says.length > 0 || starts.length > 0) && (
          <ul aria-label="Next steps" className="flex flex-wrap gap-2">
            {more && (
              <li>
                <button
                  type="button"
                  onClick={onMore}
                  disabled={moreDisabled}
                  className="inline-block rounded-full border border-primary bg-surface px-4 py-1 text-ink transition duration-150 hover:bg-muted-bg disabled:cursor-not-allowed disabled:opacity-60"
                >
                  {actions.find((action) => action?.kind === 'MORE').label}
                </button>
              </li>
            )}
            {says.map((action) => (
              <li key={`say-${action.label}`}>
                <button
                  type="button"
                  onClick={() => onSay(action.label)}
                  disabled={moreDisabled}
                  className="inline-block rounded-full border border-primary bg-surface px-4 py-1 text-ink transition duration-150 hover:bg-muted-bg disabled:cursor-not-allowed disabled:opacity-60"
                >
                  {action.label}
                </button>
              </li>
            ))}
            {starts.map((action) => (
              <li key={`start-${action.target}`}>
                <button
                  type="button"
                  onClick={() => onStart(action)}
                  disabled={moreDisabled}
                  className="inline-block rounded-full border border-primary bg-surface px-4 py-1 text-ink transition duration-150 hover:bg-muted-bg disabled:cursor-not-allowed disabled:opacity-60"
                >
                  {action.label}
                </button>
              </li>
            ))}
            {choices.map((action) => (
              <li key={`ask-${action.careerId ?? action.label}`}>
                <button
                  type="button"
                  onClick={() => onChoose(action)}
                  disabled={moreDisabled}
                  className="inline-block rounded-full border border-primary bg-surface px-4 py-1 text-ink transition duration-150 hover:bg-muted-bg disabled:cursor-not-allowed disabled:opacity-60"
                >
                  {action.label}
                </button>
              </li>
            ))}
            {buttons.map(({ action, destination }) => (
              <li key={`${action.target}-${action.label}`}>
                <Link
                  {...destination}
                  className="inline-block rounded-full border border-primary bg-surface px-4 py-1 text-ink transition duration-150 hover:bg-muted-bg"
                >
                  {action.label}
                </Link>
              </li>
            ))}
          </ul>
        )}
      </div>
    </li>
  )
}
