import { useState } from 'react'
import { Award, Box, Briefcase, ChevronDown, GraduationCap, HeartHandshake, Plus, X, Zap } from 'lucide-react'

import * as T from '../recordText.js'
import { PenIcon } from './AnimatedIcons.jsx'
import { IconButton } from './controls.jsx'

// The record as a dashboard of tiles (Decision 131; design-system.md §26): an index first, with a count for each kind of entry, and one kind
// open under the tiles at a time. Muiyuro chose it from four layouts ("D, the tiles") and each kind keeps the layout its content needs:
// short labels are chips, a title with one fact is a ledger, dated entries are a timeline, a named piece of work is a list with its status.
// Nothing here is a card inside a card (§2.3, rule 6): the open kind is one card, and what is in it is rows.

/** The order a CV reads, and each kind's icon: five shapes on one grid, so the icon and the words together say which is which. */
export const KIND_ICONS = {
  education: GraduationCap,
  work: Briefcase,
  project: Box,
  activity: HeartHandshake,
  certification: Award,
  skill: Zap,
}

/** How many points of an entry are shown before "Show n more", and how many certifications: the longest realistic entry sets them. */
export const NOTE_LIMIT = 2
export const CERT_LIMIT = 4

const datesOf = (entry) => [entry.start, entry.end].filter(Boolean).join(' – ')
const entriesWord = (n) => `${n} ${n === 1 ? 'entry' : 'entries'}`

/** The tiles: one for each kind, each with its count; pressing the open one closes it. */
export function RecordTiles({ groups, active, onChoose, controls }) {
  return (
    <div role="group" aria-label={T.TILES_LABEL} className="grid grid-cols-2 gap-3 sm:grid-cols-3">
      {groups.map(([kind, entries]) => {
        const Icon = KIND_ICONS[kind]
        const on = active === kind
        return (
          <button
            key={kind}
            type="button"
            aria-pressed={on}
            aria-controls={controls}
            onClick={() => onChoose(on ? null : kind)}
            className={
              'flex min-h-18 flex-col items-start gap-2 rounded-card p-3 text-left transition-colors duration-(--duration-fast) ease-standard active:duration-0 ' +
              (on ? 'bg-action text-on-action active:bg-action-pressed' : 'bg-grouped text-text active:bg-fill')
            }
          >
            <span aria-hidden="true" className="flex size-10 shrink-0 items-center justify-center rounded-control bg-page text-action">
              <Icon strokeWidth={1.75} className="size-[1.375em]" />
            </span>
            <span className="flex min-w-0 flex-col">
              <span className="text-headline wrap-anywhere">{T.KIND_LABELS[kind]}</span>
              <span className={`text-subhead tabular-nums ${on ? 'text-on-action' : 'text-text-secondary'}`}>{entriesWord(entries.length)}</span>
            </span>
          </button>
        )
      })}
    </div>
  )
}

/** "Show 2 more" and "Show fewer": a button that says how much is hidden (the longest entries do not push the page out). */
function More({ expanded, hidden, onClick }) {
  return (
    <button
      type="button"
      aria-expanded={expanded}
      onClick={onClick}
      className="flex min-h-11 items-center gap-1 rounded-control font-semibold text-action active:bg-fill"
    >
      {expanded ? T.SHOW_FEWER : T.showMore(hidden)}
      <ChevronDown
        aria-hidden="true"
        strokeWidth={2}
        className={`size-[1.125em] transition-transform duration-(--duration-fast) ease-standard ${expanded ? 'rotate-180' : ''}`}
      />
    </button>
  )
}

/** The points of an entry, the first two and then the rest on request. */
function Points({ entry, open, toggle }) {
  const lines = entry.lines ?? []
  if (lines.length === 0) {
    return null
  }
  const shown = open ? lines : lines.slice(0, NOTE_LIMIT)
  return (
    <div className="flex flex-col items-start">
      <ul className="flex flex-col gap-1 pl-4 text-subhead marker:text-text-secondary list-disc">
        {shown.map((line, index) => (
          <li key={index}>{line}</li>
        ))}
      </ul>
      {lines.length > NOTE_LIMIT && <More expanded={open} hidden={lines.length - NOTE_LIMIT} onClick={toggle} />}
    </div>
  )
}

/** The press that opens an entry's sheet: the whole row, with the pen at its end saying so. */
function EditRow({ entry, onEdit, children }) {
  return (
    <button
      type="button"
      aria-label={T.editEntry(entry.title)}
      onClick={() => onEdit(entry)}
      className="flex min-h-11 w-full items-start gap-2 rounded-control text-left active:bg-fill"
    >
      <span className="flex min-w-0 grow flex-col gap-1">{children}</span>
      <PenIcon aria-hidden="true" className="mt-1 size-[1.25em] shrink-0 text-text-secondary" />
    </button>
  )
}

function Skills({ entries, onEdit }) {
  return (
    <div className="flex flex-wrap gap-2">
      {entries.map((entry) => (
        <button
          key={entry.id}
          type="button"
          aria-label={T.editEntry(entry.title)}
          onClick={() => onEdit(entry)}
          className="inline-flex min-h-11 max-w-full items-center rounded-full bg-page px-4 wrap-anywhere active:bg-fill"
        >
          {entry.title}
        </button>
      ))}
    </div>
  )
}

