import { render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter } from 'react-router'
import { describe, expect, it, vi } from 'vitest'

import { App } from '../App.jsx'
import { ASPIRATION_CONSENT, ASPIRATION_TITLE } from '../aspiration.js'
import { saveSession } from '../auth/session.js'
import { PROFILE_LIMITS as LIMITS } from '../profileLimits.js'
import { PROFILE_NOTICE, ROUTE_PREFERENCES } from '../routePreferences.js'
import { bodyOf, respond, stubFetch } from '../test/helpers.js'

// the pause before the profile saves itself, shortened so the tests do not wait for it (T-21)
vi.mock('../drafts.js', async (original) => ({ ...(await original()), AUTOSAVE_MS: 400 }))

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

function open(path, ...responses) {
  saveSession({ accessToken: 't', expiresAt: future, role: 'STUDENT' }, false)
  const fetchMock = stubFetch(...responses)
  render(
    <MemoryRouter initialEntries={[path]}>
      <App />
    </MemoryRouter>,
  )
  return fetchMock
}

const group = (name) => screen.getByRole('region', { name })
// there is no Save: the profile saves itself a moment after the last change (T-21)
const problem = (errors) => respond(400, { status: 400, detail: 'One or more fields are invalid.', errors })

async function addTo(name, label, text) {
  await userEvent.type(within(group(name)).getByLabelText(label), text)
  await userEvent.click(within(group(name)).getByRole('button', { name: 'Add' }))
}

const ABOUT = '/you/about'
const LIMITS_PATH = '/you/limits'
const WORK = '/you/work'

