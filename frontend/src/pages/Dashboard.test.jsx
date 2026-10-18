import { render, screen } from '@testing-library/react'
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

    expect(link).toHaveAttribute('href', '/cv-review')
    expect(screen.getByRole('heading', { name: 'Suggested next step' })).toBeInTheDocument()
    expect(screen.getByText('Career Guidance')).toBeInTheDocument()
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
})
