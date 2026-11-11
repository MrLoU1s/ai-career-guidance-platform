import { useEffect, useState } from 'react'
import { Check, RotateCcw } from 'lucide-react'

import { OPTIONS, useAppearance } from '../appearance.js'
import { LogoMark } from './LogoMark.jsx'
import { Switch } from './controls.jsx'
import { SegmentedControl } from './SegmentedControl.jsx'

// The words of this screen (the wording table, design-system.md §9; derived copy, Decision 52(a)).
export const APPEARANCE_NOTE = 'These are kept on this device, and nothing is sent anywhere. They apply as soon as you choose.'
export const LOOK_LABEL = 'Look'
export const ACCENT_LABEL = 'Accent'
export const ACCENT_NOTE = 'Buttons, links, your tab and the logo use this colour.'
export const MODE_LABEL = 'Light or dark'
export const MODE_NOTE = 'Automatic follows the light or dark setting of your device.'
export const TEXT_LABEL = 'Text size in conversations'
export const FONT_LABEL = 'Typeface'
export const DENSITY_LABEL = 'Density'
export const DENSITY_NOTE = 'Compact fits more on screen; targets stay at least 44 px.'
export const CHAT_LABEL = 'Chat style'
export const AVATAR_LABEL = 'Show the assistant’s avatar'
export const AVATAR_NOTE = 'Off is quieter for long answers.'
export const MOTION_LABEL = 'Motion'
export const MOTION_NOTE = 'Reducing motion stops the screens sliding and fading. Automatic follows your device’s setting.'
export const PREVIEW_LABEL = 'Preview'
export const PREVIEW_QUESTION = 'How should I write a CV for my first internship?'
export const PREVIEW_ANSWER = 'Start from the advert. Write the CV to match the job, then show each skill with evidence.'
export const RESET = 'Reset to the defaults'

/** The accent a look has when none is chosen: green on Warm, blue on the others. */
const OWN_ACCENT = { warm: 'forest', plain: 'ocean', cool: 'ocean', contrast: 'ocean' }
const FACE_CLASS = { standard: '', inter: 'face-inter', nunito: 'face-nunito', lora: 'face-lora', clear: 'face-clear' }
const TEXT_STEPS = { small: 12, default: 15, large: 18, largest: 21 }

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

function Label({ children }) {
  return <h2 className="px-1 text-subhead font-semibold text-text-secondary">{children}</h2>
}

/**
 * Settings > Appearance (the redesign, phase 5; design-system.md §24; Decisions 128 and 132): a live preview, then the look (surfaces), the
 * accent (what can be pressed), light or dark, the size of text in conversations, the typeface, the density, the chat's style and avatar,
 * motion, and a way back to the defaults. Look and accent are chosen apart, so ten choices give twenty-four combinations. Nothing is saved by
 * a button: each choice applies and is kept on this device at once. The faces are self-hosted and fetched only when chosen.
 */
