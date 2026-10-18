// A profile change the assistant offered (item A1e). The assistant only proposes it; when the student presses Add, the screen
// reads the saved profile, adds the skills and sends the whole profile back through the Profile screen's own endpoint, so
// FR-02's caps and messages apply exactly as they do there.

/**
 * The profile to send with the offered skills added: the saved one, unchanged, with each skill it lacks put at the end
 * (compared without regard to capitals, so "python" does not duplicate "Python"). `changed` is false when there was
 * nothing to add.
 */
export function withSkills(profile, skills) {
  const have = new Set(profile.declaredSkills.map((skill) => skill.toLowerCase()))
  const added = []
  for (const skill of skills) {
    if (typeof skill === 'string' && skill.trim() !== '' && !have.has(skill.toLowerCase())) {
      have.add(skill.toLowerCase())
      added.push(skill)
    }
  }
  return {
    changed: added.length > 0,
    request: {
      declaredSkills: [...profile.declaredSkills, ...added],
      interests: profile.interests,
      courseHistory: { programme: profile.courseHistory?.programme ?? null, courses: profile.courseHistory?.courses ?? [] },
      personalConstraints: profile.personalConstraints,
    },
  }
}
