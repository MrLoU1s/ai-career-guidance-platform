import { useEffect, useState } from 'react'
import { Link } from 'react-router'

import { getRecord } from '../api.js'
import { ADD_STORY, STORIES_HELP, STORIES_HEADING } from '../recordText.js'
import { RECORD } from '../routes.js'
import { buttonClass } from './controls.jsx'
import { rowClass } from './ui.jsx'

/**
 * "Stories you kept" as a section of Profile (T-04, S-36; Decision 111): experiences kept from interview practice or a conversation,
 * which until now could only be found on the record's page, and only when there were some. Each has "Add to my record", which opens
 * the record with the story in its add form, as it did there. Shown only when there are stories; a failure to read them leaves the
 * section out (a convenience, not something the page depends on).
 */
export function StoriesPanel({ emptyNote = null }) {
  const [stories, setStories] = useState([])

  useEffect(() => {
    let current = true
    getRecord()
      .then((record) => current && setStories(Array.isArray(record?.stories) ? record.stories : []))
      .catch(() => {})
    return () => {
      current = false
    }
  }, [])

  if (stories.length === 0) {
    return emptyNote === null ? null : <p className="text-text-secondary">{emptyNote}</p>
  }
  return (
    <section id="stories" aria-labelledby="stories-title" className="flex flex-col gap-4 rounded-card bg-grouped p-6">
      <h2 id="stories-title" tabIndex={-1} className="text-title-2">
        {STORIES_HEADING}
      </h2>
      <p className="text-text-secondary">{STORIES_HELP}</p>
      <ul className="flex flex-col">
        {stories.map((story) => (
          <li key={story.memoryId} className={`${rowClass} pb-3`}>
            <p>{story.text}</p>
            <Link to={RECORD} state={{ story }} className={`${buttonClass('secondary')} self-start`}>
              {ADD_STORY}
            </Link>
          </li>
        ))}
      </ul>
    </section>
  )
}
