import { Link } from 'react-router'

import { buttonClass } from '../components/controls.jsx'
import { ASSISTANT } from '../routes.js'

/** An address nothing answers (T-17, IA-17): it says so in the shell, with a way home, instead of quietly showing another screen. */
export function NotFound() {
  return (
    <div className="flex max-w-reading flex-col items-start gap-4">
      <h1 className="text-title-1">Page not found</h1>
      <p className="text-text-secondary">There is nothing at this address. It may have moved, or been typed a little differently.</p>
      <Link to={ASSISTANT} className={buttonClass('primary')}>
        Go to the assistant
      </Link>
    </div>
  )
}
