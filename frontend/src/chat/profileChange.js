// A profile change the assistant offered (items A1e, G1, G2). The assistant only proposes it; when the student presses Add, the
// screen reads the saved profile, makes the change and sends the whole profile back through the Profile screen's own endpoint,
// so FR-02's caps and messages apply exactly as they do there.

const sameWord = (a, b) => a.toLowerCase() === b.toLowerCase()

/** The entries of `have` with each of `offered` it lacks put at the end (compared without regard to capitals). */
function merged(have, offered) {
  const result = [...have]
  let changed = false
  for (const entry of offered) {
    if (typeof entry === 'string' && entry.trim() !== '' && !result.some((existing) => sameWord(existing, entry.trim()))) {
      result.push(entry.trim())
      changed = true
    }
  }
  return { list: result, changed }
}

function whole(profile, parts) {
  return {
    declaredSkills: profile.declaredSkills,
    interests: profile.interests,
    courseHistory: { programme: profile.courseHistory?.programme ?? null, courses: profile.courseHistory?.courses ?? [] },
    personalConstraints: profile.personalConstraints,
    // The note is the student's own words (Decision 73). It is sent back whenever the profile has one, so no other change can
    // erase it; a profile without one sends no key, and the server then leaves its own as it is.
    ...(profile.aspiration ? { aspiration: profile.aspiration } : {}),
    ...parts,
  }
}

/**
 * The profile to send with the offered skills added: the saved one, unchanged, with each skill it lacks put at the end (compared
 * without regard to capitals, so "python" does not duplicate "Python"). `changed` is false when there was nothing to add.
 */
export function withSkills(profile, skills) {
  const { list, changed } = merged(profile.declaredSkills, skills)
  return { changed, request: whole(profile, { declaredSkills: list }) }
}

/**
 * The profile to send with the change a card offers: skills or interests added, the programme set, route preferences added, or the
 * note about what the student enjoys set (Decision 73).
 * Anything the profile has is kept; a card of an action this screen does not know changes nothing.
 */
export function applyChange(profile, card) {
  switch (card?.action) {
    case 'ADD_SKILLS':
      return withSkills(profile, Array.isArray(card.skills) ? card.skills : [])
    case 'ADD_INTERESTS': {
      const { list, changed } = merged(profile.interests, Array.isArray(card.interests) ? card.interests : [])
      return { changed, request: whole(profile, { interests: list }) }
    }
    case 'SET_PROGRAMME': {
      const programme = typeof card.programme === 'string' ? card.programme.trim() : ''
      const changed = programme !== '' && programme !== (profile.courseHistory?.programme ?? null)
      const request = whole(profile, {})
      if (changed) {
        request.courseHistory = { ...request.courseHistory, programme }
      }
      return { changed, request }
    }
    case 'SET_ROUTES': {
      const { list, changed } = merged(profile.personalConstraints, Array.isArray(card.constraints) ? card.constraints : [])
      return { changed, request: whole(profile, { personalConstraints: list }) }
    }
    case 'SET_ASPIRATION': {
      const note = typeof card.aspiration === 'string' ? card.aspiration.trim() : ''
      const changed = note !== '' && !sameWord(note, (profile.aspiration ?? '').trim())
      return { changed, request: whole(profile, changed ? { aspiration: note } : {}) }
    }
    default:
      return { changed: false, request: whole(profile, {}) }
  }
}
