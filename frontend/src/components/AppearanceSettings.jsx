import { useEffect, useState } from 'react'
import { Check, RotateCcw } from 'lucide-react'

import { OPTIONS, glassForcedOff, useAppearance } from '../appearance.js'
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
// Decision 147 (design-system.md §30): the four additions of the beyond-the-catalogue groundwork
export const HEADINGS_LABEL = 'Headings'
export const HEADINGS_NOTE = 'The size of titles and headings on every screen. Text and the bars keep their size; the conversation has its own, above.'
export const FIELDS_LABEL = 'Colour by field'
export const FIELDS_NOTE = 'A dot and a tint, before and behind a career, show its field. Switched off, and in High contrast, they are grey.'
export const GLASS_LABEL = 'Glass on the bars'
export const GLASS_NOTE = 'The bars and the tab bar let the page show faintly through, and the tab bar floats.'
export const GLASS_FORCED = {
  contrast: 'Off now: High contrast keeps every bar solid.',
  transparency: 'Off now: your device is set to reduce transparency.',
  unsupported: 'Off now: this browser cannot blur what is behind a bar.',
}
export const PREVIEW_HEADING = 'A heading looks like this'
export const PREVIEW_SUBHEADING = 'And a smaller one like this'
export const FONT_LABEL = 'Typeface'
export const DENSITY_LABEL = 'Density'
export const DENSITY_NOTE = 'Compact fits more on screen; targets stay at least 44 px.'
export const CHAT_LABEL = 'Chat style'
export const PINNED_LABEL = 'Keep Back and Next in view'
export const PINNED_NOTE = 'On the interest check, the buttons stay above the tab bar while you scroll. Off puts them at the end of the page.'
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
/** The accents are drawn in two rows of six (Decision 147). */
const ACCENT_ROW = 6

/** Whether a media query holds now, following it as the device changes; a browser that cannot say is taken as no. */
function useMedia(text) {
  const query = typeof window !== 'undefined' && window.matchMedia ? window.matchMedia(text) : null
  const [matches, setMatches] = useState(query?.matches ?? false)
  useEffect(() => {
    if (!query?.addEventListener) {
      return undefined
    }
    const change = (event) => setMatches(event.matches)
    query.addEventListener('change', change)
    return () => query.removeEventListener('change', change)
  }, [query])
  return matches
}

/** A row of steps, each an A of its own size with its name beneath (Text size, and the headings' size): none rests on colour alone. */
function SizeSteps({ label, options, value, onChange }) {
  return (
    <div role="radiogroup" aria-label={label} className="flex gap-1 rounded-control bg-grouped p-1">
      {options.map((option) => (
        <button
          key={option.value}
          type="button"
          role="radio"
          aria-checked={value === option.value}
          aria-label={option.label}
          onClick={() => onChange(option.value)}
          className={`flex min-h-14 grow flex-col items-center justify-end gap-1 rounded-control px-1 py-1 ${value === option.value ? 'bg-page font-semibold text-text' : 'text-text-secondary'}`}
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
  )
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
  const deviceDark = useMedia('(prefers-color-scheme: dark)')
  // glass is forced off in High contrast, when the device asks for less transparency, and in a browser that cannot blur (Decision 147)
  useMedia('(prefers-reduced-transparency: reduce)')
  const glassOff = glassForcedOff(settings)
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
        {/* the headings, live: the Headings step moves these two and nothing else on the card */}
        <div className="flex flex-col">
          <p className="text-title-2">{PREVIEW_HEADING}</p>
          <p className="text-headline text-text-secondary">{PREVIEW_SUBHEADING}</p>
        </div>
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
        <div role="radiogroup" aria-label={ACCENT_LABEL} className="flex flex-col gap-3 px-1">
          {[OPTIONS.accent.slice(0, ACCENT_ROW), OPTIONS.accent.slice(ACCENT_ROW)].map((row) => (
            <div key={row[0].value} className="flex flex-wrap gap-3">
              {row.map((option) => {
                const on = accent === option.value
                return (
                  <button
                    key={option.value}
                    type="button"
                    role="radio"
                    aria-checked={on}
                    aria-label={option.label}
                    title={option.label}
                    onClick={() => set({ accent: option.value })}
                    className={`inline-flex size-11 items-center justify-center rounded-full dot-${option.value}-${tone} ${on ? 'ring-2 ring-text ring-offset-2 ring-offset-page' : ''}`}
                  >
                    {on && <Check aria-hidden="true" strokeWidth={2.25} className="size-5" />}
                  </button>
                )
              })}
            </div>
          ))}
        </div>
        <p className="px-1 text-footnote text-text-secondary">{ACCENT_NOTE}</p>
      </section>

      <section className="flex flex-col gap-2">
        <Label>{MODE_LABEL}</Label>
        <SegmentedControl label={MODE_LABEL} options={OPTIONS.mode} value={settings.mode} onChange={(mode) => set({ mode })} />
        <p className="px-1 text-footnote text-text-secondary">{MODE_NOTE}</p>
      </section>

      <section className="flex flex-col gap-2">
        <Label>{FIELDS_LABEL}</Label>
        <div className="rounded-card bg-grouped px-4">
          <Switch checked={settings.fields === 'on'} onChange={(on) => set({ fields: on ? 'on' : 'off' })} className="min-h-14 w-full">
            <span className="block">{FIELDS_LABEL}</span>
            <span className="block text-subhead text-text-secondary">{FIELDS_NOTE}</span>
          </Switch>
        </div>
      </section>

      <section className="flex flex-col gap-2">
        <Label>{GLASS_LABEL}</Label>
        <div className="rounded-card bg-grouped px-4">
          <Switch checked={settings.glass === 'on'} onChange={(on) => set({ glass: on ? 'on' : 'off' })} className="min-h-14 w-full">
            <span className="block">{GLASS_LABEL}</span>
            <span className="block text-subhead text-text-secondary">{GLASS_NOTE}</span>
          </Switch>
        </div>
        {glassOff && (
          <p role="status" className="px-1 text-footnote text-text-secondary">
            {GLASS_FORCED[glassOff]}
          </p>
        )}
      </section>

      <section className="flex flex-col gap-2">
        <Label>{PINNED_LABEL}</Label>
        <div className="rounded-card bg-grouped px-4">
          <Switch checked={settings.pinned === 'on'} onChange={(on) => set({ pinned: on ? 'on' : 'off' })} className="min-h-14 w-full">
            <span className="block">{PINNED_LABEL}</span>
            <span className="block text-subhead text-text-secondary">{PINNED_NOTE}</span>
          </Switch>
        </div>
      </section>

      <section className="flex flex-col gap-2">
        <Label>{TEXT_LABEL}</Label>
        <SizeSteps label={TEXT_LABEL} options={OPTIONS.text} value={settings.text} onChange={(text) => set({ text })} />
      </section>

      <section className="flex flex-col gap-2">
        <Label>{HEADINGS_LABEL}</Label>
        <SizeSteps label={HEADINGS_LABEL} options={OPTIONS.headings} value={settings.headings} onChange={(headings) => set({ headings })} />
        <p className="px-1 text-footnote text-text-secondary">{HEADINGS_NOTE}</p>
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
