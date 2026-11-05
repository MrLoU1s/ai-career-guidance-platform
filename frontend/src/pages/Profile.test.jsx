import { render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter } from 'react-router'
import { describe, expect, it } from 'vitest'

import { App } from '../App.jsx'
import { ASPIRATION_CONSENT, ASPIRATION_TITLE } from '../aspiration.js'
import { saveSession } from '../auth/session.js'
import { PROFILE_LIMITS as LIMITS } from '../profileLimits.js'
import { PROFILE_NOTICE, ROUTE_PREFERENCES } from '../routePreferences.js'
import { bodyOf, respond, stubFetch } from '../test/helpers.js'

const future = new Date(Date.now() + 60 * 60 * 1000).toISOString()

const EMPTY_PROFILE = {
  declaredSkills: [],
  interests: [],
  courseHistory: { programme: null, courses: [] },
  personalConstraints: [],
}
const SAVED_PROFILE = {
  declaredSkills: ['SQL', 'Excel dashboards'],
  interests: ['Working with numbers'],
  courseHistory: { programme: 'BBIT', courses: ['Databases'] },
  personalConstraints: ['avoid-internship'],
}

function open(...responses) {
  saveSession({ accessToken: 't', expiresAt: future, role: 'STUDENT' }, false)
  const fetchMock = stubFetch(...responses)
  render(
    <MemoryRouter initialEntries={['/profile']}>
      <App />
    </MemoryRouter>,
  )
  return fetchMock
}

const group = (name) => screen.getByRole('region', { name })
// each section saves on its own (T-14): its own button, named for what it saves
const save = (name = 'Save skills') => userEvent.click(screen.getByRole('button', { name }))
const problem = (errors) => respond(400, { status: 400, detail: 'One or more fields are invalid.', errors })

async function addTo(name, label, text) {
  await userEvent.type(within(group(name)).getByLabelText(label), text)
  await userEvent.click(within(group(name)).getByRole('button', { name: 'Add' }))
}

