import { useEffect, useId, useRef, useState } from 'react'
import { createPortal } from 'react-dom'
import { ChevronDown, ChevronRight, ChevronUp, FileText, Handshake, MessageCircle, Sparkle, X } from 'lucide-react'
import { Link } from 'react-router'

import { TRY_AGAIN } from '../../chat/copy.js'
import { careerPath } from '../../routes.js'
import {
  ACTIVITIES_LABEL,
  ASK_DIRECTION_LINE,
  ASK_IN_CHAT,
  ASK_LINE,
  BACK_TO_CAREERS,
  CLOSE,
  COACH_DIRECTION_LINE,
  COACH_LINE,
  COACH_MY_CV,
  DIRECTIONS_ENTER,
  DIRECTIONS_NEAREST,
  DIRECTION_MARKS_HELP,
  DIRECTION_MARKS_LABEL,
  DIRECTION_WHY_FOOTNOTE,
  ENTRY_ROUTES_LABEL,
  EXPLAIN_LOADING,
  INTERESTED,
  KNOWLEDGE_LABEL,
  MARKS_HELP,
  MARKS_LABEL,
  NEXT_STEPS,
  NOT_FOR_ME,
  NOT_SHOWN_LABEL,
  PRACTISE_AN_INTERVIEW,
  PRACTISE_DIRECTION_LINE,
  PRACTISE_LINE,
  SKILLS_LABEL,
  TAKE_HEADING,
  TOOLS_LABEL,
  WHY_FOOTNOTE,
  WHY_HEADING,
  chatQuestion,
  directionQuestion,
} from '../../recommendationsText.js'
import { Button, IconButton, Spinner, buttonClass } from '../controls.jsx'
import { useModal } from '../modal.js'
import { EmptyState, LoadFailed, Loading, SkeletonText } from '../states.jsx'
import { ErrorMessage, noteClass } from '../ui.jsx'
import { FieldLabel } from './CareerRows.jsx'

// A career's detail and a direction's (Decision 148; design-system.md §31), at their own addresses: a sheet over the rows below 1024 px and a
// panel beside them from 1024 px, the split view the sidebar makes room for. The same body in both: the record, then "Why this might suit
// you", then the three actions, then the student's marks last.

/**
 * The frame: `wide` picks the panel or the sheet. `eyebrow` says where the career came from, `title` is its name (blank while it loads),
 * `contentKey` changes when another career is shown in the same frame, so it opens at its top. `onClose` leaves the detail.
 */
export function DetailFrame({ wide, eyebrow, title, contentKey, onClose, children }) {
  return wide ? (
    <DetailPanel eyebrow={eyebrow} title={title} contentKey={contentKey} onClose={onClose}>
      {children}
    </DetailPanel>
  ) : (
    <DetailSheet eyebrow={eyebrow} title={title} contentKey={contentKey} onClose={onClose}>
      {children}
    </DetailSheet>
  )
}

function DetailHeader({ eyebrow, title, titleId, headingRef, onClose, glass = false }) {
  return (
    <header className={`flex items-start gap-3 border-b border-separator py-3 ${glass ? 'glass px-4' : ''}`}>
      <div className="flex min-w-0 grow flex-col gap-1">
        {eyebrow && <p className="label-caps text-text-secondary">{eyebrow}</p>}
        <h2 ref={headingRef} id={titleId} tabIndex={-1} className="editorial-heading text-title-2 wrap-anywhere focus:outline-none">
          {title}
        </h2>
      </div>
      <IconButton label={CLOSE} icon={X} onClick={onClose} />
    </header>
  )
}

/**
 * Below 1024 px: a sheet that rises over the rows to about nine tenths of the screen, its body scrolling inside (`sheets.md`), modal like
 * every sheet (`useModal`) but without an extra history entry, because its address is the entry Back leaves. The grabber is drawn only.
 */
function DetailSheet({ eyebrow, title, contentKey, onClose, children }) {
  const panel = useRef(null)
  const heading = useRef(null)
  const body = useRef(null)
  const titleId = useId()
  const onKeyDown = useModal({ panel, fallback: heading, onClose, entry: false })

  useEffect(() => {
    if (body.current) {
      body.current.scrollTop = 0
    }
  }, [contentKey])

  return createPortal(
    <div className="fixed inset-0 z-50 flex items-end justify-center" onKeyDown={onKeyDown}>
      <div
        aria-hidden="true"
        onClick={onClose}
        className="absolute inset-0 bg-scrim transition-opacity duration-(--duration-standard) ease-standard starting:opacity-0"
      />
      <section
        ref={panel}
        role="dialog"
        aria-modal="true"
        aria-labelledby={titleId}
        className={
          'relative flex max-h-[92dvh] min-h-[50dvh] w-full flex-col rounded-t-card bg-page pb-[env(safe-area-inset-bottom)] shadow-float ' +
          'transition-[translate,opacity] duration-(--duration-standard) ease-standard starting:translate-y-full'
        }
      >
        <span aria-hidden="true" className="mx-auto mt-2 block h-1 w-10 rounded-full bg-separator" />
        <DetailHeader eyebrow={eyebrow} title={title} titleId={titleId} headingRef={heading} onClose={onClose} glass />
        <div ref={body} className="overflow-y-auto overscroll-contain px-4 py-4">
          {children}
        </div>
      </section>
    </div>,
    document.body,
  )
}

