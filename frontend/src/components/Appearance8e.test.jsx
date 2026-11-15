import { render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { readFileSync } from 'node:fs'
import { afterEach, describe, expect, it } from 'vitest'

import { resetAppearance } from '../appearance.js'
import { AppearanceSettings } from './AppearanceSettings.jsx'

// Sprint 8E.5 (second-redesign-plan.md): Appearance with the looks as swatch cards, text size as steps, and High contrast strengthening what is read and pressed.

describe('Appearance (Sprint 8E.5)', () => {
  it('has the preview on top, and the looks as swatch cards with their four colours, a name and a tick on the chosen one', async () => {
    const user = userEvent.setup()
    render(<AppearanceSettings />)
    const preview = screen.getByRole('region', { name: 'Preview' })
    const looks = screen.getByRole('radiogroup', { name: 'Look' })
    // the preview is above the looks
    expect(preview.compareDocumentPosition(looks) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy()
    const cards = within(looks).getAllByRole('radio')
    expect(cards.map((card) => card.querySelector('.font-semibold').textContent)).toEqual(['Warm', 'Plain', 'Cool', 'High contrast'])
    for (const card of cards) {
      expect(card.querySelectorAll('i[class*="sw-"]')).toHaveLength(4)
    }
    // the chosen look is told by a tick and a heavier edge, not by colour alone
    const chosen = within(looks).getByRole('radio', { name: /Warm/ })
    expect(chosen).toBeChecked()
    expect(chosen.querySelector('svg.lucide-check')).not.toBeNull()
    expect(chosen.className).toMatch(/border-action/)
    expect(within(looks).getByRole('radio', { name: /Plain/ }).querySelector('svg.lucide-check')).toBeNull()
    await user.click(within(looks).getByRole('radio', { name: /High contrast/ }))
    expect(within(looks).getByRole('radio', { name: /High contrast/ })).toBeChecked()
    expect(document.documentElement.getAttribute('data-palette')).toBe('contrast')
  })

  it('offers text size as four steps, each an A of its own size with its name beneath', async () => {
    const user = userEvent.setup()
    render(<AppearanceSettings />)
    const steps = within(screen.getByRole('radiogroup', { name: 'Text size in conversations' })).getAllByRole('radio')
    expect(steps.map((step) => step.textContent)).toEqual(['ASmall', 'ADefault', 'ALarge', 'ALargest'])
    const sizes = steps.map((step) => Number.parseInt(step.querySelector('span').style.fontSize, 10))
    expect(sizes).toEqual([...sizes].sort((a, b) => a - b))
    const text = screen.getByRole('radiogroup', { name: 'Text size in conversations' })
    await user.click(within(text).getByRole('radio', { name: 'Large' }))
    expect(within(text).getByRole('radio', { name: 'Large' })).toBeChecked()
  })

  it('strengthens text, field edges and the current tab in High contrast, and keeps the bars to one hairline with no box', () => {
    const css = readFileSync(`${import.meta.dirname}/../index.css`, 'utf8')
    const palettes = readFileSync(`${import.meta.dirname}/../palettes.css`, 'utf8')
    // the lines that were thickened for what is pressed and read, and the bars that are not
    expect(css).toMatch(/data-palette='contrast'\] :is\(\.border, \.border-t, \.border-b, \.border-l, \.border-r\) \{ border-width: 2px; \}/)
    expect(css).toMatch(/data-palette='contrast'\] header\.sticky \{ border-bottom-width: 1px; \}/)
    expect(css).toMatch(/data-palette='contrast'\] nav\[aria-label='Main'\] \{ border-top-width: 1px; border-right-width: 1px; \}/)
    // the current tab's label is underlined
    expect(css).toMatch(/data-palette='contrast'\] \.tab-current \.tab-label/)
    // the edge of a field is the text's own colour in both High contrast looks, and the secondary text is darker or lighter than the others'
    for (const look of ["contrast-light", "contrast-dark"]) {
      const block = palettes.slice(palettes.indexOf(`/* @palette ${look} */`))
      const value = (name) => block.match(new RegExp(`--theme-${name}: (#[0-9a-f]{6})`))[1]
      expect(value('edge')).toBe(value('text'))
    }
  })
})