describe('the profile screens (FR-02, UC-02; Figure 4.15; the redesign, phase 3)', () => {
  it('shows the four groups, the hints with the API caps, and the notice from the rule file', async () => {
    open(ABOUT, respond(200, EMPTY_PROFILE))
    await screen.findByLabelText('Programme')
    expect(screen.getByRole('heading', { level: 1, name: 'Skills, interests, courses' })).toBeInTheDocument()
    // the groups open one at a time, each with its count
    for (const name of ['Skills', 'Interests', 'Courses']) {
      expect(screen.getByRole('heading', { name })).toBeInTheDocument()
    }
    expect(screen.getByText(`One skill per entry, up to ${LIMITS.maxSkillLength} characters. Up to ${LIMITS.maxSkills} skills.`)).toBeInTheDocument()
    expect(screen.getByText(`One interest per entry, up to ${LIMITS.maxInterestLength} characters. Up to ${LIMITS.maxInterests} interests.`)).toBeInTheDocument()
    expect(screen.getByText(`Needed for recommendations. Up to ${LIMITS.maxProgrammeLength} characters.`)).toBeInTheDocument()
    expect(screen.getByText(`Optional, up to ${LIMITS.maxCourseLength} characters each. Up to ${LIMITS.maxCourses} courses.`)).toBeInTheDocument()
    // Figure 4.15 draws "2-40 characters"; the API has no minimum length, so the screen states none.
    expect(document.body.textContent).not.toMatch(/\d\s*[-–]\s*\d+ characters/)
  })

  it('shows what is saved: entries, the programme, and the counts', async () => {
    open(ABOUT, respond(200, SAVED_PROFILE))
    await screen.findByLabelText('Programme')
    for (const summary of document.querySelectorAll('details')) {
      summary.open = true
    }
    expect(within(group('Skills')).getByText('SQL')).toBeInTheDocument()
    expect(within(group('Skills')).getByText('Excel dashboards')).toBeInTheDocument()
    expect(within(group('Interests')).getByText('Working with numbers')).toBeInTheDocument()
    expect(screen.getByLabelText('Programme')).toHaveValue('BBIT')
    expect(within(group('Courses')).getByText('Databases')).toBeInTheDocument()
    expect(screen.getByRole('heading', { name: 'Skills' }).closest('summary')).toHaveTextContent('2')
  })

  it('shows the ticks that are saved, and the notice from the rule file', async () => {
    open(LIMITS_PATH, respond(200, SAVED_PROFILE))
    await screen.findByRole('region', { name: 'Limits on your plans' })
    expect(screen.getByLabelText(ROUTE_PREFERENCES[0].label)).toBeChecked()
    expect(screen.getByLabelText(ROUTE_PREFERENCES[1].label)).not.toBeChecked()
    expect(screen.getByText(PROFILE_NOTICE)).toBeInTheDocument()
  })

  it('has only the two ticks for constraints: no text field for them and no grade or mark field anywhere', async () => {
    open(LIMITS_PATH, respond(200, EMPTY_PROFILE))
    await screen.findByRole('region', { name: 'Limits on your plans' })
    expect(within(group('Limits on your plans')).queryAllByRole('textbox')).toHaveLength(0)
    expect(within(group('Limits on your plans')).getAllByRole('checkbox')).toHaveLength(2)
    expect(screen.queryByLabelText(/grade|mark|score|gpa/i)).not.toBeInTheDocument()
    expect(document.body.textContent).not.toMatch(/\b(grades?|marks?|gpa)\b/i)
  })

  it('adds entries with the button or Enter and ignores a blank one', async () => {
    open(ABOUT, respond(200, EMPTY_PROFILE))
    await screen.findByLabelText('Programme')
    await addTo('Skills', 'Add a skill', 'Python basics')
    await userEvent.type(within(group('Skills')).getByLabelText('Add a skill'), 'Report writing{Enter}')
    await addTo('Skills', 'Add a skill', '   ')
    const chips = within(group('Skills')).getAllByRole('listitem').map((item) => item.textContent)
    expect(chips).toEqual(['Python basics', 'Report writing'])
    expect(within(group('Skills')).getByLabelText('Add a skill')).toHaveValue('')
  })

  it('removes an entry', async () => {
    open(ABOUT, respond(200, SAVED_PROFILE))
    await screen.findByLabelText('Programme')
    await userEvent.click(screen.getByRole('button', { name: 'Remove SQL' }))
    expect(within(group('Skills')).queryByText('SQL')).not.toBeInTheDocument()
    expect(within(group('Skills')).getByText('Excel dashboards')).toBeInTheDocument()
  })

  it('has no Save button: the whole profile saves itself a moment after the last change, and says Saved under the section last changed', async () => {
    const fetchMock = open(ABOUT, 
      respond(200, EMPTY_PROFILE),
      respond(200, { ...EMPTY_PROFILE, declaredSkills: ['SQL'], courseHistory: { programme: 'BBIT', courses: [] } }),
    )
    await screen.findByLabelText('Programme')
    expect(screen.queryByRole('button', { name: /^Save/ })).not.toBeInTheDocument()
    await addTo('Skills', 'Add a skill', 'SQL')
    await userEvent.type(screen.getByLabelText('Programme'), 'BBIT')
    expect(screen.queryByText('Saved')).not.toBeInTheDocument()
    expect(await screen.findByText('Saved')).toBeInTheDocument()
    // one request, with both changes: the existing PUT takes the whole profile
    expect(fetchMock.mock.calls).toHaveLength(2)
    const [url, init] = fetchMock.mock.calls[1]
    expect(url).toBe('/api/profile')
    expect(init.method).toBe('PUT')
    expect(bodyOf(fetchMock, 1)).toEqual({
      declaredSkills: ['SQL'],
      interests: [],
      courseHistory: { programme: 'BBIT', courses: [] },
      personalConstraints: [],
      aspiration: '',
    })
    // an edit takes the word back
    await addTo('Courses', 'Add a course name', 'Databases')
    expect(screen.queryByText('Saved')).not.toBeInTheDocument()
  })

  it('saves a partial profile: only a tick, nothing else', async () => {
    const fetchMock = open(LIMITS_PATH, respond(200, EMPTY_PROFILE), respond(200, { ...EMPTY_PROFILE, personalConstraints: ['avoid-exam'] }))
    await screen.findByRole('region', { name: 'Limits on your plans' })
    await userEvent.click(screen.getByLabelText(ROUTE_PREFERENCES[1].label))
    expect(await screen.findByText('Saved')).toBeInTheDocument()
    expect(bodyOf(fetchMock, 1)).toEqual({
      declaredSkills: [],
      interests: [],
      courseHistory: { programme: '', courses: [] },
      personalConstraints: ['avoid-exam'],
      aspiration: '',
    })
  })

  it('shows the note about what the student enjoys with its consent sentence, saves it, and sends an emptied one as empty (Decision 73)', async () => {
    const fetchMock = open(WORK, 
      respond(200, { ...EMPTY_PROFILE, aspiration: 'I love wildlife' }),
      respond(200, { ...EMPTY_PROFILE, aspiration: 'I love wildlife and data' }),
      respond(200, EMPTY_PROFILE),
    )
    await screen.findByLabelText(ASPIRATION_TITLE)
    const box = screen.getByLabelText(ASPIRATION_TITLE)
    expect(box).toHaveValue('I love wildlife')
    expect(screen.getByText(ASPIRATION_CONSENT)).toBeInTheDocument()
    expect(screen.getByText(new RegExp(`Up to ${LIMITS.maxAspirationLength} characters`))).toBeInTheDocument()

    await userEvent.type(box, ' and data')
    expect(await screen.findByText('Saved')).toBeInTheDocument()
    expect(bodyOf(fetchMock, 1).aspiration).toBe('I love wildlife and data')

    await userEvent.clear(screen.getByLabelText(ASPIRATION_TITLE))
    await waitFor(() => expect(fetchMock.mock.calls).toHaveLength(3))
    expect(bodyOf(fetchMock, 2).aspiration).toBe('')
  })

  it("shows the server's message on a note over its cap and keeps what was typed", async () => {
    open(WORK, respond(200, EMPTY_PROFILE), problem([{ field: 'aspiration', message: `at most ${LIMITS.maxAspirationLength} characters` }]))
    await screen.findByLabelText(ASPIRATION_TITLE)
    await userEvent.type(screen.getByLabelText(ASPIRATION_TITLE), 'wildlife')
    expect(await screen.findByText(`at most ${LIMITS.maxAspirationLength} characters`)).toBeInTheDocument()
    expect(screen.getByLabelText(ASPIRATION_TITLE)).toHaveValue('wildlife')
  })

  it('shows the server\'s message on the exact entry that broke its cap, saves nothing, and keeps the draft', async () => {
    const tooLong = 'x'.repeat(LIMITS.maxSkillLength + 1)
    open(ABOUT, 
      respond(200, EMPTY_PROFILE),
      problem([{ field: 'declaredSkills[1]', message: `at most ${LIMITS.maxSkillLength} characters` }]),
    )
    await screen.findByLabelText('Programme')
    await addTo('Skills', 'Add a skill', 'SQL')
    await userEvent.click(within(group('Skills')).getByLabelText('Add a skill'))
    await userEvent.paste(tooLong) // pasted, so both entries are in before the profile saves itself
    await userEvent.click(within(group('Skills')).getByRole('button', { name: 'Add' }))
    expect(await screen.findByText(`“${'x'.repeat(30)}…”: at most ${LIMITS.maxSkillLength} characters`)).toBeInTheDocument()
    expect(screen.queryByText('Saved')).not.toBeInTheDocument()
    expect(within(group('Skills')).getAllByRole('listitem')).toHaveLength(2) // nothing lost
    expect(screen.queryByRole('alert')).not.toBeInTheDocument()
  })

  it.each([
    ['declaredSkills', 'Skills', 'at most 8 entries'],
    ['interests', 'Interests', 'at most 5 entries'],
    ['courseHistory.courses', 'Courses', 'at most 6 entries'],
  ])('shows the server\'s count message for %s under its own group only', async (field, groupName, message) => {
    open(ABOUT, respond(200, EMPTY_PROFILE), problem([{ field, message }]))
    await screen.findByLabelText('Programme')
    await addTo('Skills', 'Add a skill', 'SQL')
    expect(await within(group(groupName)).findByText(message)).toBeInTheDocument()
    expect(screen.getAllByText(message)).toHaveLength(1)
  })

  it('shows a programme that is too long under the programme box, as the server said it', async () => {
    open(ABOUT, respond(200, EMPTY_PROFILE), problem([{ field: 'courseHistory.programme', message: 'at most 80 characters' }]))
    await screen.findByLabelText('Programme')
    await userEvent.type(screen.getByLabelText('Programme'), 'p'.repeat(81))
    expect(await screen.findByText('at most 80 characters')).toBeInTheDocument()
    expect(screen.getByLabelText('Programme')).toHaveAttribute('aria-invalid', 'true')
    expect(screen.getByLabelText('Programme')).toHaveValue('p'.repeat(81))
  })

  it('reports several fields at once, each under its own group', async () => {
    open(ABOUT, 
      respond(200, EMPTY_PROFILE),
      problem([
        { field: 'declaredSkills[0]', message: 'must not be empty' },
        { field: 'interests', message: 'at most 5 entries' },
        { field: 'courseHistory.courses[0]', message: 'at most 40 characters' },
      ]),
    )
    await screen.findByLabelText('Programme')
    await addTo('Skills', 'Add a skill', 'SQL')
    expect(await within(group('Skills')).findByText(/must not be empty/)).toBeInTheDocument()
    expect(within(group('Interests')).getByText('at most 5 entries')).toBeInTheDocument()
    expect(within(group('Courses')).getByText(/at most 40 characters/)).toBeInTheDocument()
  })

  it('takes back an error once its group is edited, and shows a field the screen has no place for', async () => {
    open(ABOUT, 
      respond(200, EMPTY_PROFILE),
      problem([
        { field: 'interests', message: 'at most 5 entries' },
        { field: 'somethingElse', message: 'is not allowed' },
      ]),
    )
    await screen.findByLabelText('Programme')
    await addTo('Interests', 'Add an interest', 'Maths')
    expect(await screen.findByText('somethingElse: is not allowed')).toBeInTheDocument()
    await addTo('Interests', 'Add an interest', 'Teaching others')
    expect(within(group('Interests')).queryByText('at most 5 entries')).not.toBeInTheDocument()
  })

  it('persists the ticks: a saved tick comes back checked after a reload', async () => {
    open(LIMITS_PATH, respond(200, { ...EMPTY_PROFILE, personalConstraints: ['avoid-internship', 'avoid-exam'] }))
    await screen.findByRole('region', { name: 'Limits on your plans' })
    for (const preference of ROUTE_PREFERENCES) {
      expect(screen.getByLabelText(preference.label)).toBeChecked()
    }
  })

  it('says so when the profile cannot be loaded, and offers another try', async () => {
    open(ABOUT, respond(500, { status: 500, detail: 'Something went wrong. Please try again.' }), respond(200, EMPTY_PROFILE))
    expect(await screen.findByRole('alert')).toHaveTextContent('Something went wrong. Please try again.')
    await userEvent.click(screen.getByRole('button', { name: 'Try again' }))
    expect(await screen.findByRole('heading', { name: 'Skills, interests, courses' })).toBeInTheDocument()
  })

  it('returns to sign-in if the session has ended while the profile loads', async () => {
    open(ABOUT, respond(401, { status: 401, detail: 'A valid sign-in is required.' }))
    expect(await screen.findByRole('heading', { name: 'Sign in' })).toBeInTheDocument()
    expect(screen.getByRole('status')).toHaveTextContent('Your session has ended. Sign in again.')
  })
})