export function AppearanceSettings() {
  const { settings, set, reset } = useAppearance()
  const deviceDark = useDeviceDark()
  const dark = settings.mode === 'auto' ? deviceDark : settings.mode === 'dark'
  const tone = dark ? 'dark' : 'light'
  const accent = settings.accent === 'auto' ? OWN_ACCENT[settings.palette] : settings.accent
  const typeface = settings.fontUi

  return (
    <div className="flex max-w-content flex-col gap-6">
      <p className="px-1 text-subhead text-text-secondary">{APPEARANCE_NOTE}</p>

      <section aria-label={PREVIEW_LABEL} className="transcript flex flex-col gap-3 rounded-card border border-separator bg-page p-4">
        <p className="flex items-center gap-2 text-footnote text-text-secondary">
          <LogoMark size={18} />
          {PREVIEW_LABEL}
        </p>
        <p data-bubble="user" className="max-w-[85%] self-end rounded-bubble rounded-br-control bg-fill px-4 py-3 text-body">
          {PREVIEW_QUESTION}
        </p>
        <div className="flex items-start gap-3">
          <span data-avatar aria-hidden="true" className="mt-1 inline-flex size-8 shrink-0 items-center justify-center rounded-full bg-action text-on-action">
            <LogoMark size={20} tile={false} />
          </span>
          <div className="flex min-w-0 flex-col gap-2">
            <p data-bubble="assistant" className="rounded-bubble rounded-bl-control bg-grouped px-4 py-3 font-response text-reading">
              {PREVIEW_ANSWER}
            </p>
            <span className="inline-flex min-h-11 w-fit items-center rounded-full bg-grouped px-4 text-subhead text-action">Coach my CV</span>
          </div>
        </div>
      </section>

      <section className="flex flex-col gap-2">
        <Label>{LOOK_LABEL}</Label>
        {/* the looks as swatch cards (Sprint 8E.5): the four colours of each in a strip on top, its name and what it is under, and the chosen
            one told by a tick and a heavier edge, never by colour alone */}
        <div role="radiogroup" aria-label={LOOK_LABEL} className="grid grid-cols-2 gap-3">
          {OPTIONS.palette.map((option) => {
            const on = settings.palette === option.value
            return (
              <button
                key={option.value}
                type="button"
                role="radio"
                aria-checked={on}
                onClick={() => set({ palette: option.value })}
                className={
                  'flex min-h-11 flex-col overflow-hidden rounded-card bg-grouped text-left transition-colors duration-(--duration-fast) ease-standard active:bg-fill ' +
                  (on ? 'border-2 border-action' : 'border-2 border-transparent')
                }
              >
                <span aria-hidden="true" className="flex h-10 w-full">
                  {[0, 1, 2, 3].map((index) => (
                    <i key={index} className={`block grow sw-${option.value}-${tone}-${index}`} />
                  ))}
                </span>
                <span className="flex items-start gap-2 p-3">
                  <span className="flex min-w-0 grow flex-col">
                    <span className="font-semibold">{option.label}</span>
                    <span className="text-subhead text-text-secondary">{option.note}</span>
                  </span>
                  {on && <Check aria-hidden="true" strokeWidth={2.25} className="mt-1 size-5 shrink-0 text-action" />}
                </span>
              </button>
            )
          })}
        </div>
      </section>

      <section className="flex flex-col gap-2">
        <Label>
          {ACCENT_LABEL} · {OPTIONS.accent.find((option) => option.value === accent)?.label}
        </Label>
        <div role="radiogroup" aria-label={ACCENT_LABEL} className="flex flex-wrap gap-3 px-1">
          {OPTIONS.accent.map((option) => {
            const on = accent === option.value
            return (
              <button
                key={option.value}
                type="button"
                role="radio"
                aria-checked={on}
                aria-label={option.label}
                onClick={() => set({ accent: option.value })}
                className={`inline-flex size-11 items-center justify-center rounded-full dot-${option.value}-${tone} ${on ? 'ring-2 ring-text ring-offset-2 ring-offset-page' : ''}`}
              >
                {on && <Check aria-hidden="true" strokeWidth={2.25} className="size-5" />}
              </button>
            )
          })}
        </div>
        <p className="px-1 text-footnote text-text-secondary">{ACCENT_NOTE}</p>
      </section>

      <section className="flex flex-col gap-2">
        <Label>{MODE_LABEL}</Label>
        <SegmentedControl label={MODE_LABEL} options={OPTIONS.mode} value={settings.mode} onChange={(mode) => set({ mode })} />
        <p className="px-1 text-footnote text-text-secondary">{MODE_NOTE}</p>
      </section>

      <section className="flex flex-col gap-2">
        <Label>{TEXT_LABEL}</Label>
        <div role="radiogroup" aria-label={TEXT_LABEL} className="flex gap-1 rounded-control bg-grouped p-1">
          {OPTIONS.text.map((option) => (
            <button
              key={option.value}
              type="button"
              role="radio"
              aria-checked={settings.text === option.value}
              aria-label={option.label}
              onClick={() => set({ text: option.value })}
              className={`flex min-h-14 grow flex-col items-center justify-end gap-1 rounded-control px-1 py-1 ${settings.text === option.value ? 'bg-page font-semibold text-text' : 'text-text-secondary'}`}
            >
              <span aria-hidden="true" style={{ fontSize: TEXT_STEPS[option.value], lineHeight: 1 }}>
                A
              </span>
              <span aria-hidden="true" className="text-footnote">
                {option.label}
              </span>
            </button>
          ))}
        </div>
      </section>

      <section className="flex flex-col gap-2">
        <Label>{FONT_LABEL}</Label>
        <div role="radiogroup" aria-label={FONT_LABEL} className="flex flex-col overflow-hidden rounded-card bg-grouped [&>button+button]:border-t [&>button+button]:border-separator">
          {OPTIONS.font.map((option) => (
            <button
              key={option.value}
              type="button"
              role="radio"
              aria-checked={typeface === option.value}
              onClick={() => set({ fontUi: option.value, fontResponse: option.value })}
              className={`flex min-h-14 items-center gap-3 px-4 py-2 text-left active:bg-fill ${FACE_CLASS[option.value]}`}
            >
              <span className="flex min-w-0 grow flex-col">
                <span className="font-semibold">{option.label}</span>
                <span className="text-subhead text-text-secondary">{option.note}</span>
              </span>
              <span className="w-6 shrink-0 text-action">{typeface === option.value && <Check aria-hidden="true" strokeWidth={2} className="size-5" />}</span>
            </button>
          ))}
        </div>
      </section>

      <section className="flex flex-col gap-2">
        <Label>{DENSITY_LABEL}</Label>
        <SegmentedControl label={DENSITY_LABEL} options={OPTIONS.density} value={settings.density} onChange={(density) => set({ density })} />
        <p className="px-1 text-footnote text-text-secondary">{DENSITY_NOTE}</p>
      </section>

      <section className="flex flex-col gap-2">
        <Label>{CHAT_LABEL}</Label>
        <SegmentedControl label={CHAT_LABEL} options={OPTIONS.chat} value={settings.chat} onChange={(chat) => set({ chat })} />
        <div className="rounded-card bg-grouped px-4">
          <Switch checked={settings.avatar === 'on'} onChange={(on) => set({ avatar: on ? 'on' : 'off' })} className="min-h-14 w-full">
            <span className="block">{AVATAR_LABEL}</span>
            <span className="block text-subhead text-text-secondary">{AVATAR_NOTE}</span>
          </Switch>
        </div>
      </section>

      <section className="flex flex-col gap-2">
        <Label>{MOTION_LABEL}</Label>
        <SegmentedControl label={MOTION_LABEL} options={OPTIONS.motion} value={settings.motion} onChange={(motion) => set({ motion })} />
        <p className="px-1 text-footnote text-text-secondary">{MOTION_NOTE}</p>
      </section>

      <button
        type="button"
        onClick={reset}
        className="inline-flex min-h-11 items-center justify-center gap-2 rounded-control bg-grouped px-4 font-semibold text-action active:bg-fill"
      >
        <RotateCcw aria-hidden="true" strokeWidth={1.75} className="size-[1.25em]" />
        {RESET}
      </button>
    </div>
  )
}
