import { render, screen } from '@testing-library/react'
import { MemoryRouter } from 'react-router'
import { afterEach, describe, expect, it } from 'vitest'

import { PAGES, isRoot } from '../routes.js'
import { PHOTO_KEY, setPhoto } from '../identity.js'
import { PageHeader } from './PageHeader.jsx'
import { UserAvatar } from './UserAvatar.jsx'

const draw = (props) =>
  render(
    <MemoryRouter>
      <PageHeader showDefault slotRef={() => {}} {...props} />
    </MemoryRouter>,
  )

afterEach(() => {
  setPhoto(null)
})

describe('the page header (redesign, phase 1)', () => {
  it('the pushed variant has Back, the title and one line of context', () => {
    draw({ variant: 'pushed', title: 'Settings', subtitle: 'Appearance and account', back: { to: '/you', history: false, label: 'Back to You' } })
    expect(screen.getByRole('link', { name: 'Back to You' })).toHaveAttribute('href', '/you')
    expect(screen.getByText('Settings')).toBeInTheDocument()
    expect(screen.getByText('Appearance and account')).toBeInTheDocument()
  })

  it('the live variant adds the ring and its count', () => {
    draw({ variant: 'live', title: 'Practice', back: { to: '/interview', history: false, label: 'Back' }, progress: { done: 2, total: 6 } })
    expect(screen.getByRole('img', { name: '2 of 6' })).toBeInTheDocument()
  })

  it('the root variant has the large title, no Back, and a way to the You screen', () => {
    draw({ variant: 'root', title: 'Careers', profileTo: '/you' })
    expect(screen.queryByRole('link', { name: /Back/ })).toBeNull()
    expect(screen.getByRole('link', { name: 'You' })).toHaveAttribute('href', '/you')
  })

  it('every screen but the five areas and the assistant is pushed, and has a Back', () => {
    for (const page of PAGES) {
      if (!isRoot(page)) {
        expect(page.back, page.path).toBeDefined()
      }
    }
    expect(PAGES.filter(isRoot).map((page) => page.title)).toEqual(['Assistant', 'Careers', 'CV', 'Interview', 'You'])
  })

  it('the avatar shows the photo when one is set and a plain person when not', () => {
    const { container, rerender } = render(<UserAvatar />)
    expect(container.querySelector('img')).toBeNull()
    setPhoto('data:image/png;base64,AAAA')
    expect(window.localStorage.getItem(PHOTO_KEY)).toBe('data:image/png;base64,AAAA')
    rerender(<UserAvatar />)
    expect(container.querySelector('img')).not.toBeNull()
  })
})
