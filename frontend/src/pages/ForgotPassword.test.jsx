import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter } from 'react-router'
import { afterEach, describe, expect, it } from 'vitest'

import { App } from '../App.jsx'
import { reply, stubApi } from '../test/helpers.js'

// FR-11 step 1 as Decision 134 changed it: a six-digit code is sent, not a link, and the next step asks for it.
let api
function open(routes = {}) {
  api = stubApi(routes)
  render(
    <MemoryRouter initialEntries={['/forgot-password']}>
      <App />
    </MemoryRouter>,
  )
}

afterEach(() => {
  expect(api.unexpected).toEqual([])
})

describe('forgot password (FR-11 step 1, UC-11; screen S3)', () => {
  it('asks for the code with the same words whatever the address, and never says whether an account exists', async () => {
    open({ 'POST /api/auth/password-reset': reply(202) })
    expect(screen.getByText("Enter your account's email address and we will send you a code.")).toBeInTheDocument()
    await userEvent.type(screen.getByLabelText('Email'), 'nobody.at.all@strathmore.edu')
    await userEvent.click(screen.getByRole('button', { name: 'Send me a code' }))
    expect(api.bodyOf('POST /api/auth/password-reset')).toEqual({ email: 'nobody.at.all@strathmore.edu' })
    expect(await screen.findByRole('status')).toHaveTextContent(
      'If nobody.at.all@strathmore.edu can be used, we have sent it a 6-digit code. It works once and expires in 10 minutes.',
    )
    expect(document.body.textContent).not.toMatch(/no account|not found|does not exist|link/i)
  })

  it('proves the code as a reset, with no name and no consent, and goes on to choose a password', async () => {
    open({ 'POST /api/auth/password-reset': reply(202), 'POST /api/auth/code/verify': reply(200, { token: 'step-token' }) })
    await userEvent.type(screen.getByLabelText('Email'), 'a.student@strathmore.edu')
    await userEvent.click(screen.getByRole('button', { name: 'Send me a code' }))
    await userEvent.type(await screen.findByLabelText('Code'), '135790')
    await userEvent.click(screen.getByRole('button', { name: 'Verify' }))
    expect(await screen.findByRole('heading', { level: 1, name: /password/i })).toBeInTheDocument()
    expect(api.bodyOf('POST /api/auth/code/verify')).toEqual({
      email: 'a.student@strathmore.edu',
      purpose: 'reset',
      code: '135790',
      name: null,
      consentAccepted: false,
    })
  })

  it('says an empty or malformed address beside the field, and Back returns to the form', async () => {
    open({
      'POST /api/auth/password-reset': [
        reply(400, { status: 400, detail: 'One or more fields are invalid.', errors: [{ field: 'email', message: 'must be a well-formed email address' }] }),
        reply(202),
      ],
    })
    await userEvent.click(screen.getByRole('button', { name: 'Send me a code' }))
    expect(screen.getByText('Enter your email address')).toBeInTheDocument()
    expect(api.calls).not.toContain('POST /api/auth/password-reset')
    await userEvent.type(screen.getByLabelText('Email'), 'not-an-address')
    await userEvent.click(screen.getByRole('button', { name: 'Send me a code' }))
    expect(await screen.findByText('must be a well-formed email address')).toBeInTheDocument()
    await userEvent.clear(screen.getByLabelText('Email'))
    await userEvent.type(screen.getByLabelText('Email'), 'a.student@strathmore.edu')
    await userEvent.click(screen.getByRole('button', { name: 'Send me a code' }))
    await userEvent.click(await screen.findByRole('button', { name: 'Back' }))
    expect(screen.getByLabelText('Email')).toHaveValue('a.student@strathmore.edu')
  })
})