/**
 * From 1024 px: a panel beside the rows, sticky under the bar and scrolling on its own. It is not modal: the rows stay in reach, and another
 * row replaces what it shows. Focus moves to its heading when it opens and when it shows another career.
 */
function DetailPanel({ eyebrow, title, contentKey, onClose, children }) {
  const heading = useRef(null)
  const panel = useRef(null)
  const titleId = useId()

  useEffect(() => {
    heading.current?.focus({ preventScroll: true })
    if (panel.current) {
      panel.current.scrollTop = 0
    }
  }, [contentKey])

  return (
    <section
      ref={panel}
      aria-labelledby={titleId}
      onKeyDown={(event) => event.key === 'Escape' && onClose()}
      className="career-panel flex flex-col rounded-card border border-separator bg-page px-4"
    >
      <DetailHeader eyebrow={eyebrow} title={title} titleId={titleId} headingRef={heading} onClose={onClose} />
      <div className="py-4">{children}</div>
    </section>
  )
}

/** The detail's own states: loading, a failed load with Try again, and nothing at this address with the way back to the list. */
export function DetailLoading({ what }) {
  return (
    <Loading what={what}>
      <SkeletonText lines={6} />
    </Loading>
  )
}

export function DetailFailed({ error, onRetry }) {
  return (
    <LoadFailed what="This career" onRetry={onRetry}>
      {error}
    </LoadFailed>
  )
}

export function DetailMissing({ children, onClose }) {
  return (
    <EmptyState action={<Button onClick={onClose}>{BACK_TO_CAREERS}</Button>}>
      <p>{children}</p>
    </EmptyState>
  )
}

/** Chips in a body drawn as text (§31): the items in one line, separated by " · ", still a list for assistive technology. */
function InlineList({ items, label }) {
  return (
    <ul role="list" aria-label={label} className="inline-list">
      {items.map((item) => (
        <li key={item}>{item}</li>
      ))}
    </ul>
  )
}

function Part({ label, children }) {
  return (
    <div className="flex flex-col gap-1">
      <h3 className="text-subhead font-semibold text-text-secondary">{label}</h3>
      {children}
    </div>
  )
}

/**
 * A catalogue career's detail: the field and the reasons line under the title, the record as today, the route notes, then "Why this might
 * suit you", the three actions and the marks. `explanation` is the page's kept state for this career ({ state, body, error }) and `onExplain`
 * asks for it; the page keeps it, so it is written once however often the detail is opened.
 */
export function CareerBody({ career, line, wide, explanation, onExplain, marking, mark, onMark, saving, markError }) {
  return (
    <div className="flex flex-col gap-6">
      <div className="flex flex-col gap-1">
        <p className="text-subhead text-text-secondary">
          <FieldLabel field={career.field} />
          {career.field && career.industry ? ' · ' : ''}
          {career.industry}
        </p>
        {line && <p className="text-subhead text-text-secondary">{line}</p>}
      </div>
      <p>{career.description}</p>
      {career.requiredSkills?.length > 0 && (
        <Part label={SKILLS_LABEL}>
          <InlineList items={career.requiredSkills} label={SKILLS_LABEL} />
        </Part>
      )}
      {career.knowledge?.length > 0 && (
        <Part label={KNOWLEDGE_LABEL}>
          <InlineList items={career.knowledge} label={KNOWLEDGE_LABEL} />
        </Part>
      )}
      {career.activities?.length > 0 && (
        <Part label={ACTIVITIES_LABEL}>
          <ul aria-label={ACTIVITIES_LABEL} className="list-disc pl-6">
            {career.activities.map((activity) => (
              <li key={activity}>{activity}</li>
            ))}
          </ul>
        </Part>
      )}
      {career.tools?.length > 0 && (
        <Part label={TOOLS_LABEL}>
          <InlineList items={career.tools} label={TOOLS_LABEL} />
        </Part>
      )}
      <Part label={ENTRY_ROUTES_LABEL}>
        <p>{career.entryRoutes}</p>
      </Part>
      {career.routeNotes?.map((note) => (
        <p key={note} className={noteClass}>
          {note}
        </p>
      ))}
      <WhyDisclosure explanation={explanation} onExplain={onExplain} />
      <Actions
        wide={wide}
        interview={{ careerId: career.careerId }}
        cv={{ careerId: career.careerId }}
        draft={chatQuestion(career.title)}
        lines={[PRACTISE_LINE, COACH_LINE, ASK_LINE]}
      />
      {marking && onMark && <Marks career={career} mark={mark} onMark={onMark} saving={saving} />}
      {markError && <ErrorMessage>{markError}</ErrorMessage>}
    </div>
  )
}

