import { useState } from 'react'

import { Composer } from '../components/Composer.jsx'
import { History, labelOf } from '../components/History.jsx'
import { HISTORY_LOADING, HISTORY_SEARCH, HISTORY_SEARCH_PLACEHOLDER, HISTORY_TITLE, NEW_CONVERSATION, NO_CONVERSATIONS, ASK_FIRST, historyNone } from '../chat/copy.js'

// Sprint 8C.4's conversation layer (design-system.md §18): the composer in its states and the history with a long list, for Muiyuro's
// look at 360 and 1280 px at the round of pictures after 8C.5. Development builds only, as the turn's preview (App.jsx): nothing here
// calls the server, and the dates are made from today so the groups are always the same.
const ago = (days, hour = 9) => {
  const date = new Date()
  date.setDate(date.getDate() - days)
  date.setHours(hour, 0, 0, 0)
  return date.toISOString()
}
const TITLES = [
  [0, 'What goes in a CV?'],
  [0, 'Which universities offer actuarial science, and what grade does each ask for?'],
  [1, 'Café jobs near campus'],
  [3, 'Interview questions for a graduate trainee'],
  [5, 'Choosing a career'],
  [12, 'Which course for data work?'],
  [40, 'Internship letters'],
  [75, 'Pupillage and the bar exam'],
]
const ITEMS = TITLES.map(([days, title], index) => ({ conversationId: index + 1, startedAt: ago(days), title }))
ITEMS.push({ conversationId: 99, startedAt: ago(2, 20), title: null })

/** The history's source for a list of conversations, as the assistant hands it to the shell. */
const previewSource = (items) => ({
  area: '/assistant',
  title: HISTORY_TITLE,
  openLabel: 'Open your conversations',
  loadingWhat: HISTORY_LOADING,
  failedWhat: 'Your conversations',
  searchLabel: HISTORY_SEARCH,
  searchPlaceholder: HISTORY_SEARCH_PLACEHOLDER,
  noMatch: historyNone,
  state: 'ready',
  error: null,
  onRetry: () => {},
  newAction: { to: '/assistant', label: NEW_CONVERSATION },
  empty: { words: NO_CONVERSATIONS, action: { to: '/assistant', label: ASK_FIRST } },
  items: items.map((conversation) => ({
    key: conversation.conversationId,
    to: `/assistant/${conversation.conversationId}`,
    title: labelOf(conversation),
    quiet: null,
    startedAt: conversation.startedAt,
  })),
})

const LONG = 'Tell me more about what an actuary does day to day,\nwhich exams I would sit and in what order,\nwhat the pay is like in Kenya,\nwhich employers hire graduates,\nhow internships work,\nand whether a mathematics degree is enough.\nAlso what I should do before I graduate.'

function Part({ id, title, children }) {
  return (
    <section aria-labelledby={id} className="flex flex-col gap-4 border-t border-separator pt-6">
      <h2 id={id} className="text-title-3">
        {title}
      </h2>
      {children}
    </section>
  )
}

/** A composer in a frame of its own, so that its pinned bar stays where it is drawn. */
function Frame({ start = '', ...state }) {
  const [value, setValue] = useState(start)
  return (
    <div className="flex h-48 flex-col justify-end overflow-hidden rounded-card bg-grouped px-4">
      <Composer
        label="Your question"
        value={value}
        onChange={setValue}
        onSend={() => setValue('')}
        placeholder="Ask a follow-up question…"
        maxLength={2000}
        {...state}
      />
    </div>
  )
}

export default function ConversationPreview() {
  return (
    <main className="mx-auto flex min-h-dvh max-w-content flex-col gap-8 px-4 py-8">
      <h1 className="text-title-1">Conversation preview</h1>

      <Part id="composer-empty" title="Composer, empty (press Send to see what it needs)">
        <Frame />
      </Part>
      <Part id="composer-grown" title="Composer, grown to six lines and scrolling inside itself">
        <Frame start={LONG} />
      </Part>
      <Part id="composer-answering" title="Composer, an answer being written (Stop, and words typed meanwhile wait)">
        <Frame start="And what about pay?" answering />
      </Part>
      <Part id="composer-stopping" title="Composer, Stop landing">
        <Frame answering stopping />
      </Part>
      <Part id="composer-blocked" title="Composer, another conversation being answered (Send waits)">
        <Frame
          start="A question for later"
          sendBlocked
          status={<p className="text-text-secondary">Your question in another conversation is still being answered.</p>}
        />
      </Part>

      <Part id="history-part" title="History, grouped by day and by month, with a search over titles">
        <div className="max-w-[17.5rem] rounded-card bg-grouped">
          <History source={previewSource(ITEMS)} headingId="preview-history-heading" />
        </div>
      </Part>
      <Part id="history-empty" title="History, no conversations">
        <div className="max-w-[17.5rem] rounded-card bg-grouped">
          <History source={previewSource([])} />
        </div>
      </Part>
    </main>
  )
}
