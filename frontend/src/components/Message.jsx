import { Link } from 'react-router'

import { destinationOf } from '../chat/actions.js'
import { TextLink } from './ui.jsx'

/**
 * Model output is untrusted text (the specification's rule R3). It is shown as plain paragraphs, split where the
 * text has a blank line, through React's escaping: no HTML, no markdown, no links made from what the model wrote.
 */
export function paragraphs(content) {
  return content
    .split(/\n{2,}/)
    .map((paragraph) => paragraph.trim())
    .filter((paragraph) => paragraph !== '')
}

/**
 * One message of a conversation (Figure 4.11). Under an answer that was built from documents, one line names them,
 * in rank order, as plain text, and ends with the single link to the source credits (FR-03; Decision 48(f), D3).
 * A reply built from no document, the "not covered" reply above all, is an ordinary message with no such line. Under an
 * answer the platform has next steps for, one to three buttons follow, in the server's words (item A2).
 */
export function Message({ sender, content, retrievedFrom = [], actions = [], pending = false }) {
  const student = sender === 'STUDENT'
  const buttons = actions.map((action) => ({ action, destination: destinationOf(action) })).filter((b) => b.destination !== null)
  return (
    <li className={`flex ${student ? 'justify-end' : 'justify-start'}`}>
      <div
        className={`flex max-w-full flex-col gap-4 rounded-2xl px-6 py-4 lg:max-w-3xl ${
          student ? 'bg-muted-bg' : 'border border-border-tint bg-surface shadow-soft'
        } ${pending ? 'text-muted-ink' : ''}`}
      >
        {paragraphs(content).map((paragraph, index) => (
          <p key={index} className="whitespace-pre-line break-words">
            {paragraph}
          </p>
        ))}
        {retrievedFrom.length > 0 && (
          <p className="flex flex-wrap items-baseline gap-x-2 gap-y-1 border-t border-border-tint pt-2 text-muted-ink">
            <span className="font-semibold text-ink">Retrieved from:</span>
            <span>{retrievedFrom.map((document) => document.title).join('; ')}</span>
            <TextLink to="/sources">Sources and credits</TextLink>
          </p>
        )}
        {buttons.length > 0 && (
          <ul aria-label="Next steps" className="flex flex-wrap gap-2">
            {buttons.map(({ action, destination }) => (
              <li key={`${action.target}-${action.label}`}>
                <Link
                  {...destination}
                  className="inline-block rounded-full border border-primary bg-surface px-4 py-1 text-ink transition duration-150 hover:bg-muted-bg"
                >
                  {action.label}
                </Link>
              </li>
            ))}
          </ul>
        )}
      </div>
    </li>
  )
}
