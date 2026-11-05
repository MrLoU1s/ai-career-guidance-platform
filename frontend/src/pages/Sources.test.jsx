import { render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter } from 'react-router'
import { afterEach, describe, expect, it } from 'vitest'

import { App } from '../App.jsx'
import { saveSession } from '../auth/session.js'
import { reply, stubApi } from '../test/helpers.js'

const future = new Date(Date.now() + 60 * 60 * 1000).toISOString()

const CREDITS = [
  {
    sourceId: 'ILO-HANDBOOK-2024',
    name: 'Handbook for career development: Introduction to the ILO framework',
    attribution:
      'Handbook for Career Development, Geneva: International Labour Office, 2024, licensed under CC BY 4.0 (https://creativecommons.org/licenses/by/4.0/). This is an adaptation of an original work by the ILO. Responsibility for the views expressed in the adaptation rests solely with its author.',
  },
  {
    sourceId: 'ONET31',
    name: 'O*NET 31.0 Database',
    attribution: 'This page includes information from the O*NET 31.0 Database by the U.S. Department of Labor.\nModified by the author.',
  },
  { sourceId: 'NCS-CV', name: 'How to write a CV', attribution: 'Adapted from "How to write a CV", National Careers Service.' },
]

let api

const body = () => within(screen.getByRole('main'))

function open(routes, path = '/sources') {
  saveSession({ accessToken: 't', expiresAt: future, role: 'STUDENT' }, false)
  api = stubApi(routes)
  return render(
    <MemoryRouter initialEntries={[path]}>
      <App />
    </MemoryRouter>,
  )
}

afterEach(() => {
  expect(api.unexpected).toEqual([])
})

describe('the sources and credits page (Decision 48(f); Decision 53, D3; screen S10)', () => {
  it("lists each source's attribution text, as the server sent it, in the server's order", async () => {
    open({ 'GET /api/knowledge-base/credits': reply(200, CREDITS) })
    await screen.findByRole('heading', { name: CREDITS[0].name })
    const items = body().getAllByRole('listitem')
    expect(items).toHaveLength(3)
    expect(within(items[0]).getByRole('heading', { name: CREDITS[0].name })).toBeInTheDocument()
    expect(items[0]).toHaveTextContent('licensed under CC BY 4.0')
    expect(items[0]).toHaveTextContent('Responsibility for the views expressed in the adaptation rests solely with its author.')
    expect(items[1]).toHaveTextContent('Modified by the author.')
    expect(items.map((item) => within(item).getByRole('heading').textContent)).toEqual(CREDITS.map((credit) => credit.name))
  })

  it('shows the attribution as plain text: no link is made from it, and no logo or emblem appears', async () => {
    open({ 'GET /api/knowledge-base/credits': reply(200, CREDITS) })
    await screen.findByRole('heading', { name: CREDITS[0].name })
    const page = screen.getByRole('main')
    expect(page.querySelectorAll('img, svg[role="img"], picture, script')).toHaveLength(0)
    // The only link on the page's own content would be one made from the text; there is none (the way back is the shell's, in the top bar).
    expect(within(page).queryAllByRole('link')).toHaveLength(0)
    // The address is there to read, as text.
    expect(screen.getByText(/https:\/\/creativecommons\.org\/licenses\/by\/4\.0\//)).toBeInTheDocument()
  })

  it('renders attribution text as text even if it holds markup', async () => {
    const { container } = open({
      'GET /api/knowledge-base/credits': reply(200, [{ sourceId: 'X', name: 'A source', attribution: '<b>bold</b> <script>alert(1)</script>' }]),
    })
    expect(await screen.findByText('<b>bold</b> <script>alert(1)</script>')).toBeInTheDocument()
    expect(container.querySelector('main b, main script')).toBeNull()
  })

  it('says when the sources cannot be loaded and offers another try', async () => {
    open({
      'GET /api/knowledge-base/credits': [
        reply(500, { status: 500, detail: 'Something went wrong. Please try again.' }),
        reply(200, CREDITS),
      ],
    })
    expect(await screen.findByRole('alert')).toHaveTextContent('Something went wrong. Please try again.')
    await userEvent.click(screen.getByRole('button', { name: 'Try again' }))
    expect(await screen.findByRole('heading', { name: CREDITS[1].name })).toBeInTheDocument()
  })

  it('goes back to the conversations when it was opened directly', async () => {
    open({
      'GET /api/knowledge-base/credits': reply(200, CREDITS),
      'GET /api/conversations': reply(200, []),
    })
    await screen.findByRole('heading', { name: CREDITS[0].name })
    // the back arrow is the shell's, in the top bar: a link home when nothing came before
    await userEvent.click(screen.getByRole('link', { name: 'Back to Assistant' }))
    expect(await screen.findByRole('link', { name: 'New conversation' })).toBeInTheDocument()
  })

  it('is reached from an answer by its "Sources and credits" link, and back returns to that conversation', async () => {
    open(
      {
        'GET /api/conversations': reply(200, [{ conversationId: 2, startedAt: '2026-09-29T10:00:00Z', title: 'What goes in a CV?' }]),
        'GET /api/conversations/2/messages': reply(200, [
          { messageId: 1, sender: 'STUDENT', content: 'What goes in a CV?', createdAt: '2026-09-29T10:00:00Z', retrievedFrom: [] },
          {
            messageId: 2,
            sender: 'ASSISTANT',
            content: 'Start with your contact details.',
            createdAt: '2026-09-29T10:00:00Z',
            retrievedFrom: [{ documentId: 'cv-content', title: 'What a CV is for' }],
          },
        ]),
        'GET /api/knowledge-base/credits': reply(200, CREDITS),
      },
      '/assistant/2',
    )
    await userEvent.click(await screen.findByRole('link', { name: 'Sources and credits' }))
    expect(await screen.findByRole('heading', { name: 'Sources and credits' })).toBeInTheDocument()
    // opened from an answer, the back arrow goes back to it, as the browser's own back does
    await userEvent.click(screen.getByRole('button', { name: 'Back to Assistant' }))
    expect(await screen.findByText('Start with your contact details.')).toBeInTheDocument()
  })
})