function Timeline({ entries, onEdit, expanded, toggle }) {
  return (
    <ul className="flex flex-col">
      {entries.map((entry, index) => {
        const last = index === entries.length - 1
        const dates = datesOf(entry)
        return (
          <li key={entry.id} className={`relative pl-8 ${last ? '' : 'pb-6'}`}>
            <span aria-hidden="true" className="absolute top-2 left-1 size-4 rounded-full border-2 border-action bg-grouped" />
            {!last && <span aria-hidden="true" className="absolute top-8 bottom-0 left-3 w-0.5 bg-separator" />}
            <EditRow entry={entry} onEdit={onEdit}>
              {dates && <span className="text-footnote tabular-nums text-text-secondary">{dates}</span>}
              <span className="text-headline wrap-anywhere">{entry.title}</span>
              {entry.organisation && <span className="text-subhead text-text-secondary">{entry.organisation}</span>}
            </EditRow>
            <Points entry={entry} open={Boolean(expanded[entry.id])} toggle={() => toggle(entry.id)} />
          </li>
        )
      })}
    </ul>
  )
}

function Projects({ entries, onEdit, expanded, toggle }) {
  return (
    <ul className="flex flex-col">
      {entries.map((entry) => (
        <li key={entry.id} className="flex flex-col gap-1 border-t border-separator py-3 first:border-t-0 first:pt-0">
          <EditRow entry={entry} onEdit={onEdit}>
            <span className="flex flex-wrap items-center gap-2">
              <span className="text-headline wrap-anywhere">{entry.title}</span>
              <span className="rounded-full bg-page px-2 py-1 text-footnote text-action">{T.STATUS_LABELS[entry.status] ?? T.STATUS_LABELS.suggested}</span>
            </span>
            {entry.organisation && <span className="text-subhead text-text-secondary">{entry.organisation}</span>}
          </EditRow>
          <Points entry={entry} open={Boolean(expanded[entry.id])} toggle={() => toggle(entry.id)} />
        </li>
      ))}
    </ul>
  )
}

function Ledger({ entries, onEdit, all, toggleAll }) {
  const hasMore = entries.length > CERT_LIMIT
  const shown = hasMore && !all ? entries.slice(0, CERT_LIMIT) : entries
  return (
    <div className="flex flex-col items-start">
      <ul className="flex w-full flex-col">
        {shown.map((entry, index) => {
          const year = entry.end || entry.start || ''
          const before = index > 0 ? shown[index - 1].end || shown[index - 1].start || '' : null
          return (
            <li key={entry.id} className="border-t border-separator first:border-t-0">
              <button
                type="button"
                aria-label={T.editEntry(entry.title)}
                onClick={() => onEdit(entry)}
                className="flex min-h-16 w-full items-center gap-3 rounded-control py-2 text-left active:bg-fill"
              >
                <span className="w-12 shrink-0 text-subhead tabular-nums text-text-secondary">{year === before ? '' : year}</span>
                <span className="flex min-w-0 grow flex-col">
                  <span className="text-headline wrap-anywhere">{entry.title}</span>
                  {entry.organisation && <span className="text-subhead text-text-secondary">{entry.organisation}</span>}
                </span>
                <PenIcon aria-hidden="true" className="size-[1.25em] shrink-0 text-text-secondary" />
              </button>
            </li>
          )
        })}
      </ul>
      {hasMore && <More expanded={all} hidden={entries.length - CERT_LIMIT} onClick={toggleAll} />}
    </div>
  )
}

/**
 * The open kind (one at a time): its name and a close button, what the student has in it in the layout its content needs, and the one
 * way to add to it, which is the last row. Pressing an entry opens its sheet; nothing here deletes.
 */
export function RecordPanel({ id, kind, entries, onEdit, onAdd, onClose }) {
  const [expanded, setExpanded] = useState({})
  const [allCerts, setAllCerts] = useState(false)
  const toggle = (key) => setExpanded((current) => ({ ...current, [key]: !current[key] }))
  const title = T.KIND_LABELS[kind]

  return (
    <section id={id} aria-labelledby={`${id}-title`} className="flex flex-col gap-3 rounded-card bg-grouped p-4">
      <div className="flex items-center justify-between gap-3">
        <div className="min-w-0">
          <h3 id={`${id}-title`} className="text-title-3">
            {title}
          </h3>
          <p className="text-subhead text-text-secondary">{entries.length > 0 ? T.TAP_TO_EDIT : T.EMPTY_KIND}</p>
        </div>
        <IconButton label={T.closeKind(title)} icon={X} onClick={onClose} />
      </div>
      {entries.length === 0 && <p className="text-subhead">{T.emptyKind(kind)}</p>}
      {entries.length > 0 && kind === 'skill' && <Skills entries={entries} onEdit={onEdit} />}
      {entries.length > 0 && ['education', 'work', 'activity'].includes(kind) && (
        <Timeline entries={entries} onEdit={onEdit} expanded={expanded} toggle={toggle} />
      )}
      {entries.length > 0 && kind === 'project' && <Projects entries={entries} onEdit={onEdit} expanded={expanded} toggle={toggle} />}
      {entries.length > 0 && kind === 'certification' && (
        <Ledger entries={entries} onEdit={onEdit} all={allCerts} toggleAll={() => setAllCerts((current) => !current)} />
      )}
      <button
        type="button"
        onClick={() => onAdd(kind)}
        className="flex min-h-12 w-full items-center gap-2 border-t border-separator font-semibold text-action active:bg-fill"
      >
        <Plus aria-hidden="true" strokeWidth={2.2} className="size-[1.125em]" />
        {T.ADD_LABELS[kind]}
      </button>
    </section>
  )
}
