import { render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter } from 'react-router'
import { afterEach, describe, expect, it } from 'vitest'

import {
  APPLIED_TEXT,
  DATASETS_INTRO,
  IMPORTING,
  IMPORT_BUTTON,
  NOTHING_LOADED,
  NO_CHANGE_TEXT,
  RECOMMENDER_NOT_REFRESHED,
  RECOMMENDER_REFRESHED,
  REFUSED_TEXT,
} from '../adminText.js'
import { App } from '../App.jsx'
import { saveSession } from '../auth/session.js'
import { NETWORK_MESSAGE } from '../errors.js'
import { deferred, reply, stubApi } from '../test/helpers.js'

const future = new Date(Date.now() + 60 * 60 * 1000).toISOString()

const STATUS = 'GET /api/admin/datasets'
const IMPORT = 'POST /api/admin/datasets/import'

const loaded = {
  careers: { loadedVersion: '0.2.0', active: 18, retired: 0, repositoryVersion: '0.2.0' },
  knowledgeBase: { loadedVersion: '0.3.3', documents: 63, passages: 333, repositoryVersion: '0.3.3' },
}
const empty = {
  careers: { loadedVersion: null, active: 0, retired: 0, repositoryVersion: '0.2.0' },
  knowledgeBase: { loadedVersion: null, documents: 0, passages: 0, repositoryVersion: '0.3.3' },
}

/** A report as the server sends it; a test overrides what it is about. */
function report(outcome, extra = {}) {
  return {
    outcome,
    careers: { versionBefore: '0.2.0', versionAfter: '0.2.0', active: 18, retired: 0, added: [], updated: {}, retiredNow: [] },
    knowledgeBase: {
      versionBefore: '0.3.3',
      versionAfter: '0.3.3',
      documents: 63,
      passages: 333,
      documentsAdded: [],
      documentsRemoved: [],
      documentsChanged: [],
    },
    errors: [],
    warnings: [],
    recommenderRefreshed: null,
    ...extra,
  }
}

let api

function open(routes) {
  saveSession({ accessToken: 'token-admin', expiresAt: future, role: 'ADMINISTRATOR' }, false)
  api = stubApi(routes)
  return render(
    <MemoryRouter initialEntries={['/admin/careers']}>
      <App />
    </MemoryRouter>,
  )
}

const ok = (body) => reply(200, body)

afterEach(() => {
  expect(api.unexpected, 'the screen asked for nothing it should not').toEqual([])
})

async function ready() {
  await screen.findByRole('heading', { level: 1, name: 'Careers and knowledge base' })
  await screen.findByRole('region', { name: 'Careers dataset' })
}

const block = (name) => within(screen.getByRole('region', { name }))

describe('the careers data and knowledge base screen (FR-07, FR-08; AS4): what is loaded', () => {
  it('shows the loaded and repository versions and the counts of both halves', async () => {
    open({ [STATUS]: ok(loaded) })
    await ready()

    expect(screen.getByText(DATASETS_INTRO)).toBeInTheDocument()
    expect(block('Careers dataset').getByText('Loaded version').nextSibling).toHaveTextContent('0.2.0')
    expect(block('Careers dataset').getByText('Active careers').nextSibling).toHaveTextContent('18')
    expect(block('Careers dataset').getByText('Retired careers').nextSibling).toHaveTextContent('0')
    expect(block('Careers dataset').getByText('Repository copy version').nextSibling).toHaveTextContent('0.2.0')
    expect(block('Knowledge base').getByText('Loaded version').nextSibling).toHaveTextContent('0.3.3')
    expect(block('Knowledge base').getByText('Documents').nextSibling).toHaveTextContent('63')
    expect(block('Knowledge base').getByText('Passages').nextSibling).toHaveTextContent('333')
    expect(block('Knowledge base').getByText('Repository copy version').nextSibling).toHaveTextContent('0.3.3')
    expect(api.count(STATUS)).toBe(1)
  })

  it('says so when nothing is loaded yet, beside the version the repository holds', async () => {
    open({ [STATUS]: ok(empty) })
    await ready()

    expect(block('Careers dataset').getByText('Loaded version').nextSibling).toHaveTextContent(NOTHING_LOADED)
    expect(block('Knowledge base').getByText('Loaded version').nextSibling).toHaveTextContent(NOTHING_LOADED)
    expect(block('Careers dataset').getByText('Repository copy version').nextSibling).toHaveTextContent('0.2.0')
  })

  it('shows the server\'s reason and a way to try again when the versions cannot be read', async () => {
    const user = userEvent.setup()
    open({ [STATUS]: [reply(500, { detail: 'Something went wrong. Please try again.' }), ok(loaded)] })

    expect(await screen.findByRole('alert')).toHaveTextContent('Something went wrong. Please try again.')
    await user.click(screen.getByRole('button', { name: 'Try again' }))

    expect(await screen.findByRole('region', { name: 'Careers dataset' })).toBeInTheDocument()
    expect(api.count(STATUS)).toBe(2)
  })
})

