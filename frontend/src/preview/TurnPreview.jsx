import { Message, FailedTurn } from '../components/Message.jsx'
import { NETWORK_MESSAGE } from '../errors.js'
import {
  CARD_ANSWER,
  CARD_QUESTION,
  KB_ANSWER,
  KB_QUESTION,
  MEMORY_ANSWER,
  MEMORY_QUESTION,
  WEB_ANSWER,
  WEB_QUESTION,
  firstWords,
} from './turnFixtures.js'

// Sprint 8C.3's preview (Decision 114(f)): the assistant's turn in every state of design-system.md §8.4, drawn from real stored answers,
// for Muiyuro's look at 360 and 1280 px. Development builds only: App.jsx adds its route behind import.meta.env.DEV, so the production
// build has neither the route nor this file. Nothing here calls the server: the rating and the follow-ups act on nothing.

const noop = () => {}
const rate = (conversationId, messageId, helpful) => Promise.resolve({ helpful })
const stored = { conversationId: 'preview', rate, onSay: noop, onMore: noop, onStart: noop, onChoose: noop, onSwitch: noop, onEdit: noop, onRegenerate: noop, onConfirm: () => Promise.resolve('added') }
const question = (content, extra = {}) => ({ messageId: `${content.length}-q`, sender: 'STUDENT', content, ...extra })

function State({ id, title, note, children }) {
  return (
    <section aria-labelledby={id} className="flex flex-col gap-4 border-t border-separator pt-6">
      <header className="flex flex-col gap-1">
        <h2 id={id} className="text-title-3 font-semibold">
          {title}
        </h2>
        <p className="text-subhead text-text-secondary">{note}</p>
      </header>
      <ul aria-label="Messages" className="flex flex-col gap-8">
        {children}
      </ul>
    </section>
  )
}

export default function TurnPreview() {
  return (
    <main data-design="v2" className="min-h-dvh bg-page">
      <div className="mx-auto flex max-w-content flex-col gap-12 px-4 py-8 md:px-6">
        <header className="flex flex-col gap-2">
          <h1 className="text-title-1 font-bold">The assistant’s turn</h1>
          <p className="text-body text-text-secondary">
            Sprint 8C.3, every state of design-system.md §8.4, from answers the model wrote on 4 November 2026. Development builds only.
          </p>
        </header>

        <State id="asking" title="1. Asking" note="The question at once; the step the server reports, after a small spinner.">
          <Message {...question(KB_QUESTION)} pending />
          <Message sender="ASSISTANT" content="" step="searching" expectSources pending />
        </State>

        <State id="streaming" title="2. Streaming" note="Words in their final style; markers held back; the sources line and the action row's height kept.">
          <Message {...question(KB_QUESTION)} {...stored} />
          <Message sender="ASSISTANT" content={firstWords(KB_ANSWER, 2) + ' Then highlight the skills you have that the emp'} step="writing" expectSources pending />
        </State>

        <State id="complete" title="3. Complete, from the knowledge base" note="Six citations as chips; five sources; Copy, Regenerate and the rating; a next step.">
          <Message {...question(KB_QUESTION)} {...stored} />
          <Message {...KB_ANSWER} {...stored} showRegenerate />
        </State>

        <State id="web" title="4. From the web" note="The band where the server wrote “From the web”; web pages in the sources; follow-ups as rows.">
          <Message {...question(WEB_QUESTION)} {...stored} />
          <Message {...WEB_ANSWER} {...stored} showRegenerate />
        </State>

        <State id="card" title="5. With a card" note="The career's facts as the turn's card, on a grouped surface, at the measure's width.">
          <Message {...question(CARD_QUESTION)} {...stored} />
          <Message {...CARD_ANSWER} {...stored} />
        </State>

        <State id="memory" title="6. A card that asks first" note="Nothing is kept until Remember is pressed (K-07).">
          <Message {...question(MEMORY_QUESTION)} {...stored} />
          <Message {...MEMORY_ANSWER} {...stored} />
        </State>

        <State id="stopped" title="7. Stopped" note="The words written so far, “Stopped”, and Regenerate in the action row.">
          <Message {...question(KB_QUESTION)} {...stored} />
          <Message {...KB_ANSWER} {...stored} content={firstWords(KB_ANSWER, 2)} citations={KB_ANSWER.citations.slice(0, 2)} retrievedFrom={KB_ANSWER.retrievedFrom.slice(0, 2)} actions={[]} stopped showRegenerate />
        </State>

        <State id="versions" title="8. Versions" note="An edited question and a regenerated answer, each with “‹ 2 of 2 ›”.">
          <Message {...question(KB_QUESTION)} {...stored} version={2} versions={2} previousVersionId={1} />
          <Message {...KB_ANSWER} {...stored} version={2} versions={2} previousVersionId={1} showRegenerate />
        </State>

        <State id="editing" title="9. Editing a question" note="The question opened in place, in a field like the composer's.">
          <Message {...question(KB_QUESTION)} {...stored} startEditing />
        </State>

        <State id="recovering" title="10. Connection lost" note="A stalled stream: the words kept, and the stored answer read back until it arrives (K-20).">
          <Message {...question(WEB_QUESTION)} {...stored} />
          <Message sender="ASSISTANT" content={firstWords(WEB_ANSWER, 2)} recovering pending />
        </State>

        <State id="failed" title="11. Couldn’t get the answer" note="The question kept in the thread, the reason in one place, and Try again.">
          <FailedTurn question={WEB_QUESTION} message={NETWORK_MESSAGE} onRetry={noop} />
        </State>
      </div>
    </main>
  )
}
