import { render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter } from 'react-router'
import { describe, expect, it, vi } from 'vitest'

import { ASPIRATION_CONSENT } from '../aspiration.js'
import { Cards } from './Cards.jsx'

const show = (cards, props = {}) =>
  render(
    <MemoryRouter>
      <Cards cards={cards} {...props} />
    </MemoryRouter>,
  )

const career = (id, title) => ({
  careerId: id,
  title,
  industry: 'Finance',
  description: `${title} description.`,
  requiredSkills: ['Mathematics'],
  relatedFields: ['Actuarial Science'],
  entryRoutes: 'A degree.',
  source: { documentId: `profile-${id.toLowerCase()}`, title: `${title}: career profile` },
})

describe('cards (item A3)', () => {
  it('draws the facts of a career with its skills, routes, fields and source', () => {
    show([{ type: 'CAREER_FACTS', ...career('C014', 'Actuary') }])

    const card = screen.getByRole('region', { name: 'Actuary' })
    expect(within(card).getByText('Actuary description.')).toBeInTheDocument()
    expect(within(card).getByText('Mathematics')).toBeInTheDocument()
    expect(within(card).getByText('A degree.')).toBeInTheDocument()
    expect(within(card).getByText('Actuarial Science')).toBeInTheDocument()
    expect(within(card).getByText('Source: Actuary: career profile')).toBeInTheDocument()
  })

  it('draws two careers side by side', () => {
    show([{ type: 'COMPARISON', careers: [career('C014', 'Actuary'), career('C001', 'Software Engineer')] }])

    expect(screen.getByRole('article', { name: 'Actuary' })).toBeInTheDocument()
    expect(screen.getByRole('article', { name: 'Software Engineer' })).toBeInTheDocument()
  })

  it('draws the last CV coaching with what the CV showed and what it did not, and a link to it', () => {
    show([{ type: 'LAST_CV_REVIEW', coachingRunId: 5, careerTitle: 'Actuary', shownSkills: ['Writing'], notShownSkills: ['Mathematics'] }])

    const card = screen.getByRole('region', { name: 'Your last CV coaching' })
    expect(within(card).getByText('Writing')).toBeInTheDocument()
    expect(within(card).getByText('Mathematics')).toBeInTheDocument()
    expect(within(card).getByRole('link', { name: 'Open that coaching' })).toHaveAttribute('href', '/cv/5')
  })

  it('shows nothing for a card of a type it does not know, or an offer it cannot make', () => {
    const { container } = show([
      { type: 'SOMETHING_NEW', title: 'x' },
      { type: 'CONFIRM', action: 'DELETE_PROFILE', prompt: 'Delete?' },
      null,
    ])

    expect(container).toBeEmptyDOMElement()
  })

  it('makes the offered change only when Add is pressed, and says so', async () => {
    const onConfirm = vi.fn().mockResolvedValue('added')
    show([{ type: 'CONFIRM', action: 'ADD_SKILLS', skills: ['Programming'], prompt: 'Add Programming to the skills on your profile?' }], {
      onConfirm,
    })
    const user = userEvent.setup()
    expect(onConfirm).not.toHaveBeenCalled()

    await user.click(screen.getByRole('button', { name: 'Add' }))

    expect(onConfirm).toHaveBeenCalledWith(expect.objectContaining({ action: 'ADD_SKILLS', skills: ['Programming'] }))
    expect(await screen.findByText('Added to your profile.')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Add' })).not.toBeInTheDocument()
  })

  it('offers the note about what the student enjoys with its consent sentence, and keeps it only on Add (Decision 73)', async () => {
    const onConfirm = vi.fn().mockResolvedValue('added')
    const prompt = `Keep this note about what you enjoy on your profile, so the Recommendations screen can also show careers close to it? "wildlife" ${ASPIRATION_CONSENT}`
    show([{ type: 'CONFIRM', action: 'SET_ASPIRATION', aspiration: 'wildlife', prompt }], { onConfirm })
    const user = userEvent.setup()

    expect(screen.getByText(/only you can see it/)).toBeInTheDocument()
    expect(onConfirm).not.toHaveBeenCalled()
    await user.click(screen.getByRole('button', { name: 'Add' }))

    expect(onConfirm).toHaveBeenCalledWith(expect.objectContaining({ action: 'SET_ASPIRATION', aspiration: 'wildlife' }))
  })
})

describe('a decision keep card names the careers it rules out or settles on (Decision 102(c), N-3)', () => {
  it('shows them before Remember is pressed, and passes the card on unchanged', async () => {
    const onConfirm = vi.fn().mockResolvedValue('added')
    const card = {
      type: 'CONFIRM',
      action: 'REMEMBER',
      kind: 'DECISION',
      note: 'I have decided against accounting',
      prompt: 'Remember “I have decided against accounting”?',
      rulesOut: [{ careerId: 'C002', title: 'Accountant' }],
      rulesIn: [{ careerId: 'C010', title: 'Advocate' }],
    }
    show([card], { onConfirm })

    expect(screen.getByText('This rules out: Accountant')).toBeInTheDocument()
    expect(screen.getByText('This settles on: Advocate')).toBeInTheDocument()
    await userEvent.setup().click(screen.getByRole('button', { name: 'Remember' }))
    expect(onConfirm).toHaveBeenCalledWith(expect.objectContaining({ rulesOut: [{ careerId: 'C002', title: 'Accountant' }] }))
  })
})

// Decision 142 and 143(d): the recommendations card's reasons and directions, and the draft card the student edits and copies.
describe('the recommendations card with directions, and the draft card', () => {
  // Decision 150: careers and directions in the rows of the Careers page, each a link to its detail, numbering restarted for the directions
  it('draws careers and directions as the rows of the Careers page, each linking to its detail, with the notice above the directions', () => {
    show([
      {
        type: 'RECOMMENDATIONS',
        items: [
          { ...career('C001', 'Software Engineer'), rank: 1, field: 'computing', reasons: ['Working with computers and software'] },
          { ...career('C014', 'Actuary'), rank: 2, reasons: [] },
        ],
        directions: [
          {
            title: 'Conservation technologist',
            why: 'You build software and care about wildlife.',
            field: 'science',
            reasons: ['Fieldwork, within Science, environment and agriculture'],
            nearest: [{ careerId: 'C001', title: 'Software Engineer' }],
          },
          { title: 'Data ethics specialist', why: 'Why.', nearest: [] },
        ],
        directionsNotice: 'Written by the language model.',
      },
    ])

    const card = screen.getByRole('region', { name: 'Your recommended careers' })
    const careers = within(within(card).getByRole('list', { name: 'Your recommended careers' })).getAllByRole('link')
    expect(careers.map((link) => link.getAttribute('href'))).toEqual(['/careers/C001', '/careers/C014'])
    expect(careers[0]).toHaveTextContent('1')
    expect(careers[0]).toHaveTextContent('Software Engineer')
    expect(careers[0]).toHaveTextContent('Computing and ICT')
    expect(within(card).getByText('Shares with the work you want: Working with computers and software.')).toBeInTheDocument()
    // the card is rows only: the record, the why and the actions are on the career's detail, one press away
    expect(within(card).queryByText('Software Engineer description.')).not.toBeInTheDocument()

    const directions = within(within(card).getByRole('list', { name: 'Directions beyond our catalogue' })).getAllByRole('link')
    expect(directions.map((link) => link.getAttribute('href'))).toEqual(['/careers/beyond/1', '/careers/beyond/2'])
    // numbering restarts inside the directions part
    expect(directions[0]).toHaveTextContent('1')
    expect(directions[0]).toHaveTextContent('Conservation technologist')
    expect(directions[0]).toHaveTextContent('Science, environment and agriculture')
    expect(within(card).getByText('Shares with the work you want: Fieldwork, within Science, environment and agriculture.')).toBeInTheDocument()
    expect(directions[1]).toHaveTextContent('2')
    // the model-written notice stays above the directions
    const notice = within(card).getByText('Written by the language model.')
    expect(notice.compareDocumentPosition(directions[0]) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy()
  })

  it('draws a draft in a box the student can edit, with Copy and the notice, and never sends anything', async () => {
    const user = userEvent.setup()
    show([{ type: 'DRAFT', kind: 'cover_letter', label: 'Cover letter', title: 'Graduate developer at Acme', text: 'Dear hiring manager,\n\nI am writing to apply.', notice: 'Drafted from your record. Check it before you send it.' }])

    const card = screen.getByRole('region', { name: 'Graduate developer at Acme' })
    const box = within(card).getByRole('textbox', { name: 'Edit the draft here, then copy it.' })
    expect(box).toHaveValue('Dear hiring manager,\n\nI am writing to apply.')
    await user.type(box, ' Thank you.')
    expect(box).toHaveValue('Dear hiring manager,\n\nI am writing to apply. Thank you.')
    expect(within(card).getByRole('button', { name: 'Copy' })).toBeInTheDocument()
    expect(within(card).getByText('Drafted from your record. Check it before you send it.')).toBeInTheDocument()
    expect(within(card).queryByRole('button', { name: /send/i })).not.toBeInTheDocument()
  })
})
