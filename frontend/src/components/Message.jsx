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
 * A reply built from no document, the "not covered" reply above all, is an ordinary message with no such line.
 */
export function Message({ sender, content, retrievedFrom = [], pending = false }) {
  const student = sender === 'STUDENT'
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
      </div>
    </li>
  )
}
