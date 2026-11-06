import { useEffect, useState } from 'react'
import { Palette } from 'lucide-react'

import { OPTIONS, useAppearance } from '../appearance.js'
import { ChoiceCards } from './ChoiceCards.jsx'
import { buttonClass } from './controls.jsx'
import { SegmentedControl } from './SegmentedControl.jsx'

// The words of this section (the wording table, design-system.md §9; derived copy, Decision 52(a)).
export const APPEARANCE_TITLE = 'Appearance'
export const APPEARANCE_NOTE = 'These are kept on this device, and nothing is sent anywhere. They apply as soon as you choose.'
export const COLOURS_LABEL = 'Colours'
export const MODE_LABEL = 'Light or dark'
export const TEXT_LABEL = 'Text size in conversations'
export const WIDTH_LABEL = 'Width of conversations'
export const WIDTH_NOTE = 'Wider screens only: on a phone a conversation uses the whole width.'
export const FONT_UI_LABEL = 'Interface font'
export const FONT_RESPONSE_LABEL = 'Font of answers'
export const MOTION_LABEL = 'Motion'
export const MODE_NOTE = 'Automatic follows the light or dark setting of your device.'
export const MOTION_NOTE = 'Reducing motion stops the screens sliding and fading. Automatic follows your device’s setting.'
export const PREVIEW_LABEL = 'Preview'
export const PREVIEW_QUESTION = 'Which courses lead to a career in data?'
export const PREVIEW_ANSWER = 'Statistics, computer science and mathematics are common routes. Your own interests and skills decide which fits you best.'
export const RESET = 'Reset to the defaults'

const FACE = { standard: '', readable: 'face-readable', clear: 'face-clear' }

/** Whether the device is in dark mode now (the choice "Automatic" follows it); a browser that cannot say is taken as light. */
function useDeviceDark() {
  const query = typeof window !== 'undefined' && window.matchMedia ? window.matchMedia('(prefers-color-scheme: dark)') : null
  const [dark, setDark] = useState(query?.matches ?? false)
  useEffect(() => {
    if (!query?.addEventListener) {
      return undefined
    }
    const change = (event) => setDark(event.matches)
    query.addEventListener('change', change)
    return () => query.removeEventListener('change', change)
  }, [query])
  return dark
}

/**
 * Settings > Appearance (design-system.md §24; Decision 128): the colours (two palettes, each shown in its own colours in the mode now in
 * force), light or dark (following the device unless chosen), the size and width of a conversation, the typeface of the interface and of
 * the answers, and motion; then a preview that is drawn with all of them, and a way back to the defaults. Nothing here is saved by a
 * button: each choice applies and is kept at once, like the Profile (Decision 119's autosave rule).
 */
export function AppearanceSettings() {
  const { settings, set, reset } = useAppearance()
  const deviceDark = useDeviceDark()
  const mode = settings.mode === 'auto' ? (deviceDark ? 'dark' : 'light') : settings.mode

  const palettes = OPTIONS.palette.map((option) => ({ ...option, look: { palette: option.value, mode } }))
  const fonts = OPTIONS.font.map((option) => ({ ...option, face: FACE[option.value] }))

  return (
    <section aria-labelledby="appearance-title" className="flex flex-col gap-6 rounded-card bg-grouped p-6">
      <div className="flex flex-col gap-1">
        <h2 id="appearance-title" className="flex items-center gap-3 text-title-2">
          <Palette aria-hidden="true" strokeWidth={1.75} className="size-[1em] shrink-0 text-action" />
          {APPEARANCE_TITLE}
        </h2>
        <p className="text-text-secondary">{APPEARANCE_NOTE}</p>
      </div>

      <ChoiceCards label={COLOURS_LABEL} options={palettes} value={settings.palette} onChange={(palette) => set({ palette })} columns={2} />
      <div className="flex flex-col gap-2">
        <SegmentedControl label={MODE_LABEL} options={OPTIONS.mode} value={settings.mode} onChange={(next) => set({ mode: next })} />
        <p className="text-subhead text-text-secondary">{MODE_NOTE}</p>
      </div>

      <div className="flex flex-col gap-2">
        <p className="text-subhead font-semibold text-text-secondary">{PREVIEW_LABEL}</p>
        <Preview />
      </div>

      <div className="flex flex-col gap-2">
        <p className="font-semibold">{TEXT_LABEL}</p>
        <SegmentedControl label={TEXT_LABEL} options={OPTIONS.text} value={settings.text} onChange={(text) => set({ text })} />
      </div>

      <div className="hidden flex-col gap-2 md:flex">
        <p className="font-semibold">{WIDTH_LABEL}</p>
        <SegmentedControl label={WIDTH_LABEL} options={OPTIONS.width} value={settings.width} onChange={(width) => set({ width })} />
        <p className="text-subhead text-text-secondary">{WIDTH_NOTE}</p>
      </div>

      <div className="flex flex-col gap-2">
        <p className="font-semibold">{FONT_UI_LABEL}</p>
        <ChoiceCards label={FONT_UI_LABEL} options={fonts} value={settings.fontUi} onChange={(fontUi) => set({ fontUi })} />
      </div>

      <div className="flex flex-col gap-2">
        <p className="font-semibold">{FONT_RESPONSE_LABEL}</p>
        <ChoiceCards label={FONT_RESPONSE_LABEL} options={fonts} value={settings.fontResponse} onChange={(fontResponse) => set({ fontResponse })} />
      </div>

      <div className="flex flex-col gap-2">
        <p className="font-semibold">{MOTION_LABEL}</p>
        <SegmentedControl label={MOTION_LABEL} options={OPTIONS.motion} value={settings.motion} onChange={(motion) => set({ motion })} />
        <p className="text-subhead text-text-secondary">{MOTION_NOTE}</p>
      </div>

      <div>
        <button type="button" onClick={reset} className={buttonClass('secondary')}>
          {RESET}
        </button>
      </div>
    </section>
  )
}

/**
 * What a conversation looks like with the choices above: a message of the student's and an answer, drawn with the same classes as the real
 * ones (components/Message.jsx), the size, the face of answers and the width following the settings, as they will in a conversation.
 */
function Preview() {
  return (
    <div className="transcript flex flex-col gap-3 rounded-card bg-page p-4">
      <div className="flex justify-end">
        <p className="max-w-[85%] rounded-bubble rounded-br-control bg-fill px-4 py-3 text-body">{PREVIEW_QUESTION}</p>
      </div>
      <div className="flex max-w-answer">
        <p className="rounded-bubble rounded-bl-control bg-grouped px-4 py-3 font-response text-reading">{PREVIEW_ANSWER}</p>
      </div>
    </div>
  )
}