describe('the Profile screen (FR-02, UC-02; Figure 4.15)', () => {
  it('shows the four groups, the hints with the API caps, and the notice from the rule file', async () => {
    open(respond(200, EMPTY_PROFILE))
    expect(await screen.findByRole('heading', { name: 'Your profile' })).toBeInTheDocument()
    for (const name of ['Declared skills', 'Interests', 'Course history', 'Personal constraints']) {
      expect(group(name)).toBeInTheDocument()
    }
    expect(screen.getByText(`One skill per entry, up to ${LIMITS.maxSkillLength} characters. Up to ${LIMITS.maxSkills} skills.`)).toBeInTheDocument()
    expect(screen.getByText(`One interest per entry, up to ${LIMITS.maxInterestLength} characters. Up to ${LIMITS.maxInterests} interests.`)).toBeInTheDocument()
    expect(screen.getByText(`Programme needed for recommendations. Up to ${LIMITS.maxProgrammeLength} characters.`)).toBeInTheDocument()
    expect(screen.getByText(`Course names are optional, up to ${LIMITS.maxCourseLength} characters each. Up to ${LIMITS.maxCourses} courses.`)).toBeInTheDocument()
    expect(screen.getByText(PROFILE_NOTICE)).toBeInTheDocument()
    // Figure 4.15 draws "2-40 characters"; the API has no minimum length, so the screen states none.
    expect(document.body.textContent).not.toMatch(/\d\s*[-–]\s*\d+ characters/)
  })

  it('shows what is saved: entries, the programme, and the ticks', async () => {
    open(respond(200, SAVED_PROFILE))
    await screen.findByRole('heading', { name: 'Your profile' })
    expect(within(group('Declared skills')).getByText('SQL')).toBeInTheDocument()
    expect(within(group('Declared skills')).getByText('Excel dashboards')).toBeInTheDocument()
    expect(within(group('Interests')).getByText('Working with numbers')).toBeInTheDocument()
    expect(screen.getByLabelText('Programme')).toHaveValue('BBIT')
    expect(within(group('Course history')).getByText('Databases')).toBeInTheDocument()
    expect(screen.getByLabelText(ROUTE_PREFERENCES[0].label)).toBeChecked()
    expect(screen.getByLabelText(ROUTE_PREFERENCES[1].label)).not.toBeChecked()
  })

  it('has only the two ticks for constraints: no text field for them and no grade or mark field anywhere', async () => {
    open(respond(200, EMPTY_PROFILE))
    await screen.findByRole('heading', { name: 'Your profile' })
    expect(within(group('Personal constraints')).queryAllByRole('textbox')).toHaveLength(0)
    expect(within(group('Personal constraints')).getAllByRole('checkbox')).toHaveLength(2)
    expect(screen.queryByLabelText(/grade|mark|score|gpa/i)).not.toBeInTheDocument()
    expect(document.body.textContent).not.toMatch(/\b(grades?|marks?|gpa)\b/i)
  })

  it('adds entries with the button or Enter, ignores a blank one, and Enter does not save', async () => {
    const fetchMock = open(respond(200, EMPTY_PROFILE))
    await screen.findByRole('heading', { name: 'Your profile' })
    await addTo('Declared skills', 'Add a skill', 'Python basics')
    await userEvent.type(within(group('Declared skills')).getByLabelText('Add a skill'), 'Report writing{Enter}')
    await addTo('Declared skills', 'Add a skill', '   ')
    const chips = within(group('Declared skills')).getAllByRole('listitem').map((item) => item.textContent)
    expect(chips).toEqual(['Python basics', 'Report writing'])
    expect(fetchMock).toHaveBeenCalledTimes(1) // only the load: Enter added, it did not save
    expect(within(group('Declared skills')).getByLabelText('Add a skill')).toHaveValue('')
  })

  it('removes an entry', async () => {
    open(respond(200, SAVED_PROFILE))
    await screen.findByRole('heading', { name: 'Your profile' })
    await userEvent.click(screen.getByRole('button', { name: 'Remove SQL' }))
    expect(within(group('Declared skills')).queryByText('SQL')).not.toBeInTheDocument()
    expect(within(group('Declared skills')).getByText('Excel dashboards')).toBeInTheDocument()
  })

  it('saves a section on its own, with the others as they were last saved, and says Saved in its place', async () => {
    const fetchMock = open(
      respond(200, EMPTY_PROFILE),
      respond(200, { ...EMPTY_PROFILE, declaredSkills: ['SQL'] }),
      respond(200, { ...EMPTY_PROFILE, declaredSkills: ['SQL'], courseHistory: { programme: 'BBIT', courses: [] } }),
    )
    await screen.findByRole('heading', { name: 'Your profile' })
    await addTo('Declared skills', 'Add a skill', 'SQL')
    await userEvent.type(screen.getByLabelText('Programme'), 'BBIT')
    await save('Save skills')
    expect(await within(group('Declared skills')).findByText('Saved')).toBeInTheDocument()
    const [url, init] = fetchMock.mock.calls[1]
    expect(url).toBe('/api/profile')
    expect(init.method).toBe('PUT')
    const body = bodyOf(fetchMock, 1)
    expect(Object.keys(body).sort()).toEqual(['aspiration', 'courseHistory', 'declaredSkills', 'interests', 'personalConstraints'])
    // the programme is typed but belongs to another section, which has not been saved: it is neither sent nor lost
    expect(body).toEqual({
      declaredSkills: ['SQL'],
      interests: [],
      courseHistory: { programme: '', courses: [] },
      personalConstraints: [],
      aspiration: '',
    })
    expect(screen.getByLabelText('Programme')).toHaveValue('BBIT')
    expect(within(group('Course history')).queryByText('Saved')).not.toBeInTheDocument()

    await save('Save course history')
    expect(await within(group('Course history')).findByText('Saved')).toBeInTheDocument()
    expect(bodyOf(fetchMock, 2).declaredSkills).toEqual(['SQL'])
    expect(bodyOf(fetchMock, 2).courseHistory).toEqual({ programme: 'BBIT', courses: [] })
    // an edit takes the word back
    await addTo('Course history', 'Add a course name', 'Databases')
    expect(within(group('Course history')).queryByText('Saved')).not.toBeInTheDocument()
  })

  it('saves a partial profile: only a tick, nothing else', async () => {
    const fetchMock = open(respond(200, EMPTY_PROFILE), respond(200, { ...EMPTY_PROFILE, personalConstraints: ['avoid-exam'] }))
    await screen.findByRole('heading', { name: 'Your profile' })
    await userEvent.click(screen.getByLabelText(ROUTE_PREFERENCES[1].label))
    await save('Save preferences')
    expect(await within(group('Personal constraints')).findByText('Saved')).toBeInTheDocument()
    expect(bodyOf(fetchMock, 1)).toEqual({
      declaredSkills: [],
      interests: [],
      courseHistory: { programme: '', courses: [] },
      personalConstraints: ['avoid-exam'],
      aspiration: '',
    })
  })

  it('shows the note about what the student enjoys with its consent sentence, saves it, and sends an emptied one as empty (Decision 73)', async () => {
    const fetchMock = open(
      respond(200, { ...EMPTY_PROFILE, aspiration: 'I love wildlife' }),
      respond(200, { ...EMPTY_PROFILE, aspiration: 'I love wildlife and data' }),
      respond(200, EMPTY_PROFILE),
    )
    await screen.findByRole('heading', { name: 'Your profile' })
    const box = screen.getByLabelText(ASPIRATION_TITLE)
    expect(box).toHaveValue('I love wildlife')
    expect(screen.getByText(ASPIRATION_CONSENT)).toBeInTheDocument()
    expect(screen.getByText(new RegExp(`Up to ${LIMITS.maxAspirationLength} characters`))).toBeInTheDocument()

    await userEvent.type(box, ' and data')
    await save('Save what you enjoy')
    expect(await screen.findByText('Saved')).toBeInTheDocument()
    expect(bodyOf(fetchMock, 1).aspiration).toBe('I love wildlife and data')

    await userEvent.clear(screen.getByLabelText(ASPIRATION_TITLE))
    await save('Save what you enjoy')
    await screen.findByText('Saved')
    expect(bodyOf(fetchMock, 2).aspiration).toBe('')
  })

  it("shows the server's message on a note over its cap and keeps what was typed", async () => {
    open(respond(200, EMPTY_PROFILE), problem([{ field: 'aspiration', message: `at most ${LIMITS.maxAspirationLength} characters` }]))
    await screen.findByRole('heading', { name: 'Your profile' })
    await userEvent.type(screen.getByLabelText(ASPIRATION_TITLE), 'wildlife')
    await save('Save what you enjoy')
    expect(await screen.findByText(`at most ${LIMITS.maxAspirationLength} characters`)).toBeInTheDocument()
    expect(screen.getByLabelText(ASPIRATION_TITLE)).toHaveValue('wildlife')
  })

  it('shows the server\'s message on the exact entry that broke its cap, saves nothing, and keeps the draft', async () => {
    const tooLong = 'x'.repeat(LIMITS.maxSkillLength + 1)
    open(
      respond(200, EMPTY_PROFILE),
      problem([{ field: 'declaredSkills[1]', message: `at most ${LIMITS.maxSkillLength} characters` }]),
    )
    await screen.findByRole('heading', { name: 'Your profile' })
    await addTo('Declared skills', 'Add a skill', 'SQL')
    await addTo('Declared skills', 'Add a skill', tooLong)
    await save('Save skills')
    expect(await screen.findByText(`“${'x'.repeat(30)}…”: at most 30 characters`)).toBeInTheDocument()
    expect(screen.queryByText('Saved')).not.toBeInTheDocument()
    expect(within(group('Declared skills')).getAllByRole('listitem')).toHaveLength(2) // nothing lost
    expect(screen.queryByRole('alert')).not.toBeInTheDocument()
  })

  it.each([
    ['declaredSkills', 'Declared skills', 'at most 8 entries'],
    ['interests', 'Interests', 'at most 5 entries'],
    ['courseHistory.courses', 'Course history', 'at most 6 entries'],
  ])('shows the server\'s count message for %s under its own group only', async (field, groupName, message) => {
    open(respond(200, EMPTY_PROFILE), problem([{ field, message }]))
    await screen.findByRole('heading', { name: 'Your profile' })
    await save()
    expect(within(group(groupName)).getByText(message)).toBeInTheDocument()
    expect(screen.getAllByText(message)).toHaveLength(1)
  })

  it('shows a programme that is too long under the programme box, as the server said it', async () => {
    open(respond(200, EMPTY_PROFILE), problem([{ field: 'courseHistory.programme', message: 'at most 80 characters' }]))
    await screen.findByRole('heading', { name: 'Your profile' })
    await userEvent.type(screen.getByLabelText('Programme'), 'p'.repeat(81))
    await save('Save course history')
    expect(await screen.findByText('at most 80 characters')).toBeInTheDocument()
    expect(screen.getByLabelText('Programme')).toHaveAttribute('aria-invalid', 'true')
    expect(screen.getByLabelText('Programme')).toHaveValue('p'.repeat(81))
  })

  it('reports several fields at once, each under its own group', async () => {
    open(
      respond(200, EMPTY_PROFILE),
      problem([
        { field: 'declaredSkills[0]', message: 'must not be empty' },
        { field: 'interests', message: 'at most 5 entries' },
        { field: 'courseHistory.courses[0]', message: 'at most 40 characters' },
      ]),
    )
    await screen.findByRole('heading', { name: 'Your profile' })
    await save('Save skills')
    expect(await within(group('Declared skills')).findByText(/must not be empty/)).toBeInTheDocument()
    expect(within(group('Interests')).getByText('at most 5 entries')).toBeInTheDocument()
    expect(within(group('Course history')).getByText(/at most 40 characters/)).toBeInTheDocument()
  })

  it('takes back an error once its group is edited, and shows a field the screen has no place for', async () => {
    open(
      respond(200, EMPTY_PROFILE),
      problem([
        { field: 'interests', message: 'at most 5 entries' },
        { field: 'somethingElse', message: 'is not allowed' },
      ]),
    )
    await screen.findByRole('heading', { name: 'Your profile' })
    await save('Save interests')
    expect(await screen.findByText('somethingElse: is not allowed')).toBeInTheDocument()
    await addTo('Interests', 'Add an interest', 'Teaching others')
    expect(within(group('Interests')).queryByText('at most 5 entries')).not.toBeInTheDocument()
  })

  it('persists the ticks: a saved tick comes back checked after a reload', async () => {
    open(respond(200, { ...EMPTY_PROFILE, personalConstraints: ['avoid-internship', 'avoid-exam'] }))
    await screen.findByRole('heading', { name: 'Your profile' })
    for (const preference of ROUTE_PREFERENCES) {
      expect(screen.getByLabelText(preference.label)).toBeChecked()
    }
  })

  it('says so when the profile cannot be loaded, and offers another try', async () => {
    open(respond(500, { status: 500, detail: 'Something went wrong. Please try again.' }), respond(200, EMPTY_PROFILE))
    expect(await screen.findByRole('alert')).toHaveTextContent('Something went wrong. Please try again.')
    await userEvent.click(screen.getByRole('button', { name: 'Try again' }))
    expect(await screen.findByRole('heading', { name: 'Your profile' })).toBeInTheDocument()
  })

  it('returns to sign-in if the session has ended while the profile loads', async () => {
    open(respond(401, { status: 401, detail: 'A valid sign-in is required.' }))
    expect(await screen.findByRole('heading', { name: 'Sign in' })).toBeInTheDocument()
    expect(screen.getByRole('status')).toHaveTextContent('Your session has ended. Sign in again.')
  })
})

