import { createContext, useContext, useEffect, useLayoutEffect } from 'react'
import { createPortal } from 'react-dom'

// What the student shell offers the screen inside it (design-system.md §19): the top bar's content, and the title of the page. The shell
// is StudentLayout; a screen reaches it through these two parts and never draws a bar of its own.

export const ShellContext = createContext({
  slot: null,
  claim: () => () => {},
  setTitle: () => {},
  setSubtitle: () => {},
  setProgress: () => {},
  setHistory: () => {},
  closeHistory: () => {},
})

/**
 * A tab's root screen hands the shell its history (Sprint 8E.2; components/History.jsx says what a `source` holds), and the shell draws it
 * as a drawer on a phone, opened from the bar's menu button, and in the sidebar from 1024 px. The source is `null` for a screen with none.
 * `keep` leaves the last source in place when the screen goes (the CV and Interview roots, whose rows are plain links: a screen pushed from
 * them still shows the tab's history in the sidebar); the shell drops it when the student moves to another tab, and a source that holds
 * the screen's own handlers (the Assistant's rename and delete) is dropped with the screen.
 */
export function useHistorySource(source, { keep = false } = {}) {
  const { setHistory } = useContext(ShellContext)
  useEffect(() => {
    setHistory(source)
  }, [source, setHistory])
  useEffect(() => () => (keep ? undefined : setHistory(null)), [keep, setHistory])
}

/** Closes the history's drawer (a deleted conversation closes it, so focus can go to the heading it leaves). */
export function useCloseHistory() {
  return useContext(ShellContext).closeHistory
}

/**
 * Puts a screen's own content in the shell's top bar in place of the default (the back arrow and the screen's name): the assistant's
 * history button, the conversation's title and its menu. The content stays the screen's, with its own state and handlers; it is only
 * drawn up in the bar. Without a shell (a test that draws the screen alone) it draws nothing.
 */
export function ShellBar({ children }) {
  const { slot, claim } = useContext(ShellContext)
  useLayoutEffect(() => claim(), [claim])
  return slot === null ? null : createPortal(children, slot)
}

/** Names the page more exactly than its route does (a conversation's own title); the route's title returns when the screen leaves. */
export function usePageTitle(title) {
  const { setTitle } = useContext(ShellContext)
  useEffect(() => {
    setTitle(title ?? null)
    return () => setTitle(null)
  }, [title, setTitle])
}

/**
 * What a pushed screen adds to the shell's header (the redesign's PageHeader): a one-line `subtitle` under its title, and, for a live task
 * (a practice in progress), a `progress` of { done, total } drawn as a ring with its count. Both clear when the screen leaves.
 */
export function usePageHeader({ subtitle = null, progress = null } = {}) {
  const { setSubtitle, setProgress } = useContext(ShellContext)
  const done = progress?.done
  const total = progress?.total
  useEffect(() => {
    setSubtitle(subtitle)
    return () => setSubtitle(null)
  }, [subtitle, setSubtitle])
  useEffect(() => {
    setProgress(total == null ? null : { done, total })
    return () => setProgress(null)
  }, [done, total, setProgress])
}

/** Icon actions for the header's right side (at most two), drawn up there by a portal; unlike ShellBar they leave the default title alone. */
export function HeaderActions({ children }) {
  const { slot } = useContext(ShellContext)
  return slot === null ? null : createPortal(children, slot)
}