// Decision 147 (design-system.md §30): colour by field, glass on the bars, headings in four steps, and twelve accents.
describe('Appearance: field colour, glass, headings and twelve accents (Decision 147)', () => {
  const root = document.documentElement
  const real = window.matchMedia

  afterEach(() => {
    window.matchMedia = real
    resetAppearance()
  })

  it('draws twelve accents in two rows of six, 44 px circles each named, and sets the one pressed', async () => {
    const user = userEvent.setup()
    render(<AppearanceSettings />)
    const group = screen.getByRole('radiogroup', { name: 'Accent' })
    const circles = within(group).getAllByRole('radio')
    expect(circles.map((circle) => circle.getAttribute('aria-label'))).toEqual([
      'Forest', 'Ocean', 'Clay', 'Plum', 'Ochre', 'Lagoon', 'Indigo', 'Rose', 'Moss', 'Mulberry', 'Slate', 'Ink',
    ])
    const rows = [...group.children]
    expect(rows.map((row) => row.querySelectorAll('[role="radio"]').length)).toEqual([6, 6])
    for (const circle of circles) {
      expect(circle.className).toMatch(/\bsize-11\b/)
      expect(circle.className).toMatch(/dot-[a-z]+-light/)
    }
    await user.click(within(group).getByRole('radio', { name: 'Mulberry' }))
    expect(within(group).getByRole('radio', { name: 'Mulberry' })).toBeChecked()
    expect(root.getAttribute('data-accent')).toBe('mulberry')
    // the name is read out beside the heading, not left to the colour
    expect(screen.getByRole('heading', { name: 'Accent · Mulberry' })).toBeInTheDocument()
  })

  it('has "Colour by field" on by default, and the switch writes data-fields', async () => {
    const user = userEvent.setup()
    render(<AppearanceSettings />)
    const fields = screen.getByRole('switch', { name: /Colour by field/ })
    expect(fields).toBeChecked()
    await user.click(fields)
    expect(fields).not.toBeChecked()
    expect(root.getAttribute('data-fields')).toBe('off')
    await user.click(fields)
    expect(root.getAttribute('data-fields')).toBe('on')
  })

  it('has "Glass on the bars" on by default, and the switch writes data-glass', async () => {
    window.matchMedia = undefined
    const user = userEvent.setup()
    render(<AppearanceSettings />)
    const glass = screen.getByRole('switch', { name: /Glass on the bars/ })
    expect(glass).toBeChecked()
    expect(screen.queryByText(/^Off now/)).toBeNull()
    await user.click(glass)
    expect(root.getAttribute('data-glass')).toBe('off')
    await user.click(glass)
    expect(root.getAttribute('data-glass')).toBe('on')
  })

  it('has "Keep Back and Next in view" on by default, and the switch writes data-pinned (Decision 152)', async () => {
    const user = userEvent.setup()
    render(<AppearanceSettings />)
    const pinned = screen.getByRole('switch', { name: /Keep Back and Next in view/ })
    expect(pinned).toBeChecked()
    expect(screen.getByText(/the buttons stay above the tab bar while you scroll/)).toBeInTheDocument()
    await user.click(pinned)
    expect(root.getAttribute('data-pinned')).toBe('off')
    await user.click(pinned)
    expect(root.getAttribute('data-pinned')).toBe('on')
  })

  it('says glass is off, and writes it off, in High contrast, though the switch is on', async () => {
    window.matchMedia = undefined
    const user = userEvent.setup()
    render(<AppearanceSettings />)
    await user.click(within(screen.getByRole('radiogroup', { name: 'Look' })).getByRole('radio', { name: /High contrast/ }))
    expect(screen.getByRole('switch', { name: /Glass on the bars/ })).toBeChecked()
    expect(root.getAttribute('data-glass')).toBe('off')
    expect(screen.getByRole('status')).toHaveTextContent('Off now: High contrast keeps every bar solid.')
  })

  it('says glass is off, and writes it off, when the device reduces transparency', async () => {
    window.matchMedia = (query) => ({
      matches: query.includes('prefers-reduced-transparency'),
      addEventListener() {},
      removeEventListener() {},
    })
    const user = userEvent.setup()
    render(<AppearanceSettings />)
    expect(screen.getByRole('status')).toHaveTextContent('Off now: your device is set to reduce transparency.')
    // a choice made now is applied with the device's setting in force
    await user.click(screen.getByRole('switch', { name: /Colour by field/ }))
    expect(root.getAttribute('data-glass')).toBe('off')
  })

  it('offers the headings in four steps beside Text size, shows them live in the preview, and writes data-headings', async () => {
    const user = userEvent.setup()
    render(<AppearanceSettings />)
    const steps = within(screen.getByRole('radiogroup', { name: 'Headings' })).getAllByRole('radio')
    expect(steps.map((step) => step.getAttribute('aria-label'))).toEqual(['Small', 'Default', 'Large', 'Largest'])
    expect(steps[1]).toBeChecked()
    // the preview carries a heading that the step moves (title 2 and headline are two of the four styles the scale multiplies)
    const preview = screen.getByRole('region', { name: 'Preview' })
    expect(within(preview).getByText('A heading looks like this').className).toMatch(/text-title-2/)
    expect(within(preview).getByText('And a smaller one like this').className).toMatch(/text-headline/)
    await user.click(steps[3])
    expect(steps[3]).toBeChecked()
    expect(root.getAttribute('data-headings')).toBe('largest')
    // the conversation's Text setting is its own control and keeps its own attribute
    expect(root.getAttribute('data-text')).toBe('default')
  })

  it('writes the scale, the glass and the field hues in the stylesheet as decided', () => {
    const css = readFileSync(`${import.meta.dirname}/../index.css`, 'utf8')
    // four steps: 0.9, 1, 1.12 and 1.25 over title 1 to 3 and headline, with their line heights; body, subhead, footnote and the bar's title do not move
    expect(css).toMatch(/data-headings='small'\] \{ --heading-scale: 0\.9; \}/)
    expect(css).toMatch(/data-headings='large'\] \{ --heading-scale: 1\.12; \}/)
    expect(css).toMatch(/data-headings='largest'\] \{ --heading-scale: 1\.25; \}/)
    for (const style of ['title-1', 'title-2', 'title-3', 'headline']) {
      expect(css).toMatch(new RegExp(`--text-${style}: calc\\([\\d.]+rem \\* var\\(--heading-scale\\)\\);`))
      expect(css).toMatch(new RegExp(`--text-${style}--line-height: calc\\([\\d.]+rem \\* var\\(--heading-scale\\)\\);`))
    }
    const notMoved = css.split('\n').filter((line) => /^\s*--text-(?:body|reading|subhead|footnote|bar-title|bar)\b/.test(line))
    expect(notMoved.length).toBeGreaterThan(4)
    expect(notMoved.filter((line) => line.includes('--heading-scale'))).toEqual([])
    // inside the thread the two multiply
    expect(css).toMatch(/--text-headline: calc\(1\.0625rem \* var\(--heading-scale\) \* var\(--transcript-scale\)\);/)
    // the glass material, and its three forced-off cases with an opaque fallback
    expect(css).toMatch(/backdrop-filter: blur\(22px\) saturate\(1\.3\);/)
    expect(css).toMatch(/-webkit-backdrop-filter: blur\(22px\) saturate\(1\.3\);/)
    expect(css).toMatch(/color-mix\(in srgb, var\(--glass-fill, var\(--color-page\)\) var\(--glass-mix, 62%\), transparent\)/)
    expect(css).toMatch(/color-mix\(in srgb, var\(--color-text\) 10%, transparent\)/)
    expect(css).toMatch(/data-palette='contrast'\]\[data-glass='on'\] \.glass \{/)
    expect(css).toMatch(/@media \(prefers-reduced-transparency: reduce\)/)
    expect(css).toMatch(/@supports not \(\(backdrop-filter: blur\(1px\)\) or \(-webkit-backdrop-filter: blur\(1px\)\)\)/)
    // the pill floats 12 px from the sides and the bottom, and the wash is two radial gradients of the action colour at 16 and 10 percent
    expect(css).toMatch(/\.glass-pill \{[^}]*right: 12px;[^}]*bottom: calc\(12px \+ env\(safe-area-inset-bottom\)\);[^}]*left: 12px;/)
    expect(css).toMatch(/radial-gradient\([^)]*\) 16%[\s\S]*radial-gradient\([^)]*\) 10%/)
    // field colour: the nine hues are tokens of the stylesheet, and the tint is 16 percent of the hue
    for (const field of ['computing', 'health', 'science', 'engineering', 'business', 'society', 'creative', 'education', 'services']) {
      expect(css).toContain(`--color-field-${field}: var(--theme-field-${field});`)
    }
    expect(css).toMatch(/\.field-num\[data-field\] \{\s*background-color: color-mix\(in srgb, var\(--field-hue\) 16%, var\(--color-page\)\);/)
  })
})