describe('the careers data and knowledge base screen: nothing to edit (Decision 54(b))', () => {
  it('has one action, to re-import, and no field, file chooser, selector or other control', async () => {
    open({ [STATUS]: ok(loaded) })
    await ready()

    const main = screen.getByRole('main')
    expect(within(main).getAllByRole('button').map((button) => button.textContent)).toEqual([IMPORT_BUTTON])
    expect(main.querySelectorAll('input, textarea, select, [contenteditable], [type="file"]')).toHaveLength(0)
    // the only links are the two halves of Content (the switch at the top), never a way to change a record
    expect(within(main).getAllByRole('link').map((link) => link.textContent)).toEqual(['What students need', 'Careers and knowledge base'])
    expect(main.textContent).not.toMatch(/upload|\bedit\b|delete|\bsave\b|rename|choose a version|download|schedule/i)
  })

  it('never offers to change a record or a document in the browser, whatever the report says', async () => {
    const user = userEvent.setup()
    open({ [STATUS]: ok(loaded), [IMPORT]: ok(report('REFUSED', { errors: [{ part: 'careers', record: 'C001', field: 'title', message: 'is wrong' }] })) })
    await ready()
    await user.click(screen.getByRole('button', { name: IMPORT_BUTTON }))
    await screen.findByText(REFUSED_TEXT)

    const main = screen.getByRole('main')
    expect(within(main).getAllByRole('button').map((button) => button.textContent)).toEqual([IMPORT_BUTTON])
    expect(main.querySelectorAll('input, textarea, select, [type="file"]')).toHaveLength(0)
  })
})

