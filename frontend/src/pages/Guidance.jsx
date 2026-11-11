import { useCallback, useEffect, useMemo, useRef, useState } from 'react'
import { ArrowDown, MessageCircle, MessageSquarePlus } from 'lucide-react'
import { useLocation, useNavigate, useParams } from 'react-router'

import {
  deleteConversation,
  getMessages,
  getProfile,
  getStarters,
  keepInterestFacets,
  saveRecordEntry,
  setProjectStatus,
  listConversations,
  rememberNote,
  renameConversation,
  saveProfile,
  startConversation,
  switchVersion,
} from '../api.js'
import { Composer } from '../components/Composer.jsx'
import { labelOf } from '../components/History.jsx'
import { KeepCard } from '../components/KeepCard.jsx'
import { FailedTurn, Message } from '../components/Message.jsx'
import { ErrorMessage, inputClass } from '../components/ui.jsx'
import { describe } from '../errors.js'
import { useDraft } from '../drafts.js'
import { arrivedIn, useChat } from '../chat/ChatContext.jsx'
import { FLOWS } from '../chat/flows.js'
import { HISTORY_BUTTON, keyboardStops, moveInOrder } from '../chat/keyboardOrder.js'
import { applyChange } from '../chat/profileChange.js'
import {
  ANSWER_READY,
  ASSISTANT_TITLE,
  CANCEL,
  CONVERSATION_MORE,
  CONVERSATION_NAME,
  DELETE_CONFIRM,
  DELETE_CONVERSATION,
  DELETE_TITLE,
  ASK_FIRST,
  EMPTY_THREAD,
  GREETING,
  THREAD_LOADING,
  HISTORY_LOADING,
  HISTORY_OPEN,
  HISTORY_SEARCH,
  HISTORY_SEARCH_PLACEHOLDER,
  HISTORY_TITLE,
  NO_CONVERSATIONS,
  historyNone,
  moreFor,
  JUMP_TO_LATEST,
  NEW_CONVERSATION,
  OTHER_CONVERSATION,
  PLACEHOLDER_FIRST,
  PLACEHOLDER_FOLLOW_UP,
  RENAME,
  RENAME_TITLE,
  SAVE_NAME,
  STARTERS_HEADING,
} from '../chat/copy.js'
import { PenIcon } from '../components/AnimatedIcons.jsx'
import { Button, IconLink } from '../components/controls.jsx'
import { OverflowMenu } from '../components/OverflowMenu.jsx'
import { ConfirmSheet, Sheet } from '../components/Sheet.jsx'
import { MEMORY_LINK } from '../memoryText.js'
import { ShellBar, useCloseHistory, useHistorySource, usePageTitle } from '../components/shell.jsx'
import { LoadFailed, Loading, SkeletonThread } from '../components/states.jsx'
import { StartPanel } from '../components/StartPanel.jsx'

/** A question can be at most this long (AskRequest.MAX_LENGTH, 2000 characters). */
const MAX_QUESTION_LENGTH = 2000

// where focus goes when the row a sheet was opened from has gone (a deleted conversation): the drawer's heading, which the shell draws
const DRAWER_HEADING = 'history-drawer-heading'

const timeOfDay = new Intl.DateTimeFormat('en-GB', { hour: '2-digit', minute: '2-digit' })

const same = (a, b) => String(a ?? '') === String(b ?? '')

