// One record entry as a CV shows it (FR-13): its title and organisation, its dates, its points. Plain text through React's escaping.
/** One entry's lines as a CV shows them: title and organisation, dates, points. */
export function EntrySummary({ entry }) {
  const dates = [entry.start, entry.end].filter(Boolean).join(' – ')
  return (
    <div className="flex flex-col gap-1">
      <p className="font-semibold">
        {entry.title}
        {entry.organisation ? `, ${entry.organisation}` : ''}
      </p>
      {dates && <p className="text-subhead">{dates}</p>}
      {(entry.lines ?? []).length > 0 && (
        <ul className="list-disc pl-6 text-subhead">
          {entry.lines.map((line, index) => (
            <li key={index}>{line}</li>
          ))}
        </ul>
      )}
    </div>
  )
}
