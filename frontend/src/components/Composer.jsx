import { forwardRef, useEffect, useLayoutEffect, useRef } from 'react'
import { ArrowUp, Square } from 'lucide-react'

import { SEND_WHEN_DONE, STOP, STOPPING, WRITE_FIRST } from '../chat/copy.js'
import { MissingNote, useMissing } from './missing.jsx'

/** How many lines the box grows to before it scrolls inside itself (T-07, P-08; design-system.md §18). */
export const COMPOSER_MAX_LINES = 6

/** Sets a text area's height to its text, up to `COMPOSER_MAX_LINES` lines; where the browser cannot measure (a test), it leaves it be. */
function grow(box) {
  if (!box) {
    return
  }
  box.style.height = 'auto'
  const style = getComputedStyle(box)
  const line = parseFloat(style.lineHeight)
  const padding = parseFloat(style.paddingTop) + parseFloat(style.paddingBottom)
  const full = box.scrollHeight
  if (!Number.isFinite(line) || !Number.isFinite(padding) || full === 0) {
    box.style.height = ''
    return
  }
  const most = line * COMPOSER_MAX_LINES + padding
  box.style.height = `${Math.min(full, most)}px`
  box.style.overflowY = full > most ? 'auto' : 'hidden'
}

/**
 * The composer (T-07, P-08, CV-03; design-system.md §18): the box a question is written in, pinned to the foot of the screen above the
 * tab bar on a phone (`--shell-bottom`, which already holds the bottom safe area) and above the bottom safe area on a laptop, a rounded box
 * (`radius-bubble`, with its edge, §23) on the page's own white, the thread passing behind the bar. One field that grows from one
 * line to six and then scrolls inside itself, with a round 44 px Send at its trailing corner that becomes Stop in the same place while this
 * conversation's answer is written. Typing is never blocked, only sending waits: while an answer is written, words typed meanwhile say
 * they can be sent when it is finished. Send stays enabled with nothing to send and, pressed, says so beside the field and keeps focus
 * there (T-03, §16); it is disabled only while a request is in flight (`sendBlocked`). Enter sends, Shift+Enter starts a new line, and a
 * key that is composing text is left alone (K-02).
 *
 * @param status what sits above the field in the bar (a failure to send, the note that another conversation is being answered)
 * @param floating what floats over the thread from the bar's top edge ("Jump to latest")
 * @param ref the bar, so the screen can keep the thread's end clear of it
 * @param leading a small control inside the box's own bar, beside Send (the practice's "Skip"); with it the box is stacked: the field above, the bar below
 * @param count words that show in that bar while something is typed (a character count), never when the field is empty
 * @param disabledWhenEmpty Send is dimmed and does nothing while nothing is written (a screen where a way round exists, such as Skip)
 * @param sendLabel the Send button's spoken name
 */
export const Composer = forwardRef(function Composer(
  { id = 'question', label, value, onChange, onSend, placeholder, maxLength, answering = false, stopping = false, onStop, sendBlocked = false, status = null, floating = null, sendLabel = 'Send', leading = null, count = null, disabledWhenEmpty = false },
  bar,
) {
  const box = useRef(null)
  const need = useMissing([{ field: id, missing: value.trim() === '', say: WRITE_FIRST }])

  useLayoutEffect(() => grow(box.current), [value])
  // The box is fitted when the text changes, when the window does and, through a ruler (one line of the box's own text, never seen), when
  // the text size does: a student who sets the size while the page is open sees the box follow it, not a line clipped until they type.
  const ruler = useRef(null)
  useEffect(() => {
    const regrow = () => grow(box.current)
    window.addEventListener('resize', regrow)
    const watch = typeof ResizeObserver === 'undefined' || !ruler.current ? null : new ResizeObserver(regrow)
    watch?.observe(ruler.current)
    return () => {
      window.removeEventListener('resize', regrow)
      watch?.disconnect()
    }
  }, [])

  function submit(event) {
    event?.preventDefault()
    if (answering || sendBlocked || need.check()) {
      return
    }
    onSend()
  }

  const stacked = leading !== null || count !== null
  const empty = value.trim() === ''
  const send = answering ? (
    <button
      type="button"
      onClick={onStop}
      disabled={stopping}
      aria-label={stopping ? STOPPING : STOP}
      title={stopping ? STOPPING : STOP}
      className="inline-flex size-11 shrink-0 items-center justify-center rounded-full bg-text text-on-action transition-colors duration-(--duration-fast) ease-standard active:bg-text-secondary active:duration-0 disabled:cursor-not-allowed disabled:opacity-40"
    >
      <Square aria-hidden="true" strokeWidth={1.75} fill="currentColor" className="size-[0.875em]" />
    </button>
  ) : (
    <button
      type="submit"
      disabled={sendBlocked || (disabledWhenEmpty && empty)}
      aria-label={sendLabel}
      title={sendLabel}
      className="inline-flex size-11 shrink-0 items-center justify-center rounded-full bg-action text-on-action transition-colors duration-(--duration-fast) ease-standard active:bg-action-pressed active:duration-0 disabled:cursor-not-allowed disabled:opacity-40"
    >
      <ArrowUp aria-hidden="true" strokeWidth={2} className="size-[1.25em]" />
    </button>
  )

  return (
    <div
      ref={bar}
      className="sticky bottom-(--shell-bottom) z-30 -mx-4 bg-page px-4 md:-mx-6 md:px-6 lg:mx-0 lg:px-0 lg:pb-[env(safe-area-inset-bottom)]"
    >
      {floating}
      <form onSubmit={submit} className="flex flex-col gap-2 pt-2 pb-3">
        {status}
        {answering && value.trim() !== '' && <p className="text-subhead text-text-secondary">{SEND_WHEN_DONE}</p>}
        <div
          className={
            `relative flex ${stacked ? 'flex-col rounded-card' : 'items-end gap-2 rounded-bubble pr-1 pl-4'} border border-edge bg-page transition-colors duration-(--duration-fast) ` +
            'ease-standard has-[textarea:focus-visible]:outline-2 has-[textarea:focus-visible]:outline-offset-2 ' +
            `has-[textarea:focus-visible]:outline-action has-[textarea[aria-invalid=true]]:border-danger ${stacked ? '' : 'py-1'}`
          }
        >
          <span ref={ruler} aria-hidden="true" className="invisible absolute -z-10 text-body">
            M
          </span>
          <label htmlFor={id} className="sr-only">
            {label}
          </label>
          <textarea
            ref={box}
            id={id}
            rows={1}
            maxLength={maxLength}
            value={value}
            placeholder={placeholder}
            onChange={(event) => onChange(event.target.value)}
            onKeyDown={(event) => {
              // Enter sends and Shift+Enter starts a new line; a key that is composing text is left alone (K-02).
              if (event.key === 'Enter' && !event.shiftKey && !event.nativeEvent.isComposing) {
                event.preventDefault()
                submit()
              }
            }}
            {...need.field(id)}
            className={`block min-h-11 min-w-0 grow resize-none overflow-y-hidden bg-transparent py-3 text-body text-text focus-visible:outline-none ${stacked ? 'w-full px-4' : ''}`}
          />
          {stacked ? (
            <div className="flex items-center gap-1 pr-1 pb-1 pl-1">
              {leading}
              <span className="ml-auto mr-2 text-footnote text-text-secondary tabular-nums">{value === '' ? null : count}</span>
              {send}
            </div>
          ) : (
            send
          )}
        </div>
        <MissingNote need={need} field={id} />
      </form>
    </div>
  )
})