describe('the You hub (the redesign, phase 3)', () => {
  it('has the photo, the name, the programme and three short lists that open the focused screens', async () => {
    open('/you', respond(200, SAVED_PROFILE))
    expect(await screen.findByText('BBIT')).toBeInTheDocument()
    expect(screen.getByRole('heading', { level: 1, name: 'You' })).toBeInTheDocument()
    const links = (name) => screen.getByRole('link', { name: new RegExp(name) })
    expect(links('Skills, interests, courses')).toHaveAttribute('href', '/you/about')
    expect(links('The work I want')).toHaveAttribute('href', '/you/work')
    expect(links('Limits on your plans')).toHaveAttribute('href', '/you/limits')
    expect(links('Stories')).toHaveAttribute('href', '/you/stories')
    expect(links('My record')).toHaveAttribute('href', '/you/record')
    expect(links('Interest check')).toHaveAttribute('href', '/you/interests')
    expect(links('What I remember about you')).toHaveAttribute('href', '/settings/memory')
    expect(screen.getByText('SQL, Excel dashboards, Working with numbers')).toBeInTheDocument()
    // the memory panel no longer lives on this page
    expect(screen.queryByRole('region', { name: /Goals|Suggested/ })).not.toBeInTheDocument()
  })

  it('edits the name where it stands: Enter saves it, with the server\'s trimmed answer shown', async () => {
    saveSession({ accessToken: 't', expiresAt: future, role: 'STUDENT' }, false)
    const fetchMock = stubFetch(respond(200, SAVED_PROFILE), respond(200, { email: 'a@b.c', name: 'Amina Wanjiru', addressAs: 'FIRST_NAME' }))
    render(
      <MemoryRouter initialEntries={['/you']}>
        <App />
      </MemoryRouter>,
    )
    await userEvent.click(await screen.findByRole('button', { name: /Add your name/ }))
    await userEvent.type(screen.getByLabelText('Your name'), '  Amina Wanjiru {Enter}')
    expect(await screen.findByRole('button', { name: /Amina Wanjiru/ })).toBeInTheDocument()
    const put = fetchMock.mock.calls.find(([url, init]) => url === '/api/account/me' && init?.method === 'PUT')
    expect(JSON.parse(put[1].body)).toEqual({ name: 'Amina Wanjiru', addressAs: 'FIRST_NAME' })
  })

  it('opens a sheet from the photo that says it stays on the device', async () => {
    open('/you', respond(200, SAVED_PROFILE))
    await userEvent.click(await screen.findByRole('button', { name: 'Change your photo' }))
    const sheet = screen.getByRole('dialog', { name: 'Profile photo' })
    expect(within(sheet).getByText(/Kept on this device only/)).toBeInTheDocument()
    expect(within(sheet).queryByText('Remove photo')).not.toBeInTheDocument()
  })
})
