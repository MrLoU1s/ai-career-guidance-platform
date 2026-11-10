import { useId, useState } from 'react'
import { Camera, Trash2 } from 'lucide-react'

import { photoFromFile, setPhoto, usePhoto } from '../identity.js'
import { Sheet } from './Sheet.jsx'
import { ErrorMessage } from './ui.jsx'

/**
 * The sheet a tap on the photo opens (the redesign, phase 3): choose a picture from the device, or take the one that is set away. The
 * picture is made small and kept in this browser only; it is never uploaded and never sent to the language model, and the sheet says so.
 */
export function PhotoSheet({ onClose, returnFocus = null }) {
  const photo = usePhoto()
  const [problem, setProblem] = useState(null)
  const inputId = useId()

  async function choose(event) {
    const file = event.target.files?.[0]
    if (!file) {
      return
    }
    setProblem(null)
    try {
      const url = await photoFromFile(file)
      if (url === null) {
        setProblem('That picture is too large to keep. Choose a smaller one.')
        return
      }
      setPhoto(url)
      onClose()
    } catch (error) {
      setProblem(error.message)
    }
  }

  return (
    <Sheet title="Profile photo" onClose={onClose} returnFocus={returnFocus}>
      <div className="flex flex-col gap-2">
        <ErrorMessage>{problem}</ErrorMessage>
        <input id={inputId} type="file" accept="image/*" onChange={choose} className="sr-only" />
        <label
          htmlFor={inputId}
          className="flex min-h-14 cursor-pointer items-center gap-3 rounded-card px-2 py-2 has-[:focus-visible]:outline-2 has-[:focus-visible]:outline-action active:bg-fill"
        >
          <span aria-hidden="true" className="inline-flex size-8 items-center justify-center rounded-control bg-fill text-action">
            <Camera strokeWidth={1.75} className="size-[1.125rem]" />
          </span>
          <span className="flex flex-col">
            <span>Choose from your device</span>
            <span className="text-subhead text-text-secondary">Kept on this device only. It is never uploaded or sent anywhere.</span>
          </span>
        </label>
        {photo && (
          <button
            type="button"
            onClick={() => {
              setPhoto(null)
              onClose()
            }}
            className="flex min-h-14 items-center gap-3 rounded-card px-2 py-2 text-left active:bg-fill"
          >
            <span aria-hidden="true" className="inline-flex size-8 items-center justify-center rounded-control bg-clay-tint text-clay">
              <Trash2 strokeWidth={1.75} className="size-[1.125rem]" />
            </span>
            <span className="text-clay">Remove photo</span>
          </button>
        )}
      </div>
    </Sheet>
  )
}
