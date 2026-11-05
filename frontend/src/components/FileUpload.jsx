import { forwardRef, useRef, useState } from 'react'
import { FileText, X } from 'lucide-react'

import { Button, IconButton } from './controls.jsx'

/** The upload control's words (they go to the wording layer's table with the rest). */
export const UPLOAD = {
  choose: 'Choose file',
  replace: 'Choose another file',
  remove: (name) => `Remove ${name}`,
  drop: 'or drop it here',
}

/** "1.2 MB", "340 KB": the size a student reads beside a file's name. */
export function fileSize(bytes) {
  return bytes >= 1024 * 1024 ? `${(bytes / (1024 * 1024)).toFixed(1)} MB` : `${Math.max(1, Math.round(bytes / 1024))} KB`
}

/**
 * The one upload control (T-14, C-10, IX-22; design-system.md §17): a real 44 px button that opens the device's file picker (never a
 * styled span over a hidden input), with the chosen file's name and size beside it and a 44 px Remove; from 1024 px a file can also be
 * dropped on it. The input itself is hidden and out of the Tab order: the button is the control, and it takes the field's id, so a
 * label, `useMissing` and focus reach it, and its `aria-invalid` and `aria-describedby`; its name is the label's words and its own
 * ("Your CV, Choose a file"), and the chosen file's name and size describe it.
 *
 * Two uses, one look:
 * - a file to send later (CV coaching's CV): `file` is the chosen one, `onChange(file)` chooses it, Remove gives `onChange(null)`;
 * - a file acted on at once (a job description to keep, a CV to divide): `onChange(file)` starts the work and `busy` holds the button,
 *   naming the file being read, until it ends; there is no Remove, because nothing waits.
 */
export const FileUpload = forwardRef(function FileUpload(
  { id, labelId, accept, file = null, onChange, busy = false, busyLabel = null, disabled = false, chooseLabel = UPLOAD.choose, ...field },
  ref,
) {
  const input = useRef(null)
  const [dragging, setDragging] = useState(false)
  const [reading, setReading] = useState(null)
  const statusId = `${id}-file`

  function take(chosen) {
    if (!chosen) {
      return
    }
    setReading(chosen)
    onChange(chosen)
  }

  const shown = file ?? (busy ? reading : null)

  return (
    <div
      onDragOver={(event) => {
        if (!disabled && !busy) {
          event.preventDefault()
          setDragging(true)
        }
      }}
      onDragLeave={() => setDragging(false)}
      onDrop={(event) => {
        event.preventDefault()
        setDragging(false)
        if (!disabled && !busy) {
          take(event.dataTransfer?.files?.[0])
        }
      }}
      className={
        'flex flex-wrap items-center gap-x-4 gap-y-2 rounded-control transition-colors duration-(--duration-fast) ease-standard ' +
        (dragging ? 'bg-fill' : '')
      }
    >
      <input
        ref={input}
        id={`${id}-input`}
        type="file"
        accept={accept}
        tabIndex={-1}
        aria-hidden="true"
        hidden
        onChange={(event) => {
          const chosen = event.target.files?.[0] ?? null
          // the same file can be chosen again after a Remove or a refusal
          event.target.value = ''
          take(chosen)
        }}
      />
      <Button
        ref={ref}
        id={id}
        busy={busy}
        disabled={disabled}
        aria-labelledby={labelId ? `${labelId} ${id}-words` : undefined}
        {...field}
        aria-describedby={[shown ? statusId : null, field['aria-describedby']].filter(Boolean).join(' ') || undefined}
        onClick={() => input.current?.click()}
      >
        {!busy && <FileText aria-hidden="true" strokeWidth={1.75} className="size-[1.25em]" />}
        <span id={`${id}-words`}>{busy && busyLabel ? busyLabel : file ? UPLOAD.replace : chooseLabel}</span>
      </Button>
      {shown && (
        <span className="flex min-w-0 items-center gap-1">
          <span id={statusId} className="min-w-0 wrap-anywhere text-text-secondary">
            {`${shown.name} · ${fileSize(shown.size)}`}
          </span>
          {file && !busy && <IconButton label={UPLOAD.remove(file.name)} icon={X} disabled={disabled} onClick={() => onChange(null)} />}
        </span>
      )}
      {!shown && (
        <span aria-hidden="true" className="hidden text-text-secondary lg:inline">
          {UPLOAD.drop}
        </span>
      )}
    </div>
  )
})