describe('the careers data and knowledge base screen: re-importing', () => {
  it('runs one import when the button is pressed, shows that it is working, and reads what is loaded again', async () => {
    const user = userEvent.setup()
    const held = deferred()
    open({ [STATUS]: ok(loaded), [IMPORT]: () => held.promise })
    await ready()

    await user.click(screen.getByRole('button', { name: IMPORT_BUTTON }))

    expect(await screen.findByRole('status')).toHaveTextContent(IMPORTING)
    expect(screen.getByRole('button', { name: IMPORT_BUTTON })).toBeDisabled()
    expect(api.count(IMPORT)).toBe(1)

    held.resolve(ok(report('NO_CHANGE')))
    expect(await screen.findByText(NO_CHANGE_TEXT)).toBeInTheDocument()
    expect(screen.queryByText(IMPORTING)).not.toBeInTheDocument()
    expect(screen.getByRole('button', { name: IMPORT_BUTTON })).toBeEnabled()
    expect(api.count(STATUS)).toBe(2)
    expect(api.count(IMPORT)).toBe(1)
  })

  it('shows a good copy\'s report with the counts unchanged', async () => {
    const user = userEvent.setup()
    open({ [STATUS]: ok(loaded), [IMPORT]: ok(report('NO_CHANGE')) })
    await ready()

    await user.click(screen.getByRole('button', { name: IMPORT_BUTTON }))

    expect(await screen.findByText(NO_CHANGE_TEXT)).toBeInTheDocument()
    expect(block('Careers dataset').getByText('Active careers').nextSibling).toHaveTextContent('18')
    expect(block('Knowledge base').getByText('Passages').nextSibling).toHaveTextContent('333')
    expect(screen.queryByText(REFUSED_TEXT)).not.toBeInTheDocument()
  })

  it('reports an applied import by record and field name: versions, additions, updates, retirements, documents', async () => {
    const user = userEvent.setup()
    const applied = report('APPLIED', {
      careers: {
        versionBefore: '0.2.0',
        versionAfter: '0.2.1',
        active: 17,
        retired: 1,
        added: ['C019'],
        updated: { C003: ['description', 'entry_routes'], C017: ['status'] },
        retiredNow: ['C017'],
      },
      knowledgeBase: {
        versionBefore: '0.3.3',
        versionAfter: '0.3.4',
        documents: 63,
        passages: 340,
        documentsAdded: ['new-document'],
        documentsRemoved: ['profile-c017'],
        documentsChanged: ['cv-content'],
      },
      recommenderRefreshed: true,
    })
    open({ [STATUS]: [ok(loaded), ok({ ...loaded, careers: { ...loaded.careers, loadedVersion: '0.2.1', active: 17, retired: 1 } })], [IMPORT]: ok(applied) })
    await ready()

    await user.click(screen.getByRole('button', { name: IMPORT_BUTTON }))

    expect(await screen.findByText(APPLIED_TEXT)).toBeInTheDocument()
    expect(screen.getByRole('region', { name: 'Careers dataset changes' })).toBeInTheDocument()
    expect(screen.getByRole('region', { name: 'Knowledge base changes' })).toBeInTheDocument()
    const lines = screen.getAllByRole('listitem').map((item) => item.textContent)
    expect(lines).toContain('0.2.0 → 0.2.1: 17 active, 1 retired.')
    expect(lines).toContain('Added: C019.')
    expect(lines).toContain('Updated: C003 (description, entry_routes); C017 (status).')
    expect(lines).toContain('Retired: C017.')
    expect(lines).toContain('0.3.3 → 0.3.4: 63 documents, 340 passages.')
    expect(lines).toContain('Documents added: new-document.')
    expect(lines).toContain('Documents removed: profile-c017.')
    expect(lines).toContain('Documents changed: cv-content.')
    expect(screen.getByText(RECOMMENDER_REFRESHED)).toBeInTheDocument()
    // What is loaded was read again, and now shows the new version.
    expect(await within(screen.getByRole('region', { name: 'Careers dataset' })).findByText('0.2.1')).toBeInTheDocument()
  })

  it('says plainly when the recommender could not be refreshed after a valid import', async () => {
    const user = userEvent.setup()
    open({ [STATUS]: ok(loaded), [IMPORT]: ok(report('APPLIED', { recommenderRefreshed: false })) })
    await ready()

    await user.click(screen.getByRole('button', { name: IMPORT_BUTTON }))

    expect(await screen.findByRole('alert')).toHaveTextContent(RECOMMENDER_NOT_REFRESHED)
    expect(screen.getByText(APPLIED_TEXT)).toBeInTheDocument()
  })

  it('says nothing about the recommender when the careers did not change', async () => {
    const user = userEvent.setup()
    open({ [STATUS]: ok(loaded), [IMPORT]: ok(report('APPLIED', { recommenderRefreshed: null })) })
    await ready()

    await user.click(screen.getByRole('button', { name: IMPORT_BUTTON }))

    await screen.findByText(APPLIED_TEXT)
    expect(screen.queryByText(RECOMMENDER_REFRESHED)).not.toBeInTheDocument()
    expect(screen.queryByText(RECOMMENDER_NOT_REFRESHED)).not.toBeInTheDocument()
  })

  it('refuses a bad copy: says nothing was changed and lists every finding with its record and field', async () => {
    const user = userEvent.setup()
    const errors = [
      { part: 'careers', record: 'careers.csv line 5 (C903)', field: 'description', message: 'description is 106 chars, cap is 60' },
      { part: 'careers', record: 'C904', field: 'route_exam', message: 'route_exam is false but entry_routes names the step' },
      { part: 'knowledgeBase', record: 'cv-content', field: 'file', message: 'is registered but has no file cv-content.md' },
      { part: 'copy', record: 'curation-rules.json', field: '', message: 'the copy cannot be read as a dataset (JsonNodeException)' },
    ]
    open({ [STATUS]: ok(loaded), [IMPORT]: ok(report('REFUSED', { errors, warnings: [{ part: 'careers', record: 'family 14', field: '', message: 'family 14 has 2 career(s); the floor is 3' }] })) })
    await ready()

    await user.click(screen.getByRole('button', { name: IMPORT_BUTTON }))

    expect(await screen.findByText(REFUSED_TEXT)).toBeInTheDocument()
    const found = within(screen.getByRole('region', { name: 'Errors' })).getAllByRole('listitem').map((item) => item.textContent)
    expect(found).toEqual([
      'Careers dataset: careers.csv line 5 (C903) / description: description is 106 chars, cap is 60',
      'Careers dataset: C904 / route_exam: route_exam is false but entry_routes names the step',
      'Knowledge base: cv-content / file: is registered but has no file cv-content.md',
      'The copy: curation-rules.json: the copy cannot be read as a dataset (JsonNodeException)',
    ])
    expect(within(screen.getByRole('region', { name: 'Warnings' })).getAllByRole('listitem')).toHaveLength(1)
    expect(screen.queryByText(APPLIED_TEXT)).not.toBeInTheDocument()
  })

  it('shows the server\'s own words when an import is already running, and when the model server is down', async () => {
    const user = userEvent.setup()
    const running = 'An import is already running. Nothing was changed.'
    const down = 'The model server is not available, so the knowledge base could not be embedded. Nothing was changed.'
    open({ [STATUS]: ok(loaded), [IMPORT]: [reply(409, { detail: running }), reply(503, { detail: down })] })
    await ready()

    await user.click(screen.getByRole('button', { name: IMPORT_BUTTON }))
    expect(await screen.findByRole('alert')).toHaveTextContent(running)
    expect(screen.queryByText(REFUSED_TEXT)).not.toBeInTheDocument()

    await user.click(screen.getByRole('button', { name: IMPORT_BUTTON }))
    expect(await screen.findByText(down)).toBeInTheDocument()
    expect(screen.queryByText(running)).not.toBeInTheDocument()
  })

  it('says so when the platform cannot be reached, and lets the administrator press the button again', async () => {
    const user = userEvent.setup()
    open({ [STATUS]: ok(loaded), [IMPORT]: () => Promise.reject(new Error('offline')) })
    await ready()

    await user.click(screen.getByRole('button', { name: IMPORT_BUTTON }))

    expect(await screen.findByRole('alert')).toHaveTextContent(NETWORK_MESSAGE)
    expect(screen.getByRole('button', { name: IMPORT_BUTTON })).toBeEnabled()
  })

  it('takes the previous report away when a new import starts', async () => {
    const user = userEvent.setup()
    const held = deferred()
    open({ [STATUS]: ok(loaded), [IMPORT]: [ok(report('NO_CHANGE')), () => held.promise] })
    await ready()
    await user.click(screen.getByRole('button', { name: IMPORT_BUTTON }))
    await screen.findByText(NO_CHANGE_TEXT)

    await user.click(screen.getByRole('button', { name: IMPORT_BUTTON }))

    expect(await screen.findByText(IMPORTING)).toBeInTheDocument()
    expect(screen.queryByText(NO_CHANGE_TEXT)).not.toBeInTheDocument()
    held.resolve(ok(report('NO_CHANGE')))
    await screen.findByText(NO_CHANGE_TEXT)
  })

  it('can be pressed from the keyboard alone', async () => {
    const user = userEvent.setup()
    open({ [STATUS]: ok(loaded), [IMPORT]: ok(report('NO_CHANGE')) })
    await ready()

    screen.getByRole('button', { name: IMPORT_BUTTON }).focus()
    await user.keyboard('{Enter}')

    expect(await screen.findByText(NO_CHANGE_TEXT)).toBeInTheDocument()
    expect(api.count(IMPORT)).toBe(1)
  })
})