/**
 * A direction's detail (Decision 142, in the row's shape): its field and reasons line, the model's why in place of the disclosure, how
 * people enter, its nearest catalogue careers as links to their detail, and the same three actions. Practice and coaching receive the
 * direction's title in router state, and make it their target by its profile (Decision 149, `useDirectionTarget`).
 */
export function DirectionBody({ direction, line, wide, nearestState, marking, mark, onMark, saving, markError }) {
  return (
    <div className="flex flex-col gap-6">
      <div className="flex flex-col gap-1">
        <FieldLabel field={direction.field} />
        {line && <p className="text-subhead text-text-secondary">{line}</p>}
      </div>
      <div className="flex flex-col gap-2 rounded-card border border-separator px-4 py-3">
        <p className="flex items-center gap-2 text-subhead font-semibold">
          <Sparkle aria-hidden="true" strokeWidth={1.75} className="size-[1.25em] shrink-0 text-action" />
          {WHY_HEADING}
        </p>
        <p>{direction.why}</p>
        <p className="text-footnote text-text-secondary">{DIRECTION_WHY_FOOTNOTE}</p>
      </div>
      {direction.howPeopleEnter && (
        <Part label={DIRECTIONS_ENTER}>
          <p>{direction.howPeopleEnter}</p>
        </Part>
      )}
      {direction.nearest?.length > 0 && (
        <Part label={DIRECTIONS_NEAREST}>
          <ul aria-label={DIRECTIONS_NEAREST} className="flex flex-col">
            {direction.nearest.map((career) => (
              <li key={career.careerId}>
                <Link
                  to={careerPath(career.careerId)}
                  state={nearestState}
                  className="inline-flex min-h-11 items-center gap-1 font-semibold text-action underline-offset-4 hover:underline"
                >
                  {career.title}
                  <ChevronRight aria-hidden="true" strokeWidth={1.75} className="size-[1em] shrink-0" />
                </Link>
              </li>
            ))}
          </ul>
        </Part>
      )}
      <Actions
        wide={wide}
        interview={{ direction: direction.title }}
        cv={{ direction: direction.title }}
        draft={directionQuestion(direction.title)}
        lines={[PRACTISE_DIRECTION_LINE, COACH_DIRECTION_LINE, ASK_DIRECTION_LINE]}
      />
      {/* Decision 150: the two marks, kept by the direction's title; only while the student's memory is on */}
      {marking && onMark && (
        <Marks
          career={direction}
          mark={mark}
          onMark={onMark}
          saving={saving}
          label={DIRECTION_MARKS_LABEL}
          help={DIRECTION_MARKS_HELP}
        />
      )}
      {markError && <ErrorMessage>{markError}</ErrorMessage>}
    </div>
  )
}

/**
 * "Why this might suit you" as the view's one disclosure (`disclosure-controls.md`), marked with a sparkle because the model writes it
 * (the one sparkle the design system allows, Decision 148). The first opening asks for the two parts; they are kept, so closing and opening
 * again asks for nothing. Its footnote says what is written for the student and what is checked data.
 */
function WhyDisclosure({ explanation, onExplain }) {
  const [open, setOpen] = useState(false)
  const regionId = useId()
  const Chevron = open ? ChevronUp : ChevronDown

  function toggle() {
    const next = !open
    setOpen(next)
    if (next && explanation.state === 'closed') {
      onExplain()
    }
  }

  return (
    <div className="flex flex-col rounded-card border border-separator">
      <button
        type="button"
        aria-expanded={open}
        aria-controls={regionId}
        onClick={toggle}
        className="flex min-h-12 w-full items-center gap-3 rounded-card px-4 py-3 text-left font-semibold transition-colors duration-(--duration-fast) ease-standard hover:bg-grouped active:bg-fill active:duration-0"
      >
        <Sparkle aria-hidden="true" strokeWidth={1.75} className="size-[1.25em] shrink-0 text-action" />
        <span className="grow">{WHY_HEADING}</span>
        <Chevron aria-hidden="true" strokeWidth={1.75} className="size-[1.25em] shrink-0 text-text-secondary" />
      </button>
      {open && (
        <div id={regionId} role="region" aria-label={WHY_HEADING} className="flex flex-col gap-3 px-4 pb-4">
          {explanation.state === 'loading' && (
            <p role="status" className="flex items-center gap-2 text-text-secondary">
              <Spinner />
              {EXPLAIN_LOADING}
            </p>
          )}
          {explanation.state === 'failed' && (
            <>
              <ErrorMessage>{explanation.error}</ErrorMessage>
              <Button className="self-start" onClick={onExplain}>
                {TRY_AGAIN}
              </Button>
            </>
          )}
          {explanation.state === 'ready' && explanation.body && (
            <>
              <p>{explanation.body.why}</p>
              <h3 className="text-headline">{TAKE_HEADING}</h3>
              <p>{explanation.body.whatItTakes}</p>
              {explanation.body.skillsNotShown?.length > 0 && (
                <Part label={NOT_SHOWN_LABEL}>
                  <InlineList items={explanation.body.skillsNotShown} label={NOT_SHOWN_LABEL} />
                </Part>
              )}
              <p className="text-footnote text-text-secondary">{WHY_FOOTNOTE}</p>
            </>
          )}
        </div>
      )}
    </div>
  )
}

