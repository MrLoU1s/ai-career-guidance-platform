import { fireEvent, render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { useState } from 'react'
import { afterEach, describe, expect, it, vi } from 'vitest'

import { Composer, COMPOSER_MAX_LINES } from './Composer.jsx'

// T-07, P-08 (design-system.md §18): one field that grows from one line to six, then scrolls inside itself; Enter sends, Shift+Enter
// starts a line, a key composing text is left alone (K-02); typing is never blocked, only sending; Send says what it needs when pressed.

function Harness({ onSend = () => {}, answering = false, sendBlocked = false, start = '' }) {
  const [value, setValue] = useState(start)
  return (
    <Composer
      label="Your question"
      value={value}
      onChange={setValue}
      onSend={() => onSend(value)}
      maxLength={2000}
      placeholder="Ask"
      answering={answering}
      sendBlocked={sendBlocked}
    />
  )
}

const box = () => screen.getByLabelText('Your question')

describe('the composer', () => {
  const real = Object.getOwnPropertyDescriptor(HTMLTextAreaElement.prototype, 'scrollHeight')

  afterEach(() => {
    if (real) {
      Object.defineProperty(HTMLTextAreaElement.prototype, 'scrollHeight', real)
    } else {
      delete HTMLTextAreaElement.prototype.scrollHeight
    }
  })

  /** A browser's layout, which jsdom does not have: 22 px lines, 12 px above and below, and the height the text would take. */
  function layout(taking) {
    vi.spyOn(window, 'getComputedStyle').mockReturnValue({ lineHeight: '22px', paddingTop: '12px', paddingBottom: '12px' })
    Object.defineProperty(HTMLTextAreaElement.prototype, 'scrollHeight', { configurable: true, get: () => taking.height })
  }

  it('grows with what is typed up to six lines, then scrolls inside itself, and shrinks again when emptied', () => {
    const taking = { height: 46 }
    layout(taking)
    const { rerender } = render(<Composer label="Your question" value="a" onChange={() => {}} onSend={() => {}} />)
    expect(box().style.height).toBe('46px')

    taking.height = 90
    rerender(<Composer label="Your question" value={'a\nb\nc'} onChange={() => {}} onSend={() => {}} />)
    expect(box().style.height).toBe('90px')
    expect(box().style.overflowY).toBe('hidden')

    const most = 22 * COMPOSER_MAX_LINES + 24
    taking.height = 500
    rerender(<Composer label="Your question" value={'long\n'.repeat(20)} onChange={() => {}} onSend={() => {}} />)
    expect(box().style.height).toBe(`${most}px`)
    expect(box().style.overflowY).toBe('auto')

    taking.height = 46
    rerender(<Composer label="Your question" value="" onChange={() => {}} onSend={() => {}} />)
    expect(box().style.height).toBe('46px')
  })

  it('sends on Enter and starts a new line on Shift+Enter, and leaves a key composing text alone (K-02)', async () => {
    const user = userEvent.setup()
    const sent = vi.fn()
    render(<Harness onSend={sent} />)
    await user.type(box(), 'first{Shift>}{Enter}{/Shift}second')
    expect(box()).toHaveValue('first\nsecond')
    expect(sent).not.toHaveBeenCalled()

    fireEvent.keyDown(box(), { key: 'Enter', isComposing: true })
    expect(sent).not.toHaveBeenCalled()

    await user.type(box(), '{Enter}')
    expect(sent).toHaveBeenCalledWith('first\nsecond')
  })

  it('keeps Send enabled with nothing to send, and when pressed says what is missing beside the box and keeps focus there (T-03)', async () => {
    const user = userEvent.setup()
    const sent = vi.fn()
    render(<Harness onSend={sent} />)
    expect(screen.getByRole('button', { name: 'Send' })).toBeEnabled()

    await user.click(screen.getByRole('button', { name: 'Send' }))
    expect(screen.getByText('Write your question first.')).toBeInTheDocument()
    expect(box()).toHaveFocus()
    expect(box()).toHaveAttribute('aria-invalid', 'true')
    expect(box()).toHaveAccessibleDescription('Write your question first.')
    expect(sent).not.toHaveBeenCalled()

    // Enter in an empty box is the same press
    await user.type(box(), '{Enter}')
    expect(sent).not.toHaveBeenCalled()

    await user.type(box(), 'Hello')
    expect(screen.queryByText('Write your question first.')).not.toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: 'Send' }))
    expect(sent).toHaveBeenCalledWith('Hello')
  })

  it('is disabled only while a request is in flight, and still lets the student type', async () => {
    const user = userEvent.setup()
    const sent = vi.fn()
    render(<Harness onSend={sent} sendBlocked />)
    expect(screen.getByRole('button', { name: 'Send' })).toBeDisabled()
    await user.type(box(), 'Waiting{Enter}')
    expect(box()).toHaveValue('Waiting')
    expect(sent).not.toHaveBeenCalled()
  })

  it('shows Stop where Send was while an answer is written, lets the student type, and says it will wait', async () => {
    const user = userEvent.setup()
    const sent = vi.fn()
    render(<Harness onSend={sent} answering />)
    expect(screen.queryByRole('button', { name: 'Send' })).not.toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Stop' })).toBeEnabled()
    expect(screen.queryByText('You can send this when the answer is finished.')).not.toBeInTheDocument()

    await user.type(box(), 'Next{Enter}')
    expect(box()).toHaveValue('Next')
    expect(screen.getByText('You can send this when the answer is finished.')).toBeInTheDocument()
    expect(sent).not.toHaveBeenCalled()
  })
})
