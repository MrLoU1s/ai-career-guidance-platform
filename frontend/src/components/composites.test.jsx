import { act, fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { useState } from 'react'
import { afterEach, describe, expect, it, vi } from 'vitest'

import { saveSession } from '../auth/session.js'
import { reply, stubApi } from '../test/helpers.js'
import { CareerPicker, PICKER } from './CareerPicker.jsx'
import { Drawer } from './Drawer.jsx'
import { FileUpload, UPLOAD } from './FileUpload.jsx'
import { OverflowMenu } from './OverflowMenu.jsx'
import { SegmentedControl, tabId } from './SegmentedControl.jsx'
import { ConfirmSheet } from './Sheet.jsx'
import { UNDO, UNDO_MS, UndoNotice, useUndo } from './UndoNotice.jsx'

// The composites of 8C.4's third layer (design-system.md §7 and §17): each in the states it ships, by what a student does with it.

afterEach(() => {
  vi.useRealTimers()
})

describe('the undo notice (T-11)', () => {
  function Notes({ commit = () => Promise.resolve(), onFailed = () => {} }) {
    const [notes] = useState(['Kilifi', 'Mombasa'])
    const undo = useUndo({ returnFocus: () => document.getElementById('heading') })
    return (
      <>
        <h2 id="heading" tabIndex={-1}>
          Notes
        </h2>
        <ul>
          {notes
            .filter((note) => !undo.hides(note))
            .map((note) => (
              <li key={note}>
                {note}
                <button type="button" onClick={() => undo.remove({ key: note, words: `${note} deleted.`, commit: () => commit(note), onFailed })}>
                  {`Delete ${note}`}
                </button>
              </li>
            ))}
        </ul>
        <UndoNotice undo={undo} />
      </>
    )
  }

  it('takes the item away at once, says so with Undo, and sends the request only when the five seconds run out', async () => {
    vi.useFakeTimers()
    const commit = vi.fn(() => Promise.resolve())
    render(<Notes commit={commit} />)

    fireEvent.click(screen.getByRole('button', { name: 'Delete Kilifi' }))
    expect(screen.queryByText('Kilifi')).not.toBeInTheDocument()
    expect(screen.getByRole('status')).toHaveTextContent('Kilifi deleted.')
    act(() => vi.advanceTimersByTime(UNDO_MS - 1))
    expect(commit).not.toHaveBeenCalled()
    await act(async () => vi.advanceTimersByTime(1))
    expect(commit).toHaveBeenCalledWith('Kilifi')
    expect(screen.queryByRole('button', { name: UNDO })).not.toBeInTheDocument()
    // a removal that succeeded stays away: the server no longer has it
    expect(screen.queryByText('Kilifi')).not.toBeInTheDocument()
  })

  it('is a dark pill: the trash, the words, and Undo as a round icon button with a ring that shows the time left (Decision 131)', () => {
    render(<Notes />)
    fireEvent.click(screen.getByRole('button', { name: 'Delete Kilifi' }))
    const pill = screen.getByRole('status').firstElementChild
    expect(pill.className).toContain('bg-toast')
    expect(pill.className).toContain('text-on-toast')
    const undo = within(pill).getByRole('button', { name: UNDO })
    // no word on it: the icon and the ring, with the name for assistive technology
    expect(undo).toHaveTextContent('')
    expect(undo.querySelector('circle.undo-time')).not.toBeNull()
  })

  it('brings the item back on Undo and sends nothing', async () => {
    vi.useFakeTimers()
    const commit = vi.fn(() => Promise.resolve())
    render(<Notes commit={commit} />)

    fireEvent.click(screen.getByRole('button', { name: 'Delete Kilifi' }))
    fireEvent.click(screen.getByRole('button', { name: UNDO }))
    await act(async () => vi.advanceTimersByTime(UNDO_MS * 2))

    expect(screen.getByText('Kilifi')).toBeInTheDocument()
    expect(commit).not.toHaveBeenCalled()
  })

  it('sends the first at once when a second deletion replaces the notice, and stops the time while a pointer rests on it', async () => {
    vi.useFakeTimers()
    const commit = vi.fn(() => Promise.resolve())
    render(<Notes commit={commit} />)

    fireEvent.click(screen.getByRole('button', { name: 'Delete Kilifi' }))
    fireEvent.click(screen.getByRole('button', { name: 'Delete Mombasa' }))
    await act(async () => {})
    expect(commit).toHaveBeenCalledTimes(1)
    expect(commit).toHaveBeenLastCalledWith('Kilifi')
    expect(screen.getByRole('status')).toHaveTextContent('Mombasa deleted.')

    fireEvent.pointerEnter(screen.getByRole('button', { name: UNDO }).parentElement)
    await act(async () => vi.advanceTimersByTime(UNDO_MS * 3))
    expect(commit).toHaveBeenCalledTimes(1)
    fireEvent.pointerLeave(screen.getByRole('button', { name: UNDO }).parentElement)
    await act(async () => vi.advanceTimersByTime(UNDO_MS))
    expect(commit).toHaveBeenCalledTimes(2)
  })

  it('shows one notice on the page: a deletion in another list sends the first at once (the Profile screen has three)', async () => {
    const commits = []
    render(
      <>
        <Notes commit={(note) => commits.push(`a:${note}`)} />
        <Notes commit={(note) => commits.push(`b:${note}`)} />
      </>,
    )
    const [first, second] = screen.getAllByRole('button', { name: 'Delete Kilifi' })
    await userEvent.click(first)
    await userEvent.click(second)

    await waitFor(() => expect(commits).toEqual(['a:Kilifi']))
    expect(screen.getAllByRole('button', { name: UNDO })).toHaveLength(1)
  })

  it('brings the item back and says why when the request fails', async () => {
    const onFailed = vi.fn()
    const view = render(<Notes commit={() => Promise.reject(new Error('lost'))} onFailed={onFailed} />)

    await userEvent.click(screen.getByRole('button', { name: 'Delete Kilifi' }))
    expect(screen.queryByText('Kilifi')).not.toBeInTheDocument()
    // leaving the screen sends it; here the screen stays, so the notice's time is cut short by a second deletion instead
    await userEvent.click(screen.getByRole('button', { name: 'Delete Mombasa' }))
    await waitFor(() => expect(onFailed).toHaveBeenCalledTimes(1))
    expect(screen.getByText('Kilifi')).toBeInTheDocument()
    view.unmount()
  })

  it('moves focus to Undo when the pressed control went with its row, and to the heading when the notice closes on Undo', async () => {
    const user = userEvent.setup()
    render(<Notes />)

    await user.click(screen.getByRole('button', { name: 'Delete Kilifi' }))
    await waitFor(() => expect(screen.getByRole('button', { name: UNDO })).toHaveFocus())
    await user.keyboard('{Enter}')
    expect(screen.getByText('Kilifi')).toBeInTheDocument()
    expect(screen.getByRole('heading', { name: 'Notes' })).toHaveFocus()
  })
})

describe('the confirming sheet (T-11)', () => {
  function Asking({ onConfirm }) {
    const [open, setOpen] = useState(false)
    return (
      <>
        <button type="button" onClick={() => setOpen(true)}>
          Delete this CV
        </button>
        {open && (
          <ConfirmSheet title="Delete this CV?" confirm="Delete this CV" onConfirm={onConfirm} onClose={() => setOpen(false)}>
            <p>It cannot be brought back.</p>
          </ConfirmSheet>
        )}
      </>
    )
  }

  it('opens on a clay badge and offers Keep it and the clay button side by side, the same size, Keep it first (Decision 131, quiet)', async () => {
    const user = userEvent.setup()
    render(<Asking onConfirm={vi.fn()} />)
    await user.click(screen.getByRole('button', { name: 'Delete this CV' }))
    const sheet = screen.getByRole('dialog', { name: 'Delete this CV?' })
    expect(sheet.querySelector('.bg-clay-tint')).not.toBeNull()
    const keepIt = within(sheet).getByRole('button', { name: 'Keep it' })
    const confirm = within(sheet).getByRole('button', { name: 'Delete this CV' })
    expect(keepIt.parentElement).toBe(confirm.parentElement)
    expect(keepIt.parentElement.className).toContain('grid-cols-2')
    expect(keepIt.compareDocumentPosition(confirm) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy()
    // clay on the same quiet fill as Keep it, never the alarm red filled in
    expect(confirm.className).toContain('text-clay')
    expect(confirm.className).not.toContain('bg-danger')
  })

  it('names what goes, starts on Keep it, and gives focus back to what opened it when cancelled or escaped', async () => {
    const user = userEvent.setup()
    const onConfirm = vi.fn()
    render(<Asking onConfirm={onConfirm} />)
    const opener = screen.getByRole('button', { name: 'Delete this CV' })

    await user.click(opener)
    const sheet = screen.getByRole('dialog', { name: 'Delete this CV?' })
    expect(within(sheet).getByText('It cannot be brought back.')).toBeInTheDocument()
    expect(within(sheet).getByRole('button', { name: 'Keep it' })).toHaveFocus()
    await user.keyboard('{Enter}')
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
    expect(opener).toHaveFocus()
    expect(onConfirm).not.toHaveBeenCalled()

    await user.click(opener)
    await user.keyboard('{Escape}')
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
    expect(opener).toHaveFocus()
  })

  it('holds the red button busy until the answer, and says a failure inside the sheet, which stays open', async () => {
    const user = userEvent.setup()
    let fail
    render(<Asking onConfirm={() => new Promise((_, reject) => (fail = reject))} />)

    await user.click(screen.getByRole('button', { name: 'Delete this CV' }))
    const sheet = screen.getByRole('dialog')
    const confirm = within(sheet).getByRole('button', { name: 'Delete this CV' })
    await user.click(confirm)
    expect(confirm).toHaveAttribute('aria-busy', 'true')
    await act(async () => fail({ detail: 'The CV could not be deleted. Please try again.' }))

    expect(await within(sheet).findByText('The CV could not be deleted. Please try again.')).toBeInTheDocument()
    expect(screen.getByRole('dialog')).toBeInTheDocument()
    expect(confirm).not.toHaveAttribute('aria-busy')
  })
})

describe('the drawer', () => {
  it('is a labelled modal panel: focus moves in, Escape closes it, and focus returns', async () => {
    const user = userEvent.setup()
    function History() {
      const [open, setOpen] = useState(false)
      return (
        <>
          <button type="button" onClick={() => setOpen(true)}>
            Conversations
          </button>
          {open && (
            <Drawer title="Conversations" onClose={() => setOpen(false)}>
              <a href="/assistant/1">What goes in a CV?</a>
            </Drawer>
          )}
        </>
      )
    }
    render(<History />)
    const opener = screen.getByRole('button', { name: 'Conversations' })

    await user.click(opener)
    const drawer = screen.getByRole('dialog', { name: 'Conversations' })
    expect(drawer).toHaveAttribute('aria-modal', 'true')
    expect(within(drawer).getByRole('heading', { name: 'Conversations' })).toHaveFocus()
    await user.keyboard('{Escape}')
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
    expect(opener).toHaveFocus()
  })
})

describe('the overflow menu', () => {
  it('opens on its More button with focus on the first item, moves by arrow keys, closes on Escape back to the button', async () => {
    const user = userEvent.setup()
    const rename = vi.fn()
    const remove = vi.fn()
    render(
      <OverflowMenu
        label="More for this conversation"
        items={[
          { label: 'Rename', onSelect: rename },
          { label: 'Delete conversation', destructive: true, onSelect: remove },
        ]}
      />,
    )
    const more = screen.getByRole('button', { name: 'More for this conversation' })
    expect(more).toHaveAttribute('aria-haspopup', 'menu')
    expect(more).toHaveAttribute('aria-expanded', 'false')

    await user.click(more)
    expect(more).toHaveAttribute('aria-expanded', 'true')
    expect(screen.getByRole('menuitem', { name: 'Rename' })).toHaveFocus()
    await user.keyboard('{ArrowDown}')
    expect(screen.getByRole('menuitem', { name: 'Delete conversation' })).toHaveFocus()
    await user.keyboard('{ArrowDown}')
    expect(screen.getByRole('menuitem', { name: 'Rename' })).toHaveFocus()
    await user.keyboard('{Escape}')
    expect(screen.queryByRole('menu')).not.toBeInTheDocument()
    expect(more).toHaveFocus()

    await user.click(more)
    await user.click(screen.getByRole('menuitem', { name: 'Delete conversation' }))
    expect(remove).toHaveBeenCalledTimes(1)
    expect(rename).not.toHaveBeenCalled()
    expect(screen.queryByRole('menu')).not.toBeInTheDocument()
    expect(more).toHaveFocus()
  })

  it('closes on a press outside it', async () => {
    const user = userEvent.setup()
    render(
      <>
        <p>Outside</p>
        <OverflowMenu label="More" items={[{ label: 'Rename', onSelect: () => {} }]} />
      </>,
    )
    await user.click(screen.getByRole('button', { name: 'More' }))
    expect(screen.getByRole('menu')).toBeInTheDocument()
    await user.click(screen.getByText('Outside'))
    expect(screen.queryByRole('menu')).not.toBeInTheDocument()
  })
})

describe('the segmented control', () => {
  function Choice({ kind = 'choice' }) {
    const [value, setValue] = useState('keep')
    return (
      <SegmentedControl
        label="This line"
        kind={kind}
        idPrefix="line"
        panelId={(v) => `panel-${v}`}
        value={value}
        onChange={setValue}
        options={[
          { value: 'keep', label: 'Keep' },
          { value: 'flip', label: 'Flip' },
          { value: 'drop', label: 'Drop' },
        ]}
      />
    )
  }

  it('is a radio group with one stop in the Tab order, the arrow keys moving the choice', async () => {
    const user = userEvent.setup()
    render(<Choice />)
    const group = screen.getByRole('radiogroup', { name: 'This line' })
    const [keep, flip, drop] = within(group).getAllByRole('radio')
    expect(keep).toHaveAttribute('aria-checked', 'true')
    expect([keep, flip, drop].map((segment) => segment.tabIndex)).toEqual([0, -1, -1])

    await user.tab()
    expect(keep).toHaveFocus()
    await user.keyboard('{ArrowRight}')
    expect(flip).toHaveFocus()
    expect(flip).toHaveAttribute('aria-checked', 'true')
    await user.keyboard('{ArrowLeft}{ArrowLeft}')
    expect(drop).toHaveAttribute('aria-checked', 'true')
    await user.click(keep)
    expect(keep).toHaveAttribute('aria-checked', 'true')
  })

  it('as views, is a tab list whose tabs name the part they show', () => {
    render(<Choice kind="views" />)
    const keep = screen.getByRole('tab', { name: 'Keep' })
    expect(screen.getByRole('tablist', { name: 'This line' })).toBeInTheDocument()
    expect(keep).toHaveAttribute('aria-selected', 'true')
    expect(keep).toHaveAttribute('aria-controls', 'panel-keep')
    expect(keep).toHaveAttribute('id', tabId('line', 'keep'))
  })
})

describe('the career picker (T-14)', () => {
  const CAREERS = [
    { careerId: 'C1', title: 'Software Engineer' },
    { careerId: 'C2', title: 'Actuary' },
    { careerId: 'C3', title: 'Géologue' },
    { careerId: 'C4', title: 'Data Analyst' },
  ]

  function Picking({ noneLabel = null }) {
    const [value, setValue] = useState('')
    return (
      <>
        <label id="career-label" htmlFor="career">
          Career to practise for
        </label>
        <CareerPicker
          id="career"
          labelId="career-label"
          careers={CAREERS}
          value={value}
          onChange={setValue}
          placeholder="Choose a career"
          noneLabel={noneLabel}
        />
      </>
    )
  }

  function signedIn(routes) {
    saveSession({ accessToken: 't', expiresAt: new Date(Date.now() + 3_600_000).toISOString(), role: 'STUDENT' }, false)
    return stubApi(routes)
  }

  it("opens a sheet with the student's recommended careers first, then every career from A to Z, and chooses one", async () => {
    const user = userEvent.setup()
    const api = signedIn({
      'POST /api/recommendations': reply(200, { results: [{ careerId: 'C4', title: 'Data Analyst' }, { careerId: 'C1', title: 'Software Engineer' }] }),
    })
    render(<Picking />)
    const field = screen.getByRole('button', { name: 'Career to practise for Choose a career' })

    await user.click(field)
    const sheet = screen.getByRole('dialog', { name: 'Career to practise for' })
    const recommended = await within(sheet).findByRole('region', { name: PICKER.recommended })
    expect(within(recommended).getAllByRole('button').map((row) => row.textContent)).toEqual(['Data Analyst', 'Software Engineer'])
    const all = within(sheet).getByRole('region', { name: PICKER.all })
    expect(within(all).getAllByRole('button').map((row) => row.textContent)).toEqual(['Actuary', 'Data Analyst', 'Géologue', 'Software Engineer'])

    await user.click(within(all).getByRole('button', { name: 'Actuary' }))
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
    expect(field).toHaveTextContent('Actuary')
    expect(field).toHaveFocus()

    // the chosen one is marked when it opens again, and the ranking is not asked for twice
    await user.click(field)
    expect(within(screen.getByRole('dialog')).getAllByRole('button', { name: 'Actuary' })[0]).toHaveAttribute('aria-current', 'true')
    expect(api.count('POST /api/recommendations')).toBe(1)
  })

  it('narrows by the words typed, without case or accents, and says when nothing matches', async () => {
    const user = userEvent.setup()
    signedIn({})
    render(<Picking />)

    await user.click(screen.getByLabelText('Career to practise for'))
    const sheet = screen.getByRole('dialog')
    await within(sheet).findByRole('region', { name: PICKER.all })
    // with no recommendations (a profile too thin to rank), every career is listed without them
    expect(within(sheet).queryByRole('region', { name: PICKER.recommended })).not.toBeInTheDocument()
    await user.type(within(sheet).getByLabelText(PICKER.search), 'geolo')
    const matches = within(sheet).getByRole('region', { name: PICKER.matches })
    expect(within(matches).getAllByRole('button').map((row) => row.textContent)).toEqual(['Géologue'])
    await user.clear(within(sheet).getByLabelText(PICKER.search))
    await user.type(within(sheet).getByLabelText(PICKER.search), 'pilot')
    expect(within(sheet).getByText(PICKER.none('pilot'))).toBeInTheDocument()
  })

  it('offers "No career" first when choosing none is allowed', async () => {
    const user = userEvent.setup()
    signedIn({})
    function Coaching() {
      const [value, setValue] = useState('C2')
      return (
        <>
          <span id="cv-career-label">Career (optional)</span>
          <CareerPicker id="cv-career" labelId="cv-career-label" careers={CAREERS} value={value} onChange={setValue} placeholder="No career" noneLabel="No career" />
        </>
      )
    }
    render(<Coaching />)
    const field = screen.getByRole('button', { name: 'Career (optional) Actuary' })

    await user.click(field)
    await user.click(await within(screen.getByRole('dialog')).findByRole('button', { name: 'No career' }))
    expect(field).toHaveTextContent('No career')
  })
})

describe('the upload control (T-14)', () => {
  function Choosing() {
    const [file, setFile] = useState(null)
    return (
      <>
        <label id="cv-label" htmlFor="cv">
          Your CV
        </label>
        <FileUpload id="cv" labelId="cv-label" accept=".pdf" file={file} onChange={setFile} chooseLabel="Choose a file" />
      </>
    )
  }

  it('is a real button that opens the file picker, shows the name and size of the file chosen, and removes it', async () => {
    const user = userEvent.setup()
    render(<Choosing />)
    const button = screen.getByRole('button', { name: 'Your CV Choose a file' })
    const input = document.getElementById('cv-input')
    const opened = vi.spyOn(input, 'click')
    expect(input).not.toBeVisible()
    expect(input).toHaveAttribute('tabindex', '-1')

    await user.click(button)
    expect(opened).toHaveBeenCalledTimes(1)
    await user.upload(input, new File(['x'.repeat(2048)], 'my-cv.pdf', { type: 'application/pdf' }))
    expect(screen.getByText('my-cv.pdf · 2 KB')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: `Your CV ${UPLOAD.replace}` })).toHaveAccessibleDescription('my-cv.pdf · 2 KB')

    await user.click(screen.getByRole('button', { name: UPLOAD.remove('my-cv.pdf') }))
    expect(screen.queryByText(/my-cv\.pdf/)).not.toBeInTheDocument()
  })

  it('takes a file dropped on it', () => {
    render(<Choosing />)
    const zone = screen.getByRole('button', { name: 'Your CV Choose a file' }).parentElement
    const file = new File(['%PDF'], 'dropped.pdf', { type: 'application/pdf' })
    fireEvent.dragOver(zone, { dataTransfer: { files: [file] } })
    fireEvent.drop(zone, { dataTransfer: { files: [file] } })
    expect(screen.getByText('dropped.pdf · 1 KB')).toBeInTheDocument()
  })

  it('acting at once, holds the button busy and names the file being read, with no Remove', async () => {
    const user = userEvent.setup()
    function Dividing() {
      const [busy, setBusy] = useState(false)
      return <FileUpload id="split" onChange={() => setBusy(true)} busy={busy} busyLabel="Reading your CV…" chooseLabel="Choose a CV to divide" />
    }
    render(<Dividing />)

    await user.upload(document.getElementById('split-input'), new File(['%PDF'], 'cv.pdf', { type: 'application/pdf' }))
    const button = screen.getByRole('button', { name: 'Reading your CV…' })
    expect(button).toHaveAttribute('aria-busy', 'true')
    expect(screen.getByText('cv.pdf · 1 KB')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: /Remove/ })).not.toBeInTheDocument()
  })
})
