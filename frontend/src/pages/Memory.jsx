import { MemoryPanel } from '../components/MemoryPanel.jsx'
import { usePageHeader } from '../components/shell.jsx'

/** Memory (the redesign, phase 4): what the assistant remembers between conversations, reached from You and from Settings. */
export function Memory() {
  usePageHeader({ subtitle: 'What the assistant remembers between conversations' })
  return (
    <div className="flex max-w-content flex-col gap-4">
      <h1 className="sr-only">Memory</h1>
      <MemoryPanel />
    </div>
  )
}