describe('sign out of all devices (Decision 100(b))', () => {
  it('asks once in the page, ends every sign-in through the server, and lands on the sign-in page', async () => {
    const fetchMock = open(respond(200, EMPTY_PROFILE), respond(204))
    await screen.findByRole('heading', { name: 'Your profile' })
    const panel = screen.getByRole('region', { name: 'Signed-in devices' })

    await userEvent.click(within(panel).getByRole('button', { name: 'Sign out of all devices' }))
    expect(within(panel).getByText('This ends every sign-in, on this device too. Your data stays as it is.')).toBeInTheDocument()
    await userEvent.click(within(panel).getByRole('button', { name: 'Cancel' }))
    expect(fetchMock).toHaveBeenCalledTimes(1)

    await userEvent.click(within(panel).getByRole('button', { name: 'Sign out of all devices' }))
    await userEvent.click(within(panel).getByRole('button', { name: 'Sign out everywhere' }))
    expect(await screen.findByRole('heading', { name: 'Sign in' })).toBeInTheDocument()
    expect(screen.getByRole('status')).toHaveTextContent('You are signed out on every device. Sign in again to carry on.')
    const [url, init] = fetchMock.mock.calls[1]
    expect(url).toBe('/api/account/sign-out-everywhere')
    expect(init.method).toBe('POST')
    expect(JSON.stringify([{ ...window.localStorage }, { ...window.sessionStorage }])).not.toContain('accessToken')
  })

  it('says why when the server cannot be reached, and stays signed in', async () => {
    open(respond(200, EMPTY_PROFILE), respond(500, { status: 500, detail: 'Something went wrong on our side.' }))
    await screen.findByRole('heading', { name: 'Your profile' })
    const panel = screen.getByRole('region', { name: 'Signed-in devices' })
    await userEvent.click(within(panel).getByRole('button', { name: 'Sign out of all devices' }))
    await userEvent.click(within(panel).getByRole('button', { name: 'Sign out everywhere' }))
    expect(await within(panel).findByRole('alert')).toHaveTextContent('Something went wrong on our side.')
    expect(screen.getByRole('heading', { name: 'Your profile' })).toBeInTheDocument()
  })
})
