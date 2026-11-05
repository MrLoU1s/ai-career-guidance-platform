import { useState } from 'react'

import { CareerPicker } from '../components/CareerPicker.jsx'
import { Button } from '../components/controls.jsx'
import { Drawer } from '../components/Drawer.jsx'
import { FileUpload } from '../components/FileUpload.jsx'
import { OverflowMenu } from '../components/OverflowMenu.jsx'
import { SegmentedControl } from '../components/SegmentedControl.jsx'
import { ConfirmSheet } from '../components/Sheet.jsx'
import { UndoNotice, useUndo } from '../components/UndoNotice.jsx'

// Sprint 8C.4's composites layer (design-system.md §17): each composite in its states, for Muiyuro's look at 360 and 1280 px at the
// round of pictures after 8C.5. The drawer and the segmented control have no screen until the shell layer, so this is the only place
// they can be seen before it. Development builds only, as the turn's preview (App.jsx): nothing here calls the server.

const CAREERS = ['Actuary', 'Accountant', 'Data Analyst', 'Géologue', 'Software Engineer', 'Statistician', 'Teacher', 'Veterinarian']
  .map((title, index) => ({ careerId: `P${index}`, title }))
const rank = () => new Promise((done) => setTimeout(() => done({ results: [CAREERS[2], CAREERS[5], CAREERS[0]] }), 600))

function Part({ id, title, children }) {
  return (
    <section aria-labelledby={id} className="flex flex-col gap-4 border-t border-separator pt-6">
      <h2 id={id} className="text-title-3">
        {title}
      </h2>
      {children}
    </section>
  )
}

export default function CompositesPreview() {
  const [notes, setNotes] = useState(['I want to work in Kilifi', 'I prefer data work to sales', 'Graduating in 2027'])
  const undo = useUndo({ returnFocus: () => document.getElementById('undo-part') })
  const [sheet, setSheet] = useState(false)
  const [drawer, setDrawer] = useState(false)
  const [view, setView] = useState('contents')
  const [line, setLine] = useState('keep')
  const [career, setCareer] = useState('')
  const [file, setFile] = useState(null)
  const [reading, setReading] = useState(false)

  return (
    <main className="mx-auto flex min-h-dvh max-w-content flex-col gap-8 px-4 py-8">
      <h1 className="text-title-1">Composites preview</h1>

      <Part id="undo-part" title="Undo notice">
        <ul className="flex flex-col divide-y divide-separator rounded-card bg-grouped px-4">
          {notes
            .filter((note) => !undo.hides(note))
            .map((note) => (
              <li key={note} className="flex min-h-11 items-center justify-between gap-2 py-1">
                {note}
                <Button
                  kind="destructive"
                  onClick={() =>
                    undo.remove({ key: note, words: 'Deleted from what I remember.', commit: () => setNotes((all) => all.filter((n) => n !== note)) })
                  }
                >
                  Delete
                </Button>
              </li>
            ))}
        </ul>
        <UndoNotice undo={undo} />
      </Part>

      <Part id="sheet-part" title="Confirming sheet">
        <div>
          <Button kind="destructive" onClick={() => setSheet(true)}>
            Delete this CV
          </Button>
        </div>
        {sheet && (
          <ConfirmSheet
            title="Delete this CV?"
            confirm="Delete this CV"
            onClose={() => setSheet(false)}
            onConfirm={() => new Promise((_, fail) => setTimeout(() => fail({ detail: 'The CV could not be deleted. Please try again.' }), 800))}
          >
            <p>This CV is deleted and cannot be brought back. Your record and its entries stay, and so do your other CVs.</p>
          </ConfirmSheet>
        )}
      </Part>

      <Part id="menu-part" title="Overflow menu">
        <div className="flex items-center justify-between rounded-card bg-grouped pl-4">
          What goes in a CV?
          <OverflowMenu
            label="More for this conversation"
            items={[
              { label: 'Rename', onSelect: () => {} },
              { label: 'Delete conversation', destructive: true, onSelect: () => setSheet(true) },
            ]}
          />
        </div>
      </Part>

      <Part id="drawer-part" title="Drawer">
        <div>
          <Button onClick={() => setDrawer(true)}>Open the history</Button>
        </div>
        {drawer && (
          <Drawer title="Conversations" onClose={() => setDrawer(false)}>
            <ul className="flex flex-col py-2">
              {['What goes in a CV?', 'Careers in statistics', 'Interview for KCB graduate trainee'].map((title) => (
                <li key={title}>
                  <a href="#drawer-part" className="flex min-h-11 items-center px-4 active:bg-fill">
                    {title}
                  </a>
                </li>
              ))}
            </ul>
          </Drawer>
        )}
      </Part>

      <Part id="segmented-part" title="Segmented control">
        <SegmentedControl
          label="This CV"
          kind="views"
          idPrefix="cv"
          panelId={(value) => `cv-panel-${value}`}
          value={view}
          onChange={setView}
          options={[
            { value: 'contents', label: 'Contents' },
            { value: 'preview', label: 'Preview' },
            { value: 'download', label: 'Download' },
          ]}
        />
        <div className="rounded-card bg-grouped p-4">
          <p className="mb-2">“Led the hostel clean-water drive”</p>
          <SegmentedControl
            label="This line"
            value={line}
            onChange={setLine}
            options={[
              { value: 'keep', label: 'Keep' },
              { value: 'flip', label: 'Flip' },
              { value: 'drop', label: 'Drop' },
            ]}
          />
        </div>
      </Part>

      <Part id="picker-part" title="Career picker">
        <label id="preview-career-label" htmlFor="preview-career" className="font-semibold">
          Career to practise for
        </label>
        <CareerPicker
          id="preview-career"
          labelId="preview-career-label"
          careers={CAREERS}
          value={career}
          onChange={setCareer}
          placeholder="Choose a career"
          rank={rank}
        />
      </Part>

      <Part id="upload-part" title="Upload control">
        <label id="preview-file-label" htmlFor="preview-file" className="font-semibold">
          Your CV
        </label>
        <FileUpload id="preview-file" labelId="preview-file-label" accept=".pdf,.docx" file={file} onChange={setFile} chooseLabel="Choose a file" />
        <FileUpload
          id="preview-split"
          accept=".pdf,.docx"
          busy={reading}
          busyLabel="Reading your CV…"
          chooseLabel="Choose a CV to divide"
          onChange={() => {
            setReading(true)
            setTimeout(() => setReading(false), 2000)
          }}
        />
      </Part>
    </main>
  )
}
