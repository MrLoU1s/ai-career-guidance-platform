import { useCallback, useEffect, useMemo, useState } from 'react'

import { getCredits, listConversations } from '../api.js'
import {
  ASK_FIRST,
  HISTORY_LOADING,
  HISTORY_SEARCH,
  HISTORY_SEARCH_PLACEHOLDER,
  HISTORY_TITLE,
  NEW_CONVERSATION,
  NO_CONVERSATIONS,
  historyNone,
} from '../chat/copy.js'
import { labelOf } from '../components/History.jsx'
import { useHistorySource } from '../components/shell.jsx'
import { LoadFailed, Loading, SkeletonRows } from '../components/states.jsx'
import { describe } from '../errors.js'

// Screen S10 (Decision 48(f); Decision 53, D3): the attribution text every credited source requires, one section for
// each, as plain text. Every "Retrieved from:" line links here, which is how the licences' credit conditions are met.
// The text is the server's, read from the source register, and is shown untouched: no link is made from it, and no
// logo or emblem appears (the ILO's terms forbid its emblem).
export function Sources() {
  const [credits, setCredits] = useState({ state: 'loading', items: [], error: null })

  const load = useCallback(() => {
    setCredits({ state: 'loading', items: [], error: null })
    getCredits()
      .then((items) => setCredits({ state: 'ready', items, error: null }))
      .catch((error) => setCredits({ state: 'failed', items: [], error: describe(error) }))
  }, [])

  useEffect(() => {
    load()
  }, [load])

  // This page is in the Assistant's area, so from 1024 px the sidebar keeps the Assistant's history beneath the navigation, as the CV and
  // Interview tabs keep theirs on a pushed screen (Sprint 8E.10's review of 8E.1). The rows are plain links here: Rename and Delete stay
  // with the conversation's own screen.
  const [conversations, setConversations] = useState({ state: 'loading', items: [], error: null })
  const loadConversations = useCallback(() => {
    setConversations((current) => ({ ...current, state: 'loading', error: null }))
    listConversations()
      .then((items) => setConversations({ state: 'ready', items: Array.isArray(items) ? items : [], error: null }))
      .catch((error) => setConversations({ state: 'failed', items: [], error: describe(error) }))
  }, [])
  useEffect(() => {
    loadConversations()
  }, [loadConversations])
  const history = useMemo(
    () => ({
      title: HISTORY_TITLE,
      loadingWhat: HISTORY_LOADING,
      failedWhat: 'Your conversations',
      searchLabel: HISTORY_SEARCH,
      searchPlaceholder: HISTORY_SEARCH_PLACEHOLDER,
      noMatch: historyNone,
      state: conversations.state,
      error: conversations.error,
      onRetry: loadConversations,
      newAction: { to: '/assistant', label: NEW_CONVERSATION },
      empty: { words: NO_CONVERSATIONS, action: { to: '/assistant', label: ASK_FIRST } },
      items: conversations.items.map((conversation) => ({
        key: conversation.conversationId,
        to: `/assistant/${conversation.conversationId}`,
        title: labelOf(conversation),
        quiet: null,
        startedAt: conversation.startedAt,
      })),
    }),
    [conversations, loadConversations],
  )
  useHistorySource(history)

  return (
    <div className="flex max-w-content flex-col gap-6">
      <div className="flex flex-col gap-2">
        <h1 className="text-title-1">Sources and credits</h1>
        <p className="text-text-secondary">Answers are drawn from these sources. Each is credited as its licence requires.</p>
      </div>
      {credits.state === 'loading' && (
        <Loading what="Loading the sources…">
          <SkeletonRows rows={4} />
        </Loading>
      )}
      {credits.state === 'failed' && (
        <LoadFailed what="The list of sources" onRetry={load}>
          {credits.error}
        </LoadFailed>
      )}
      {credits.state === 'ready' && (
        <ul className="flex flex-col divide-y divide-separator border-y border-separator">
          {credits.items.map((credit) => (
            <li key={credit.sourceId} className="flex flex-col gap-2 py-6">
              <h2 className="text-title-2">{credit.name}</h2>
              <p className="whitespace-pre-line break-words">{credit.attribution}</p>
            </li>
          ))}
        </ul>
      )}
    </div>
  )
}
