import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter } from 'react-router'
import { afterEach, describe, expect, it } from 'vitest'

import { App } from '../App.jsx'
import { saveSession } from '../auth/session.js'
import { reply, stubApi } from '../test/helpers.js'

const future = new Date(Date.now() + 60 * 60 * 1000).toISOString()
let api

function open(routes) {
  saveSession({ accessToken: 't', expiresAt: future, role: 'STUDENT' }, false)
  api = stubApi({
    'GET /api/profile': reply(200, { declaredSkills: [], interests: [], courseHistory: null, personalConstraints: [] }),
    ...routes,
  })
  return render(
    <MemoryRouter initialEntries={['/dashboard']}>
      <App />
    </MemoryRouter>,
  )
}

afterEach(() => {
  expect(api.unexpected).toEqual([])
})

describe('the dashboard suggested next step (item J2)', () => {
  it('shows the server suggestion as a link into the module, above the four modules', async () => {
    open({
      'GET /api/assistant/next-step': reply(200, {
        step: { kind: 'OPEN', target: 'CV_REVIEW', label: 'Review your CV for Actuary', careerId: 'C014' },
      }),
    })

    const link = await screen.findByRole('link', { name: 'Review your CV for Actuary' })

    expect(link).toHaveAttribute('href', '/cv-coaching')
    expect(screen.getByRole('heading', { name: 'Suggested next step' })).toBeInTheDocument()
    expect(screen.getByText('Career Guidance')).toBeInTheDocument()
  })

  it('welcomes a student with no profile with a short conversation to set it up, and the form as the alternative', async () => {
    open({
      'GET /api/assistant/next-step': reply(200, {
        step: { kind: 'START', target: 'ONBOARDING', label: 'Set up your profile by answering a few questions' },
      }),
      'POST /api/conversations': reply(201, { conversationId: 9, startedAt: '2026-10-19T08:00:00Z', title: null }),
      'GET /api/conversations': reply(200, [{ conversationId: 9, startedAt: '2026-10-19T08:00:00Z', title: null }]),
      'GET /api/conversations/9/messages': reply(200, [
        { messageId: 1, sender: 'ASSISTANT', content: 'Which degree programme are you studying?', createdAt: '2026-10-19T08:00:00Z', retrievedFrom: [] },
      ]),
    })
    const user = userEvent.setup()

    const begin = await screen.findByRole('button', { name: 'Set up your profile by answering a few questions' })
    expect(screen.getByRole('link', { name: 'Fill in the form instead' })).toHaveAttribute('href', '/profile')
    await user.click(begin)

    expect(api.bodyOf('POST /api/conversations')).toEqual({ flow: 'onboarding' })
    expect(await screen.findByText('Which degree programme are you studying?')).toBeInTheDocument()
  })

  it('shows nothing extra when there is no suggestion', async () => {
    open({ 'GET /api/assistant/next-step': reply(200, { step: null }) })

    await screen.findByText('Career Guidance')

    expect(screen.queryByText('Suggested next step')).not.toBeInTheDocument()
  })

  it('does not follow a destination it does not know', async () => {
    open({
      'GET /api/assistant/next-step': reply(200, { step: { kind: 'OPEN', target: 'https://example.com', label: 'Go there' } }),
    })

    await screen.findByText('Career Guidance')

    expect(screen.queryByText('Go there')).not.toBeInTheDocument()
  })

  it('offers the interest check beside the four modules, in the sentences of its introduction before "There are no right"', async () => {
    open({ 'GET /api/assistant/next-step': reply(200, { step: null }) })

    const link = await screen.findByRole('link', { name: /Interest Check/ })

    expect(link).toHaveAttribute('href', '/interests')
    expect(link).toHaveTextContent(
      "You'll get up to 16 short questions about kinds of work. Most describe one activity: say whether you'd enjoy it, or tap Not sure. A few ask you to choose between kinds of work. You can always answer in your own words instead. It takes about five minutes.",
    )
    expect(link).not.toHaveTextContent('There are no right or wrong answers')
  })
})
