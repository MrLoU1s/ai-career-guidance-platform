import { CONSENT_INTRO, CONSENT_SECTIONS, CONSENT_TITLE } from '../consent.js'

/** The consent statement itself, shown above the checkbox at registration and again to an account that agreed to an older one. */
export function ConsentStatement({ id = 'consent-statement', titleId = 'consent-title' }) {
  return (
    <section
      id={id}
      aria-labelledby={titleId}
      className="flex flex-col gap-2 rounded-lg border border-border-tint bg-tint p-4"
    >
      <h2 id={titleId} className="text-xl">
        {CONSENT_TITLE}
      </h2>
      <p>{CONSENT_INTRO}</p>
      {CONSENT_SECTIONS.map((section) => (
        <p key={section.heading}>
          <strong className="font-semibold">{section.heading}</strong> {section.text}
        </p>
      ))}
    </section>
  )
}
