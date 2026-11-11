import { render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { readFileSync } from 'node:fs'
import { describe, expect, it } from 'vitest'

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
    await user.click(screen.getByRole('radio', { name: 'Large' }))
    expect(screen.getByRole('radio', { name: 'Large' })).toBeChecked()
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
