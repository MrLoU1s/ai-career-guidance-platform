import { InterestPanel } from '../components/InterestPanel.jsx'
import { usePageHeader } from '../components/shell.jsx'

/** The interest check (the redesign, phase 3): what the student enjoys as the check saw it, and the way to take or retake it. */
export function YouInterests() {
  usePageHeader({ subtitle: 'What you enjoy, as the check saw it' })
  return (
    <div className="flex max-w-content flex-col gap-4">
      <h1 className="sr-only">Interest check</h1>
      <InterestPanel />
    </div>
  )
}
