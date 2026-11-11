import { useId, useMemo, useState } from 'react'
import { MessageSquarePlus, Search } from 'lucide-react'
import { Link } from 'react-router'

import {
  ASK_FIRST,
  HISTORY_LOADING,
  HISTORY_MATCHES,
  HISTORY_SEARCH,
  HISTORY_SEARCH_PLACEHOLDER,
  HISTORY_TITLE,
  NEW_CONVERSATION,
  NO_CONVERSATIONS,
  RENAME,
  DELETE_CONVERSATION,
  historyNone,
  moreFor,
} from '../chat/copy.js'
import { groupConversations } from '../chat/historyGroups.js'
import { MEMORY_LINK } from '../memoryText.js'
import { PenIcon } from './AnimatedIcons.jsx'
import { fieldClass } from './controls.jsx'
import { fold } from './fold.js'
import { OverflowMenu } from './OverflowMenu.jsx'
import { EmptyAction, EmptyState, LoadFailed, Loading, SkeletonRows } from './states.jsx'
import { TextLink } from './ui.jsx'

const started = new Intl.DateTimeFormat('en-GB', {
  day: 'numeric',
  month: 'short',
  year: 'numeric',
  hour: '2-digit',
  minute: '2-digit',
})

/** The title the server computed from the first question; a conversation with none yet is labelled by its start. */
export function labelOf(conversation) {
  return conversation.title ?? started.format(new Date(conversation.startedAt))
}

const same = (a, b) => String(a ?? '') === String(b ?? '')

/**
 * The student's conversations (T-29, G-12; design-system.md §18): a search over the titles, then Today, Yesterday, Earlier this week and
 * one group for each month, newest first. Each row is a 44 px link to its conversation and a More menu of its own (Rename, Delete): the
 * menu acts on that row's conversation, not on the open one. Searching matches without case or accents and replaces the groups with one
 * list of matches. It fills the drawer (design-system.md §23), under its own title, with "New conversation" first: the bar has the same
 * action as an icon, and here it has words as well (`heading` is false in the drawer, whose own title says it).
 *
 * @param list `{ state, items, error }` as the screen loaded it
 * @param onNavigate called when a link is pressed (the drawer closes)
 * @param onRetry reads the list again after a failed read (T-32)
 * @param onRename, onDelete called with the row's conversation; the screen opens its sheet
 * @param disabled the menus wait while an answer is written
 */
export function ConversationHistory({ list, activeId, heading = true, headingId, onNavigate, onRetry, onRename, onDelete, disabled = false, now }) {
  const [query, setQuery] = useState('')
  const searchId = useId()
  const words = fold(query.trim())
  const searching = words.length > 0

  const groups = useMemo(() => groupConversations(list.items, now), [list.items, now])
  const matches = useMemo(
    () =>
      searching
        ? [...list.items]
            .sort((a, b) => new Date(b.startedAt) - new Date(a.startedAt))
            .filter((conversation) => fold(labelOf(conversation)).includes(words))
        : [],
    [list.items, searching, words],
  )

  const row = (conversation) => {
    const label = labelOf(conversation)
    const active = same(conversation.conversationId, activeId)
    return (
      <li key={conversation.conversationId} className="flex items-center gap-1">
        <Link
          to={`/assistant/${conversation.conversationId}`}
          aria-current={active ? 'page' : undefined}
          onClick={onNavigate}
          className={
            'flex min-h-11 min-w-0 grow items-center rounded-control px-3 py-2 wrap-anywhere transition-colors duration-(--duration-fast) ' +
            `ease-standard active:bg-fill active:duration-0 ${active ? 'bg-fill font-semibold' : ''}`
          }
        >
          {label}
        </Link>
        <OverflowMenu
          label={moreFor(label)}
          disabled={disabled}
          items={[
            { label: RENAME, icon: PenIcon, onSelect: () => onRename(conversation) },
            { label: DELETE_CONVERSATION, destructive: true, onSelect: () => onDelete(conversation) },
          ]}
        />
      </li>
    )
  }

  return (
    <div className="flex flex-col gap-4 p-4">
      <Link
        to="/assistant"
        onClick={() => {
          onNavigate?.()
          setTimeout(() => document.getElementById('question')?.focus(), 0)
        }}
        className="flex min-h-11 items-center gap-3 rounded-control bg-grouped px-3 py-2 font-semibold transition-colors duration-(--duration-fast) ease-standard active:bg-fill active:duration-0"
      >
        <MessageSquarePlus aria-hidden="true" strokeWidth={1.75} className="size-[1.25em] shrink-0" />
        {NEW_CONVERSATION}
      </Link>
      {heading && (
        <h2 id={headingId} tabIndex={-1} className="text-headline">
          {HISTORY_TITLE}
        </h2>
      )}
      <div className="relative flex items-center">
        <Search aria-hidden="true" strokeWidth={1.75} className="pointer-events-none absolute left-3 size-[1.25em] text-text-secondary" />
        <input
          id={searchId}
          type="search"
          aria-label={HISTORY_SEARCH}
          placeholder={HISTORY_SEARCH_PLACEHOLDER}
          autoComplete="off"
          enterKeyHint="search"
          value={query}
          onChange={(event) => setQuery(event.target.value)}
          className={`${fieldClass} pl-12`}
        />
      </div>
      {list.state === 'loading' && (
        <Loading what={HISTORY_LOADING}>
          <SkeletonRows rows={4} />
        </Loading>
      )}
      {list.state === 'failed' && (
        <LoadFailed what="Your conversations" onRetry={onRetry}>
          {list.error}
        </LoadFailed>
      )}
      {list.state === 'ready' && list.items.length === 0 && (
        <EmptyState
          action={
            // the box is where the first question is asked: the link closes the drawer, then the box takes focus
            <EmptyAction
              to="/assistant"
              onClick={() => {
                onNavigate?.()
                setTimeout(() => document.getElementById('question')?.focus(), 0)
              }}
            >
              {ASK_FIRST}
            </EmptyAction>
          }
        >
          {NO_CONVERSATIONS}
        </EmptyState>
      )}
      {searching && list.items.length > 0 && matches.length === 0 && (
        <p role="status" className="text-text-secondary">
          {historyNone(query.trim())}
        </p>
      )}
      {searching && matches.length > 0 && (
        <Group heading={HISTORY_MATCHES}>{matches.map(row)}</Group>
      )}
      {!searching && groups.map((group) => (
        <Group key={group.key} heading={group.label}>
          {group.items.map(row)}
        </Group>
      ))}
      <div>
        <TextLink to="/settings/memory" onClick={onNavigate}>
          {MEMORY_LINK}
        </TextLink>
      </div>
    </div>
  )
}

/** A titled group of rows (design-system.md §3.2: `footnote`, 600, in the secondary text colour). */
function Group({ heading, children }) {
  const headingId = useId()
  return (
    <section aria-labelledby={headingId} className="flex flex-col gap-1">
      <h3 id={headingId} className="text-footnote font-semibold text-text-secondary">
        {heading}
      </h3>
      <ul className="flex flex-col">{children}</ul>
    </section>
  )
}
