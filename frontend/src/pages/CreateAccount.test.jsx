import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter } from 'react-router'
import { describe, expect, it } from 'vitest'

import { App } from '../App.jsx'
import { CONSENT_CHECKBOX_LABEL, CONSENT_SECTIONS } from '../consent.js'
import { bodyOf, respond, stubFetch } from '../test/helpers.js'
import { REGISTER_CONFIRMATION } from './CreateAccount.jsx'

function open() {
  render(
    <MemoryRouter initialEntries={['/create-account']}>
      <App />
    </MemoryRouter>,
  )
}

async function submit({ email = 'new.student@strathmore.edu', consent = true } = {}) {
  await userEvent.type(screen.getByLabelText('Email'), email)
  if (consent) {
    await userEvent.click(screen.getByLabelText(CONSENT_CHECKBOX_LABEL))
  }
  await userEvent.click(screen.getByRole('button', { name: 'Create account' }))
}

describe('create account (FR-12, UC-12; screen S2)', () => {
  it("uses the specification's confirmation wording exactly", () => {
    expect(REGISTER_CONFIRMATION).toBe('If that address can be used, we have sent it a link to set your password.')
  })

  it('shows the whole consent statement above the checkbox, and takes no password', () => {
    open()
    for (const section of CONSENT_SECTIONS) {
      expect(screen.getByText(section.heading)).toBeInTheDocument()
    }
    expect(screen.getByLabelText(CONSENT_CHECKBOX_LABEL)).not.toBeChecked()
    expect(screen.queryByLabelText(/password/i)).not.toBeInTheDocument()
  })

  it('sends the address and the consent, then shows the fixed confirmation in place of the form', async () => {
    const fetchMock = stubFetch(respond(202))
    open()
    await submit()
    expect(fetchMock.mock.calls[0][0]).toBe('/api/auth/register')
    expect(bodyOf(fetchMock)).toEqual({ email: 'new.student@strathmore.edu', consentAccepted: true })
    expect(await screen.findByRole('status')).toHaveTextContent(REGISTER_CONFIRMATION)
    expect(screen.queryByLabelText('Email')).not.toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'Back to sign in' })).toBeInTheDocument()
  })

  it('shows an address outside the permitted domains under the email field, as the server sent it', async () => {
    stubFetch(
      respond(400, {
        status: 400,
        detail: 'One or more fields are invalid.',
        errors: [{ field: 'email', message: 'Registration is open to addresses at: strathmore.edu' }],
      }),
    )
    open()
    await submit({ email: 'someone@gmail.com' })
    expect(await screen.findByText('Registration is open to addresses at: strathmore.edu')).toBeInTheDocument()
    expect(screen.getByLabelText('Email')).toHaveAttribute('aria-invalid', 'true')
    expect(screen.queryByRole('alert')).not.toBeInTheDocument()
    expect(screen.queryByText(REGISTER_CONFIRMATION)).not.toBeInTheDocument()
  })

  it('sends an unticked consent as false and shows the server\'s message under the checkbox', async () => {
    const fetchMock = stubFetch(
      respond(400, {
        status: 400,
        detail: 'One or more fields are invalid.',
        errors: [{ field: 'consentAccepted', message: 'must be accepted' }],
      }),
    )
    open()
    await submit({ consent: false })
    expect(bodyOf(fetchMock).consentAccepted).toBe(false)
    expect(await screen.findByText('must be accepted')).toBeInTheDocument()
    expect(screen.getByLabelText(CONSENT_CHECKBOX_LABEL)).toHaveAttribute('aria-invalid', 'true')
    expect(screen.queryByText(REGISTER_CONFIRMATION)).not.toBeInTheDocument()
  })

  it('reports a lost connection in plain words and keeps the form', async () => {
    stubFetch()
    open()
    await submit()
    expect(await screen.findByRole('alert')).toHaveTextContent(
      'The platform could not be reached. Check your connection and try again.',
    )
    expect(screen.getByLabelText('Email')).toBeInTheDocument()
  })
})
