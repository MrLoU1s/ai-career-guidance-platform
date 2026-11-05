import { WifiOff } from 'lucide-react'

import { usePlatformDown } from '../platformStatus.js'
import { noteClass } from './ui.jsx'

export const PLATFORM_DOWN = 'The platform is not answering.'
export const PLATFORM_DOWN_HELP = 'What you have typed on this screen is still here. Try again in a moment.'

/**
 * One banner when several calls fail because nothing answered (T-32; design-system.md §20), in place of a red line in every list. It is a
 * note, not an error: the lists under it say only that they have not loaded, each with its own "Try again". It goes as soon as any call is
 * answered, or when the student moves to another screen, whose own calls decide afresh. Polite, so it is read out when it appears.
 */
export function PlatformBanner() {
  const down = usePlatformDown()
  if (!down) {
    return null
  }
  return (
    <div role="status" className={`${noteClass} flex items-start gap-3`}>
      <WifiOff aria-hidden="true" strokeWidth={1.75} className="mt-1 size-[1.25em] shrink-0 text-text-secondary" />
      <p className="flex min-w-0 flex-col">
        <span className="text-headline">{PLATFORM_DOWN}</span>
        <span className="text-text-secondary">{PLATFORM_DOWN_HELP}</span>
      </p>
    </div>
  )
}
