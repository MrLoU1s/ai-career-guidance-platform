import { render, screen } from '@testing-library/react'
import { MemoryRouter } from 'react-router'
import { describe, expect, it } from 'vitest'

import { PAGES, isRoot } from '../routes.js'
import { Brand } from './ui.jsx'
import { LogoMark, Wordmark } from './LogoMark.jsx'
import { PageHeader } from './PageHeader.jsx'
import { UserAvatar } from './UserAvatar.jsx'

const draw = (props) =>
  render(
    <MemoryRouter>
      <PageHeader showDefault slotRef={() => {}} {...props} />
    </MemoryRouter>,
  )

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

  it('the root variant has the title, no Back, and the mark at the end, which opens the Assistant (and no second way to You)', () => {
    draw({ variant: 'root', title: 'Careers' })
    expect(screen.queryByRole('link', { name: /Back/ })).toBeNull()
    expect(screen.getByRole('link', { name: 'TunzaCV: go to the assistant' })).toHaveAttribute('href', '/assistant')
    expect(screen.queryByRole('link', { name: 'You' })).toBeNull()
  })

  it('every variant ends in the mark, after the own actions of its screen', () => {
    draw({ variant: 'pushed', title: 'Settings', back: { to: '/you', label: 'Back to You' } })
    const links = screen.getAllByRole('link')
    expect(links[links.length - 1]).toHaveAccessibleName('TunzaCV: go to the assistant')
  })

  it('every screen but the five areas and the assistant is pushed, and has a Back', () => {
    for (const page of PAGES) {
      if (!isRoot(page)) {
        expect(page.back, page.path).toBeDefined()
      }
    }
    expect(PAGES.filter(isRoot).map((page) => page.title)).toEqual(['Assistant', 'Careers', 'Careers', 'Careers', 'CV', 'My CVs', 'Interview', 'You'])
    // Decision 148: a career's detail and a direction's are the Careers screen at another address (a sheet or a panel that closes
    // itself), so their bar is the root's, with no Back
    expect(PAGES.filter(isRoot).filter((page) => page.title === 'Careers').map((page) => page.path)).toEqual([
      '/careers',
      '/careers/beyond/:position',
      '/careers/:careerId',
    ])
  })

  it('the mark is a sprout in the accent, the wordmark says TunzaCV with CV in the accent, and signed-out pages carry both', () => {
    const { container } = render(
      <>
        <LogoMark />
        <Wordmark />
        <Brand />
      </>,
    )
    expect(container.querySelector('svg[aria-hidden="true"] rect[fill="var(--color-action)"]')).not.toBeNull()
    expect(screen.getAllByText('CV').every((cv) => cv.className.includes('text-action'))).toBe(true)
    expect(container.textContent).toContain('TunzaCV')
    expect(container.querySelector('svg.lucide-compass')).toBeNull()
  })

  it('the avatar is a plain person until there is a photo or a name', () => {
    const { container } = render(<UserAvatar />)
    expect(container.querySelector('img')).toBeNull()
    expect(container.querySelector('svg')).not.toBeNull()
  })
})
