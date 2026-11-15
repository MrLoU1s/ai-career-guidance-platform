import { useId, useMemo, useState } from 'react'
import { MessageSquarePlus, Search } from 'lucide-react'
import { Link, useLocation } from 'react-router'

import { HISTORY_MATCHES } from '../chat/copy.js'
import { groupConversations } from '../chat/historyGroups.js'
import { Button, fieldClass } from './controls.jsx'
import { fold } from './fold.js'
import { IconLink } from './controls.jsx'
import { OverflowMenu } from './OverflowMenu.jsx'
import { EmptyAction, EmptyState, LoadFailed, Loading, SkeletonRows } from './states.jsx'
import { TextLink } from './ui.jsx'

/** In the sidebar the search appears once there are more rows than this: a glance finds one among six (Decision 145). */
export const SEARCH_FROM = 6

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

/**
 * One history, three sources (Sprint 8E.2; second-redesign-plan.md): the conversations of the Assistant, the past coaching of the CV tab
 * and the practice sessions of the Interview tab. The shell draws it as a drawer on a phone and in the sidebar from 1024 px; a tab's root
 * screen hands the shell its `source` (see `useHistorySource`) and the shell draws this.
 *
 * A row is a short title and one quiet line beneath it (what it is and how far it got); the dates are the group headings (Today,
 * Yesterday, Earlier this week, a month: design-system.md §18). Search filters by title as the student types, without case or accents.
 * A row may carry its own More menu (the Assistant's Rename and Delete).
 *
 * `source`:
 *  - `title`, `loadingWhat`, `failedWhat`, `searchLabel`, `searchPlaceholder`, `noMatch(query)`: the words
 *  - `state` ('loading' | 'ready' | 'failed'), `error`, `onRetry`
 *  - `items`: `{ key, to, title, quiet, tag, startedAt, menu }`; `tag` (Decision 150) is "written by the model" on a row for a direction
 *    beyond the catalogue: it is part of `quiet` (read out in the sidebar, shown in the drawer) and is added to the row's tooltip too; `menu` is `{ label, items: [{ label, icon, destructive, onSelect }] }`
 *  - `newAction`: `{ to, label }` for a leading "New ..." row (the Assistant only), `footer`: `{ to, label }` for a link at the foot
 *  - `empty`: `{ words, action: { to, label, onClick } }`; with no `to` the action is a button that only moves focus on the screen
 *  - `disabled`: the row menus wait (an answer is being written)
 *
 * In the sidebar (`compact`, Decision 145) a row is one line, cut with an ellipsis and whole in its tooltip, its quiet line read only by a
 * screen reader and its menu shown while the pointer is over it; "New conversation" is a plus beside the heading; and the search appears
 * once there are more rows than a glance takes in.
 *
 * @param onNavigate called when a link is pressed (the drawer closes)
 * @param heading false inside the drawer, whose own title says it
 * @param compact the sidebar's one-line rows
 */
