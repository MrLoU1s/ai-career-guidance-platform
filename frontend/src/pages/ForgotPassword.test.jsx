import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter } from 'react-router'
import { describe, expect, it } from 'vitest'

import { App } from '../App.jsx'
import { bodyOf, respond, stubFetch } from '../test/helpers.js'
import { RESET_CONFIRMATION } from './ForgotPassword.jsx'

function open() {
  render(
    <MemoryRouter initialEntries={['/forgot-password']}>
      <App />
    </MemoryRouter>,
  )
}

describe('forgot password (FR-11 step 1, UC-11; screen S3)', () => {
  it("uses the specification's confirmation wording exactly", () => {
    expect(RESET_CONFIRMATION).toBe('If an account exists for that address, we have sent a link to reset your password.')
  })

  it('shows the same confirmation whatever the address, and never says whether an account exists', async () => {
    const fetchMock = stubFetch(respond(202))
    open()
    await userEvent.type(screen.getByLabelText('Email'), 'nobody.at.all@strathmore.edu')
    await userEvent.click(screen.getByRole('button', { name: 'Send reset link' }))
    expect(fetchMock.mock.calls[0][0]).toBe('/api/auth/password-reset')
    expect(bodyOf(fetchMock)).toEqual({ email: 'nobody.at.all@strathmore.edu' })
    expect(await screen.findByRole('status')).toHaveTextContent(RESET_CONFIRMATION)
    expect(screen.queryByLabelText('Email')).not.toBeInTheDocument()
  })

  it('names a malformed address under the field and shows no confirmation', async () => {
    stubFetch(
      respond(400, {
        status: 400,
        detail: 'One or more fields are invalid.',
        errors: [{ field: 'email', message: 'must be a well-formed email address' }],
      }),
    )
    open()
    await userEvent.type(screen.getByLabelText('Email'), 'not-an-address')
    await userEvent.click(screen.getByRole('button', { name: 'Send reset link' }))
    expect(await screen.findByText('must be a well-formed email address')).toBeInTheDocument()
    expect(screen.queryByText(RESET_CONFIRMATION)).not.toBeInTheDocument()
  })
})