/**
 * The three actions, none of them the filled button (`buttons.md › Style`: no one of the three is the most likely): on a phone three equal
 * tiles, an icon over a short label; in the panel next-steps rows, each with one line saying what opens. Practice and coaching carry their
 * target in router state, never in the address; "Ask in chat" opens a new conversation holding an editable question, sent only on Send.
 */
function Actions({ wide, interview, cv, draft, lines }) {
  const items = [
    { to: '/interview', state: interview, icon: Handshake, label: PRACTISE_AN_INTERVIEW, line: lines[0] },
    { to: '/cv', state: cv, icon: FileText, label: COACH_MY_CV, line: lines[1] },
    { to: '/assistant', state: { draft }, icon: MessageCircle, label: ASK_IN_CHAT, line: lines[2] },
  ]
  if (wide) {
    return (
      <div className="flex flex-col gap-2">
        <h3 className="text-subhead font-semibold text-text-secondary">{NEXT_STEPS}</h3>
        <ul className="flex flex-col divide-y divide-separator rounded-card border border-separator">
          {items.map(({ to, state, icon: Icon, label, line }) => (
            <li key={label}>
              <Link
                to={to}
                state={state}
                className="flex min-h-14 items-center gap-3 px-3 py-2 transition-colors duration-(--duration-fast) ease-standard hover:bg-grouped active:bg-fill active:duration-0"
              >
                <span aria-hidden="true" className="flex size-8 shrink-0 items-center justify-center rounded-control bg-action-tint text-action">
                  <Icon strokeWidth={1.75} className="size-[1.125em]" />
                </span>
                <span className="flex min-w-0 grow flex-col">
                  <span className="text-subhead font-semibold">{label}</span>
                  <span className="text-footnote text-text-secondary">{line}</span>
                </span>
                <ChevronRight aria-hidden="true" strokeWidth={1.75} className="size-[1.25em] shrink-0 text-text-secondary" />
              </Link>
            </li>
          ))}
        </ul>
      </div>
    )
  }
  return (
    <ul aria-label={NEXT_STEPS} className="grid grid-cols-3 gap-2">
      {items.map(({ to, state, icon: Icon, label }) => (
        <li key={label} className="flex">
          <Link
            to={to}
            state={state}
            className="flex min-h-18 w-full flex-col items-center justify-center gap-2 rounded-card border border-separator px-2 py-3 text-center text-footnote font-semibold text-action transition-colors duration-(--duration-fast) ease-standard hover:bg-grouped active:bg-fill active:duration-0"
          >
            <Icon aria-hidden="true" strokeWidth={1.75} className="size-6 shrink-0" />
            {label}
          </Link>
        </li>
      ))}
    </ul>
  )
}

const markClass = buttonClass('secondary', 'aria-pressed:bg-fill')

/** Decision 94 option 5, last in the detail: "Interested" toggles; "Not for me" sets the career aside. Only while the student's memory is on. */
function Marks({ career, mark, onMark, saving, label = MARKS_LABEL, help = MARKS_HELP }) {
  return (
    <div className="flex flex-col gap-2 border-t border-separator pt-4">
      <p className="text-subhead font-semibold text-text-secondary">{label}</p>
      <div className="flex flex-wrap gap-4">
        <button type="button" aria-pressed={mark === 'interested'} className={markClass} disabled={saving}
          onClick={() => onMark(career, mark === 'interested' ? null : 'interested')}>
          {INTERESTED}
        </button>
        <button type="button" className={markClass} disabled={saving} onClick={() => onMark(career, 'not-for-me')}>
          {NOT_FOR_ME}
        </button>
      </div>
      <p className="text-subhead text-text-secondary">{help}</p>
    </div>
  )
}