export function History({ source, heading = true, headingId, onNavigate, now, compact = false }) {
  const [query, setQuery] = useState('')
  const searchId = useId()
  const listId = useId()
  const { pathname } = useLocation()
  const words = fold(query.trim())
  const searching = words.length > 0
  const { items, state } = source
  const showSearch = !compact || items.length > SEARCH_FROM
  // the sidebar's rows sit flush with the navigation's own (px-4 inside the bar's px-2), the drawer's inside its padding
  const inset = compact ? 'px-4' : ''
  const newConversation = () => {
    onNavigate?.()
    setTimeout(() => document.getElementById('question')?.focus(), 0)
  }

  const groups = useMemo(() => groupConversations(items, now), [items, now])
  const matches = useMemo(
    () =>
      searching
        ? [...items].sort((a, b) => new Date(b.startedAt) - new Date(a.startedAt)).filter((item) => fold(item.title).includes(words))
        : [],
    [items, searching, words],
  )

  const row = (item) => {
    const active = pathname === item.to
    return (
      <li key={item.key} className="group flex items-center gap-1">
        <Link
          to={item.to}
          // named by its title; the quiet line is its description, so a screen reader hears both and a test finds the row by its title
          aria-label={item.title}
          aria-describedby={item.quiet ? `${listId}-${item.key}` : undefined}
          aria-current={active ? 'page' : undefined}
          title={compact ? (item.tag ? `${item.title} · ${item.tag}` : item.title) : undefined}
          onClick={onNavigate}
          className={
            'flex min-h-11 min-w-0 grow flex-col justify-center rounded-control py-2 transition-colors duration-(--duration-fast) ' +
            `ease-standard active:bg-fill active:duration-0 ${active ? 'bg-fill' : ''} ${compact ? 'px-4' : 'px-3'}`
          }
        >
          <span className={`${compact ? 'truncate' : 'wrap-anywhere'} ${active ? 'font-semibold' : ''}`}>{item.title}</span>
          {item.quiet && (
            <span id={`${listId}-${item.key}`} className={compact ? 'sr-only' : 'wrap-anywhere text-footnote text-text-secondary'}>
              {item.quiet}
            </span>
          )}
        </Link>
        {item.menu && (
          <OverflowMenu
            label={item.menu.label}
            disabled={source.disabled}
            items={item.menu.items}
            // in the sidebar the menu shows while the pointer or the focus is on the row, and always where there is no pointer to hover (visibility, not opacity: text is never faded, contrast.test.js)
            className={compact ? 'invisible group-focus-within:visible group-hover:visible [@media(hover:none)]:visible' : ''}
          />
        )}
      </li>
    )
  }

  return (
    <div className={compact ? 'flex flex-col gap-3 py-2' : 'flex flex-col gap-4 p-4'}>
      {source.newAction && !compact && (
        <Link
          to={source.newAction.to}
          onClick={newConversation}
          className="flex min-h-11 items-center gap-3 rounded-control bg-grouped px-3 py-2 font-semibold transition-colors duration-(--duration-fast) ease-standard active:bg-fill active:duration-0"
        >
          <MessageSquarePlus aria-hidden="true" strokeWidth={1.75} className="size-[1.25em] shrink-0" />
          {source.newAction.label}
        </Link>
      )}
      {heading && !compact && (
        <h2 id={headingId} tabIndex={-1} className="text-headline">
          {source.title}
        </h2>
      )}
      {heading && compact && (
        <div className="flex min-h-11 items-center justify-between gap-1 pl-4">
          <h2 id={headingId} tabIndex={-1} className="min-w-0 truncate text-subhead font-semibold text-text-secondary">
            {source.title}
          </h2>
          {source.newAction && (
            <IconLink to={source.newAction.to} label={source.newAction.label} icon={MessageSquarePlus} onClick={newConversation} />
          )}
        </div>
      )}
      {showSearch && (
        <div className={`relative flex items-center ${compact ? 'mx-2' : ''}`}>
        <Search aria-hidden="true" strokeWidth={1.75} className="pointer-events-none absolute left-3 size-[1.25em] text-text-secondary" />
        <input
          id={searchId}
          type="search"
          aria-label={source.searchLabel}
          placeholder={source.searchPlaceholder}
          autoComplete="off"
          enterKeyHint="search"
          value={query}
          onChange={(event) => setQuery(event.target.value)}
          className={`${fieldClass} pl-12`}
        />
        </div>
      )}
      {state === 'loading' && (
        <Loading what={source.loadingWhat}>
          <SkeletonRows rows={4} />
        </Loading>
      )}
      {state === 'failed' && (
        <LoadFailed what={source.failedWhat} onRetry={source.onRetry}>
          {source.error}
        </LoadFailed>
      )}
      {state === 'ready' && items.length === 0 && source.empty && (
        <EmptyState
          action={
            // a link where the action goes to another screen (the Assistant's first question), a button where it only moves focus on this one
            source.empty.action.to ? (
              <EmptyAction
                to={source.empty.action.to}
                onClick={() => {
                  onNavigate?.()
                  source.empty.action.onClick?.()
                }}
              >
                {source.empty.action.label}
              </EmptyAction>
            ) : (
              <Button
                onClick={() => {
                  onNavigate?.()
                  source.empty.action.onClick?.()
                }}
              >
                {source.empty.action.label}
              </Button>
            )
          }
        >
          {source.empty.words}
        </EmptyState>
      )}
      {searching && items.length > 0 && matches.length === 0 && (
        <p role="status" className={`text-text-secondary ${inset}`}>
          {source.noMatch(query.trim())}
        </p>
      )}
      {searching && matches.length > 0 && (
        <Group heading={source.matchesHeading ?? HISTORY_MATCHES} inset={inset}>
          {matches.map(row)}
        </Group>
      )}
      {!searching &&
        groups.map((group) => (
          <Group key={group.key} heading={group.label} inset={inset}>
            {group.items.map(row)}
          </Group>
        ))}
      {source.footer && (
        <div className={inset}>
          <TextLink to={source.footer.to} onClick={onNavigate}>
            {source.footer.label}
          </TextLink>
        </div>
      )}
    </div>
  )
}

/** A titled group of rows (design-system.md §3.2: `footnote`, 600, in the secondary text colour). */
function Group({ heading, children, inset = '' }) {
  const headingId = useId()
  return (
    <section aria-labelledby={headingId} className="flex flex-col gap-1">
      <h3 id={headingId} className={`text-footnote font-semibold text-text-secondary ${inset}`}>
        {heading}
      </h3>
      <ul className="flex flex-col">{children}</ul>
    </section>
  )
}
