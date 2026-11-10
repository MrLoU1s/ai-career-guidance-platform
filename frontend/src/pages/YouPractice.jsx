import { InterestPanel } from '../components/InterestPanel.jsx'
import { StoriesPanel } from '../components/StoriesPanel.jsx'
import { usePageHeader } from '../components/shell.jsx'

/** Stories for interviews (the redesign, phase 3): the experiences kept from practice and conversations, each ready to add to the record. */
export function YouStories() {
  usePageHeader({ subtitle: 'Kept from practice and conversations' })
  return (
    <div className="flex max-w-content flex-col gap-4">
      <h1 className="sr-only">Stories for interviews</h1>
      <StoriesPanel emptyNote="No stories kept yet. When you tell an experience in a practice or a conversation, it can wait here for you to keep." />
    </div>
  )
}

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