// FR-03 / UC-03, screens S9 (Figure 4.11). The list of the student's conversations, the thread with each answer's
// "Retrieved from:" line and, since Decision 92, its web sources, and the question box. Everything the server says is shown as
// sent; the words this screen adds are in chat/copy.js. An answer is shown as it is written (item B4, Decision 64) and replaced by
// the stored message at the end; the step the stream reports says what the assistant is doing, so the screen no longer polls for
// it. Follow-up questions arrive as buttons that send their words. Since Sprint 8B (E3; Decision 100(i)) the student can edit any
// message they sent, regenerate the latest answer, switch between versions with the arrows and stop an answer being written; and
// rename or delete a conversation from its More menu (Decision 112(f); renaming in a sheet, deleting asked first in one, T-11).
export function Guidance() {
  const { conversationId: param } = useParams()
  const conversationId = param ?? null
  const { pending, failure, version, send, stop, clearFailure } = useChat()
  const location = useLocation()
  const navigate = useNavigate()

  const [list, setList] = useState({ state: 'loading', items: [], error: null })
  const [thread, setThread] = useState({ state: conversationId ? 'loading' : 'ready', messages: [], error: null })
  // "Ask in chat" on the Recommendations screen arrives with an editable question for the box. It is only a draft:
  // nothing is sent until the student presses Send, and it is not kept until they change it, so the history entry that carried it is
  // cleared at once and a reload or a later visit starts with an empty box (G-c acceptance test 8). What the student types is kept on the
  // device, one box for each conversation, and put back when they return (T-21; design-system.md §21).
  // While the answer to a question asked from the empty assistant is written, the address moves to the conversation that question made;
  // the box stays the new conversation's all that time, so the move cannot swap it under the student's fingers (the router commits the
  // new address in its own transition, a render later than the screen's own state), and what they typed meanwhile is carried to the
  // conversation when the answer ends.
  const madeHere = useRef(null)
  if (pending !== null && pending.fromNew && (conversationId === null || same(conversationId, pending.conversationId))) {
    madeHere.current = pending.conversationId
  }
  const boxKey =
    pending !== null && pending.fromNew && (conversationId === null || same(conversationId, pending.conversationId))
      ? 'chat.new'
      : `chat.${conversationId ?? 'new'}`
  const [text, setText] = useDraft(boxKey, {
    seed: location.state?.draft ?? null,
    carry: (from, to) => from === 'chat.new' && madeHere.current !== null && to === `chat.${madeHere.current}`,
  })
  const [alert, setAlert] = useState(null)
  // Three questions for a new conversation (item P3), from the student's own profile and recommendations. A failure
  // shows none: they are a convenience and nothing depends on them.
  const [starters, setStarters] = useState([])
  // "Welcome back" (v2 plan 6.9): the model's greeting from the student's kept items and last conversation, or the fixed one from
  // their latest event, shown on an empty conversation; none when memory is off. With it, the suggestions waiting to be kept.
  const [welcome, setWelcome] = useState(null)
  const [suggested, setSuggested] = useState([])
  const loadedFor = useRef(conversationId)
  const bottom = useRef(null)
  // the composer's bar, pinned over the foot of the page: the thread's end is judged and scrolled to clear of it (T-07)
  const bar = useRef(null)
  // The history is the shell's (Sprint 8E.2): a drawer on a phone, opened from the menu button at the bar's leading edge, and the
  // sidebar's own list from 1024 px. This screen hands it the conversations and what a row's menu does.
  const closeHistory = useCloseHistory()
  // Rename and delete (Decision 112(f)), of the open conversation from the bar's More menu and of any from its row's: which of the two is
  // open and for which conversation, the name being typed, and a count that reloads the list.
  const [managing, setManaging] = useState(null)
  const deletedRow = useRef(false)
  const [name, setName] = useState('')
  const [renameError, setRenameError] = useState(null)
  const [listVersion, setListVersion] = useState(0)
  // a count that reads the open conversation again after a failed read (T-32)
  const [threadTry, setThreadTry] = useState(0)
  // A question that got no answer (T-08): kept in the thread with its reason and "Try again", until it is asked again, answered after
  // all (read again when the browser is back online), or the student moves to another conversation.
  const [failedTurn, setFailedTurn] = useState(null)
  // "Answer ready" in a polite live region when an answer is stored (T-17); the words themselves are not read out as they stream.
  const [announce, setAnnounce] = useState('')
  // Scrolling follows the answer only while the student is at the bottom (T-06; design-system.md §8.4).
  const [atBottom, setAtBottom] = useState(true)
  const following = useRef(true)
  const openedAt = useRef(null)
  const wasPending = useRef(false)

  // A question asked in a new conversation is shown here from the press, while the address moves to the conversation it created.
  // `askedHere` is this screen's own: a student who leaves and opens a new, empty assistant is told the question is elsewhere instead.
  const askedHere = useRef(false)
  if (conversationId !== null) {
    askedHere.current = false
  }
  const showingPending =
    pending !== null && (same(pending.conversationId, conversationId) || (conversationId === null && askedHere.current && pending.fromNew))
  // When an answer has been written, the stored conversation is read again; until it arrives the finished words stay drawn where they
  // are (T-06), so the thread never empties for a moment and the page never collapses under the student's eyes.
  const [settling, setSettling] = useState(null)
  // Held in the render that sees the answer end, not in an effect, so that no frame is ever drawn without it (React's pattern for state
  // that follows a change: react.dev, "storing information from previous renders").
  const [previousPending, setPreviousPending] = useState(pending)
  if (pending !== previousPending) {
    setPreviousPending(pending)
    if (pending === null && previousPending !== null && failure === null) {
      const newestId = thread.messages.reduce((highest, message) => Math.max(highest, Number(message.messageId) || 0), 0)
      setSettling({ ...previousPending, newestId })
    }
  }
  // The finished words stay drawn where the address has not yet moved to the conversation they made (the router commits that move in its
  // own transition, which a busy shell can hold back for a moment), as well as where it has.
  const settledHere =
    settling !== null && (same(settling.conversationId, conversationId) || (conversationId === null && askedHere.current && settling.fromNew))
  const drawn = showingPending ? pending : settledHere ? settling : null

  useEffect(() => {
    if (location.state?.draft !== undefined) {
      navigate(location.pathname, { replace: true, state: null })
    }
  }, [location.state, location.pathname, navigate])

  // The student's conversations, again whenever a question has been asked or has failed.
  useEffect(() => {
    let current = true
    listConversations()
      .then((items) => current && setList({ state: 'ready', items: Array.isArray(items) ? items : [], error: null }))
      .catch((error) => current && setList((previous) => ({ ...previous, state: 'failed', error: describe(error) })))
    return () => {
      current = false
    }
  }, [version, listVersion])

  // The open conversation's messages: the stored messages are the truth, so they are read again after every question.
  useEffect(() => {
    if (conversationId === null) {
      loadedFor.current = null
      setThread({ state: 'ready', messages: [], error: null })
      return undefined
    }
    if (!same(loadedFor.current, conversationId)) {
      loadedFor.current = conversationId
      setThread({ state: 'loading', messages: [], error: null })
    }
    let current = true
    getMessages(conversationId)
      .then((messages) => {
        if (current) {
          setThread({ state: 'ready', messages, error: null })
          // a read that began before the answer was stored does not hold it yet: the finished words stay until one does
          setSettling((held) => (held !== null && arrivedIn(messages, { anchor: held.anchor, newestId: held.newestId }) ? null : held))
        }
      })
      .catch((error) => {
        if (current) {
          const gone = error.status === 404
          setThread((previous) => ({ state: gone ? 'notfound' : 'failed', messages: gone ? [] : previous.messages, error: describe(error) }))
        }
      })
    return () => {
      current = false
    }
  }, [conversationId, version, threadTry])

  useEffect(() => {
    if (conversationId !== null) {
      setStarters([])
      setWelcome(null)
      setSuggested([])
      return undefined
    }
    let current = true
    getStarters()
      .then((found) => {
        if (current) {
          setStarters(Array.isArray(found?.questions) ? found.questions : [])
          setWelcome(typeof found?.welcome === 'string' && found.welcome !== '' ? found.welcome : null)
          setSuggested(Array.isArray(found?.pending) ? found.pending : [])
        }
      })
      .catch(() => current && setStarters([]))
    return () => {
      current = false
    }
  }, [conversationId])

  // A question that got no answer stays in the thread under its question, with the reason and "Try again" (T-08), in one place only:
  // never also above the box.
  useEffect(() => {
    if (failure !== null && same(failure.conversationId, conversationId)) {
      setFailedTurn(failure)
      clearFailure()
    }
  }, [failure, conversationId, clearFailure])

  useEffect(() => {
    setAlert(null)
    setManaging(null)
    setFailedTurn(null)
  }, [conversationId])

  // Back online (T-08): the stored conversation is read again, and an answer the server finished meanwhile replaces the failed turn.
  useEffect(() => {
    if (failedTurn === null || conversationId === null) {
      return undefined
    }
    const reread = () =>
      getMessages(conversationId)
        .then((messages) => {
          if (arrivedIn(messages, failedTurn.known)) {
            setThread({ state: 'ready', messages, error: null })
            setFailedTurn(null)
          }
        })
        .catch(() => {})
    window.addEventListener('online', reread)
    return () => window.removeEventListener('online', reread)
  }, [failedTurn, conversationId])

  // The thread's end, brought into view clear of the composer's bar pinned over the foot of the page (T-07).
  const toEnd = useCallback(() => {
    const end = bottom.current
    if (end) {
      end.style.scrollMarginBottom = `${bar.current?.offsetHeight ?? 0}px`
      end.scrollIntoView?.({ block: 'end' })
    }
  }, [])

  // Whether the student is at the bottom of the page: only then does the view follow the words (T-06).
  useEffect(() => {
    const measure = () => {
      // the end of the thread, not of the page: what lies below it (the box) is not the conversation; and not past the top of the
      // composer's bar, which lies over the foot of the page (T-07)
      const end = bottom.current?.getBoundingClientRect().bottom ?? 0
      const barTop = bar.current?.getBoundingClientRect().top ?? 0
      const visibleEnd = barTop > 0 ? Math.min(barTop, window.innerHeight) : window.innerHeight
      const near = end - visibleEnd < 96
      following.current = near
      setAtBottom(near)
    }
    window.addEventListener('scroll', measure, { passive: true })
    return () => window.removeEventListener('scroll', measure)
  }, [])

  // A box that grows with what is typed (T-07) must not cover the end of the thread for a student who is reading it: the page keeps
  // its place against the end by the height the bar gained.
  const hasComposer = thread.state !== 'notfound'
  useEffect(() => {
    const node = bar.current
    if (!hasComposer || !node || typeof ResizeObserver === 'undefined') {
      return undefined
    }
    let height = node.offsetHeight
    const watch = new ResizeObserver(() => {
      const next = node.offsetHeight
      if (next > height && following.current) {
        window.scrollBy(0, next - height)
      }
      height = next
    })
    watch.observe(node)
    return () => watch.disconnect()
  }, [hasComposer])

  // While this conversation's answer is written: the student's own question takes them to the bottom once, then the view follows the
  // words only while they stay there. Nothing moves when the answer is stored; "Answer ready" is announced instead.
  const streamed = showingPending ? pending.text : null
  useEffect(() => {
    if (showingPending && !wasPending.current) {
      following.current = true
      // a conversation asked in is already open where the student is: its answer arriving is not a reason to move the view
      openedAt.current = conversationId
      setAnnounce('')
      toEnd()
    }
    if (!showingPending && wasPending.current && pending === null && failure === null) {
      setAnnounce(ANSWER_READY)
    }
    wasPending.current = showingPending
  }, [showingPending, pending, failure, conversationId, toEnd])
  useEffect(() => {
    if (streamed !== null && following.current) {
      toEnd()
    }
  }, [streamed, toEnd])

  // A conversation opened (or reopened) lands at the start of its last answer, not on its last line.
  useEffect(() => {
    if (showingPending) {
      // a conversation created by the question being answered is already where the student is
      openedAt.current = conversationId
      return
    }
    if (thread.state !== 'ready' || settling !== null || conversationId === null || same(openedAt.current, conversationId)) {
      return
    }
    openedAt.current = conversationId
    const answers = document.querySelectorAll('[data-turn="answer"]')
    answers[answers.length - 1]?.scrollIntoView?.({ block: 'start' })
  }, [thread.state, showingPending, settling, conversationId])

  // Sending waits while a request is in flight (an answer being written, here or in another conversation; the conversation being read);
  // typing never does, and a box with nothing in it says what it needs when Send is pressed (T-03, T-07).
  const sendBlocked = pending !== null || thread.state !== 'ready'
  // Where the next question sits (E3 plan §5.14): after the last message shown, and newer than any the screen knows.
  const lastId = thread.messages.length > 0 ? (thread.messages[thread.messages.length - 1].messageId ?? null) : null
  const newestId = thread.messages.reduce((highest, message) => Math.max(highest, Number(message.messageId) || 0), 0)

  const submit = useCallback(
    (event) => {
      event?.preventDefault()
      const question = text.trim()
      if (question === '' || pending !== null) {
        return
      }
      setAlert(null)
      setFailedTurn(null)
      setText('')
      askedHere.current = conversationId === null
      send({ conversationId, question, known: { anchor: lastId, newestId } })
    },
    [text, pending, send, conversationId, lastId, newestId],
  )

  // A question that could mean several careers (item U4): the button asks the student's last question again, about the career
  // chosen. The words are the student's own question with the career's title added, so the assistant finds the career in them.
  const choose = useCallback(
    (action) => {
      if (pending !== null) {
        return
      }
      const asked = [...thread.messages].reverse().find((message) => message.sender === 'STUDENT')
      const question = `${(asked?.content ?? '').slice(0, MAX_QUESTION_LENGTH - 200)} (about ${action.label})`.trim()
      setAlert(null)
      send({ conversationId, question, known: { anchor: lastId, newestId } })
    },
    [pending, send, conversationId, thread.messages, lastId, newestId],
  )

  // A profile change the assistant offered (item A1e). It is made only here, on the student's press, through the Profile
  // screen's own endpoint, so FR-02's caps and messages apply; the assistant itself never saves anything.
  const confirmChange = useCallback(async (card) => {
    // "Remember that ..." (item M3): the note is kept only now, on the student's press, through the memory endpoint
    if (card?.action === 'REMEMBER') {
      await rememberNote(card.note, card.kind, {
        rulesOut: (card.rulesOut ?? []).map((career) => career.careerId),
        rulesIn: (card.rulesIn ?? []).map((career) => career.careerId),
      })
      return 'added'
    }
    // a line about the work the student enjoys (Decision 95(f)): kept on the profile, and in memory when memory is on
    if (card?.action === 'KEEP_FACET') {
      await keepInterestFacets([card.facet])
      return 'added'
    }
    // FR-13: an entry for the record, or a project's status, saved through the record's own endpoints with their limits
    if (card?.action === 'ADD_RECORD_ENTRY') {
      await saveRecordEntry(card.entry, 'conversation')
      return 'added'
    }
    if (card?.action === 'SET_PROJECT_STATUS') {
      await setProjectStatus(card.entryId, card.status)
      return 'added'
    }
    const { changed, request } = applyChange(await getProfile(), card)
    if (!changed) {
      return 'already'
    }
    await saveProfile(request)
    return 'added'
  }, [])

  // A choice in a flow (item G1): the button's own words are the student's next message.
  const say = useCallback(
    (words) => {
      if (pending !== null) {
        return
      }
      setAlert(null)
      send({ conversationId, question: words, known: { anchor: lastId, newestId } })
    },
    [pending, send, conversationId, lastId, newestId],
  )

  // E3 (plan §4): an edit asks the new words from the edited message's place; the earlier version and all after it are kept.
  const edit = useCallback(
    (messageId, words) => {
      if (pending !== null) {
        return
      }
      const edited = thread.messages.find((message) => same(message.messageId, messageId))
      setAlert(null)
      send({ conversationId, question: words, editOf: messageId, known: { anchor: edited?.parentId ?? null, newestId } })
    },
    [pending, send, conversationId, thread.messages, newestId],
  )

  // E3: the latest answer written again, from the same question.
  const regenerate = useCallback(
    (messageId) => {
      if (pending !== null) {
        return
      }
      const answer = thread.messages.find((message) => same(message.messageId, messageId))
      setAlert(null)
      send({ conversationId, question: '', regenerateOf: messageId, known: { anchor: answer?.parentId ?? null, newestId } })
    },
    [pending, send, conversationId, thread.messages, newestId],
  )

  // "Try again" (T-08): the same question, asked again from the same place, as it was first asked.
  const retry = useCallback(() => {
    if (pending !== null || failedTurn === null) {
      return
    }
    const again = failedTurn
    setFailedTurn(null)
    send({
      conversationId,
      question: again.question,
      known: again.known ?? { anchor: lastId, newestId },
      more: again.more,
      rewrite: again.rewrite,
      editOf: again.editOf,
      regenerateOf: again.regenerateOf,
    })
  }, [pending, failedTurn, send, conversationId, lastId, newestId])

  // E3: the arrows show the branch under another version, as the student left it; the server answers with the path then shown.
  const switchTo = useCallback(
    async (messageId) => {
      if (pending !== null || messageId == null) {
        return
      }
      try {
        const messages = await switchVersion(conversationId, messageId)
        setThread({ state: 'ready', messages, error: null })
        setListVersion((current) => current + 1)
      } catch (error) {
        setAlert(describe(error))
      }
    },
    [pending, conversationId],
  )

  // Decision 112(f): a conversation's own name, and its deletion after the question in a sheet. They act on the conversation the sheet
  // was opened for: the open one from the bar's menu, any one from its row's (T-29).
  const manage = useCallback((kind, conversation) => {
    deletedRow.current = false
    setRenameError(null)
    setName(conversation.title ?? '')
    setManaging({ kind, conversation })
  }, [])
  const saveName = useCallback(
    async (event) => {
      event?.preventDefault()
      setRenameError(null)
      try {
        await renameConversation(managing.conversation.conversationId, name.trim())
        setManaging(null)
        setListVersion((current) => current + 1)
      } catch (error) {
        setRenameError(describe(error) ?? Object.values(error?.fieldErrors ?? {})[0])
      }
    },
    [managing, name],
  )
  // the sheet says a failure itself and stays open (T-11)
  const confirmDelete = useCallback(async () => {
    const gone = managing.conversation.conversationId
    await deleteConversation(gone)
    deletedRow.current = true
    // its row goes in the same render that closes the sheet, so focus can go to the history's heading, not to a button that is gone
    setList((previous) => ({ ...previous, items: previous.items.filter((item) => !same(item.conversationId, gone)) }))
    setManaging(null)
    setListVersion((current) => current + 1)
    if (same(gone, conversationId)) {
      closeHistory()
      navigate('/assistant', { replace: true })
    }
  }, [managing, conversationId, navigate, closeHistory])
  // The shell draws the history from what this screen hands it, a render after this screen's own state changes, so the row a sheet was
  // opened from is still on the page when the sheet closes. After a deletion focus is named here; after a cancel it returns to the row.
  const afterRowGone = () => (deletedRow.current ? (document.getElementById(DRAWER_HEADING) ?? document.getElementById(HISTORY_BUTTON)) : null)

  // A button that begins a flow opens a new conversation that starts in it, with the assistant's first message already there.
  const start = useCallback(
    async (action) => {
      if (!Object.hasOwn(FLOWS, action.target)) {
        return
      }
      try {
        const created = await startConversation({ flow: FLOWS[action.target] })
        navigate(`/assistant/${created.conversationId}`)
      } catch (error) {
        setAlert(describe(error))
      }
    },
    [navigate],
  )

  // "Try again" on a failed read (T-32): the list or the open conversation is read again, and shows as loading while it is
  const retryList = useCallback(() => {
    setList((previous) => ({ ...previous, state: previous.items.length > 0 ? previous.state : 'loading', error: null }))
    setListVersion((count) => count + 1)
  }, [])
  function retryThread() {
    setThread({ state: 'loading', messages: [], error: null })
    setThreadTry((count) => count + 1)
  }

  const hasMessages = thread.messages.length > 0 || drawn !== null
  // While an edit or a regeneration is answered, the conversation is shown up to the place it is asked from (E3 plan §5.17).
  const anchorAt = drawn !== null && drawn.branching ? thread.messages.findIndex((message) => same(message.messageId, drawn.anchor)) : -1
  const shownMessages = drawn !== null && drawn.branching ? thread.messages.slice(0, anchorAt + 1) : thread.messages
  const current = list.items.find((item) => same(item.conversationId, conversationId))
  // A conversation created by this very question is shown at once, not after a needless "loading".
  const view = thread.state === 'loading' && drawn !== null ? 'ready' : thread.state

  const title = conversationId !== null && current ? labelOf(current) : ASSISTANT_TITLE
  // the conversation's own name in the browser's tab, as the route's "Assistant" otherwise (T-17)
  usePageTitle(conversationId !== null && current ? title : null)
  const busy = pending !== null
  const historySource = useMemo(
    () => ({
      area: '/assistant',
      title: HISTORY_TITLE,
      openLabel: HISTORY_OPEN,
      loadingWhat: HISTORY_LOADING,
      failedWhat: 'Your conversations',
      searchLabel: HISTORY_SEARCH,
      searchPlaceholder: HISTORY_SEARCH_PLACEHOLDER,
      noMatch: historyNone,
      state: list.state,
      error: list.error,
      onRetry: retryList,
      disabled: busy,
      newAction: { to: '/assistant', label: NEW_CONVERSATION },
      footer: { to: '/settings/memory', label: MEMORY_LINK },
      empty: {
        words: NO_CONVERSATIONS,
        action: { to: '/assistant', label: ASK_FIRST, onClick: () => setTimeout(() => document.getElementById('question')?.focus(), 0) },
      },
      items: list.items.map((conversation) => {
        const label = labelOf(conversation)
        return {
          key: conversation.conversationId,
          to: `/assistant/${conversation.conversationId}`,
          title: label,
          // an untitled conversation is already named by its start, so the line would only say it again
          quiet: conversation.title ? timeOfDay.format(new Date(conversation.startedAt)) : null,
          startedAt: conversation.startedAt,
          menu: {
            label: moreFor(label),
            items: [
              { label: RENAME, icon: PenIcon, onSelect: () => manage('rename', conversation) },
              { label: DELETE_CONVERSATION, destructive: true, onSelect: () => manage('delete', conversation) },
            ],
          },
        }
      }),
    }),
    [list, busy, retryList, manage],
  )
  useHistorySource(historySource)

  // Tab from the box goes to the last answer's actions and then to the menu button that opens the history, and Shift+Tab back (T-24). The
  // button is in the shell's top bar, drawn up there from this screen, so its key presses arrive here through the portal; only the three
  // stops are moved.
  const keyboard = (event) => {
    if (event.key === 'Tab') {
      moveInOrder(event, keyboardStops({ composer: bar.current }))
    }
  }

  // The menu button is the shell's, in its bar, so its key presses no longer reach this screen through a portal: its own two moves are heard
  // here (the stops come from the screen, the button is only one of them)
  useEffect(() => {
    const fromHistoryButton = (event) => {
      if (event.target?.id === HISTORY_BUTTON) {
        keyboard(event)
      }
    }
    document.addEventListener('keydown', fromHistoryButton)
    return () => document.removeEventListener('keydown', fromHistoryButton)
  })

  return (
    <div className="flex grow flex-col" onKeyDown={keyboard}>
      <section aria-label="Conversation" className="mx-auto flex w-full min-w-0 max-w-conversation grow flex-col">
        {/* The shell's top bar carries the conversation's controls (T-02, T-17; design-system.md §19): the history, the conversation's title,
            which is the screen's heading, a new conversation and its More menu. They are drawn up there; their state stays here. */}
        <ShellBar>
          <h1 title={title} className="min-w-0 grow truncate px-2 text-bar-title font-semibold">
            {title}
          </h1>
          <IconLink to="/assistant" label={NEW_CONVERSATION} icon={MessageSquarePlus} />
          {view === 'ready' && conversationId !== null && (
            <OverflowMenu
              label={CONVERSATION_MORE}
              disabled={pending !== null}
              items={[
                { label: RENAME, icon: PenIcon, onSelect: () => current && manage('rename', current) },
                { label: DELETE_CONVERSATION, destructive: true, onSelect: () => current && manage('delete', current) },
              ]}
            />
          )}
        </ShellBar>

        <div className="flex grow flex-col gap-6 pt-4 pb-6">
          {view === 'loading' && (
            <Loading what={THREAD_LOADING}>
              <SkeletonThread />
            </Loading>
          )}
          {view === 'notfound' && <ErrorMessage>{thread.error}</ErrorMessage>}
          {view === 'failed' && (
            <LoadFailed what="This conversation" onRetry={retryThread}>
              {thread.error}
            </LoadFailed>
          )}
          {view === 'ready' && (
            <>
              {!hasMessages && (
                // the empty assistant opens like a person would: who is speaking, a greeting (the model's own when memory has one), and what
                // it can help with; its questions to start with follow (design-system.md §23)
                <div className="flex flex-col items-center gap-2 pt-4 text-center">
                  <span aria-hidden="true" className="flex size-12 items-center justify-center rounded-full bg-text text-on-action">
                    <MessageCircle strokeWidth={1.75} className="size-6" />
                  </span>
                  <p className="max-w-reading text-headline md:text-title-3">{welcome ?? GREETING}</p>
                  <p className="max-w-reading text-subhead text-text-secondary">{EMPTY_THREAD}</p>
                </div>
              )}
              {!hasMessages && conversationId === null && (
                <StartPanel
                  onStart={start}
                  middle={
                    starters.length > 0 ? (
                      <section>
                        <h2 className="sr-only">{STARTERS_HEADING}</h2>
                        <ul aria-label={STARTERS_HEADING} className="flex flex-col gap-2">
                          {starters.map((question) => (
                            <li key={question}>
                              {/* Only fills the box: nothing is sent until the student presses Send, as with "Ask in chat". */}
                              <button
                                type="button"
                                onClick={() => {
                                  setText(question)
                                  document.getElementById('question')?.focus()
                                }}
                                className="flex min-h-11 w-full items-center rounded-bubble bg-grouped px-4 py-3 text-left text-action transition-colors duration-(--duration-fast) ease-standard active:bg-fill active:duration-0"
                              >
                                {question}
                              </button>
                            </li>
                          ))}
                        </ul>
                      </section>
                    ) : null
                  }
                />
              )}
              {/* what the assistant is asking of the student comes after the questions to start with, so the first screen leads with asking (the look pass) */}
              {!hasMessages && <KeepCard items={suggested} />}
              <ul aria-label="Messages" className="transcript flex flex-col gap-4">
                {shownMessages.map((message, index) => (
                  <Message
                    key={message.messageId}
                    messageId={message.messageId}
                    sender={message.sender}
                    content={message.content}
                    retrievedFrom={message.retrievedFrom}
                    citations={message.citations}
                    webSources={message.webSources}
                    rateable={message.rateable}
                    cards={message.cards}
                    afterActions={message.afterActions}
                    helpful={message.helpful}
                    conversationId={conversationId}
                    // Next steps belong to the latest answer only: under an older one they would point at a moment that has passed.
                    actions={index === shownMessages.length - 1 && !showingPending ? message.actions : undefined}
                    version={message.version}
                    versions={message.versions}
                    previousVersionId={message.previousVersionId}
                    nextVersionId={message.nextVersionId}
                    stopped={message.stopped}
                    regenerable={message.regenerable}
                    // Regenerate sits under the latest answer only (E3 plan §5.17)
                    showRegenerate={index === shownMessages.length - 1 && !showingPending}
                    onEdit={edit}
                    onSwitch={switchTo}
                    onRegenerate={regenerate}
                    onChoose={choose}
                    onConfirm={confirmChange}
                    onSay={say}
                    onStart={start}
                    moreDisabled={pending !== null}
                  />
                ))}
                {drawn !== null && drawn.showQuestion && <Message sender="STUDENT" content={drawn.question} pending />}
                {drawn !== null && (
                  // The answer as it is written, in its final style; the stored message takes its place at the end (T-06).
                  <Message
                    sender="ASSISTANT"
                    content={drawn.text}
                    step={drawn.step}
                    recovering={drawn.recovering}
                    expectSources={drawn.step === 'searching' || drawn.step === 'searching-web' || drawn.text.includes('[')}
                    pending
                  />
                )}
                {!showingPending && failedTurn !== null && (
                  <FailedTurn
                    question={failedTurn.more || failedTurn.regenerateOf != null ? null : failedTurn.question}
                    message={failedTurn.message}
                    onRetry={retry}
                    disabled={pending !== null}
                  />
                )}
              </ul>
              <div ref={bottom} />
              <p role="status" className="sr-only">
                {announce}
              </p>
            </>
          )}
        </div>

        {view !== 'notfound' && (
          <Composer
            ref={bar}
            label="Your question"
            value={text}
            onChange={setText}
            onSend={submit}
            maxLength={MAX_QUESTION_LENGTH}
            placeholder={hasMessages ? PLACEHOLDER_FOLLOW_UP : PLACEHOLDER_FIRST}
            answering={showingPending}
            stopping={showingPending && pending.stopping}
            onStop={stop}
            sendBlocked={sendBlocked}
            status={
              <>
                <div aria-live="polite">
                  <ErrorMessage>{alert}</ErrorMessage>
                </div>
                {pending !== null && !showingPending && <p className="text-text-secondary">{OTHER_CONVERSATION}</p>}
              </>
            }
            floating={
              view === 'ready' &&
              !atBottom &&
              hasMessages && (
                <button
                  type="button"
                  onClick={() => {
                    following.current = true
                    toEnd()
                  }}
                  className="absolute bottom-full left-1/2 z-40 mb-4 inline-flex min-h-11 -translate-x-1/2 items-center gap-2 rounded-full bg-page px-4 text-subhead font-semibold text-action shadow-float active:bg-fill"
                >
                  <ArrowDown aria-hidden="true" strokeWidth={1.75} className="size-[1.25em]" />
                  {JUMP_TO_LATEST}
                </button>
              )
            }
          />
        )}
      </section>

      {managing?.kind === 'rename' && (
        <Sheet
          title={RENAME_TITLE}
          onClose={() => setManaging(null)}
          initialFocus={() => document.getElementById('conversation-name')}
          footer={
            <div className="flex flex-col-reverse gap-2 lg:flex-row lg:justify-end">
              <Button onClick={() => setManaging(null)} className="w-full lg:w-auto">
                {CANCEL}
              </Button>
              <Button kind="primary" type="submit" form="conversation-name-form" className="w-full lg:w-auto">
                {SAVE_NAME}
              </Button>
            </div>
          }
        >
          <form id="conversation-name-form" onSubmit={saveName} className="flex flex-col gap-1">
            <label htmlFor="conversation-name" className="font-semibold">
              {CONVERSATION_NAME}
            </label>
            <input
              id="conversation-name"
              value={name}
              maxLength={60}
              onChange={(event) => setName(event.target.value)}
              className={inputClass}
            />
            <div aria-live="polite">
              <ErrorMessage>{renameError}</ErrorMessage>
            </div>
          </form>
        </Sheet>
      )}
      {managing?.kind === 'delete' && (
        <ConfirmSheet
          title={DELETE_TITLE}
          confirm={DELETE_CONVERSATION}
          onConfirm={confirmDelete}
          onClose={() => setManaging(null)}
          returnFocus={afterRowGone}
          returnFirst
        >
          <p>{DELETE_CONFIRM}</p>
        </ConfirmSheet>
      )}
    </div>
  )
}
