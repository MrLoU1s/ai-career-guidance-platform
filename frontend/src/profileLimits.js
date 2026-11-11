// The caps the Profile screen tells the student about (FR-02; Decision 53, D11). They mirror
// backend/.../profile/ProfileLimits.java, which is the authority: the server enforces them and its field errors
// are what the student sees when one is broken. A test reads the Java file and fails if these drift from it, or if
// the Java file gains or loses a cap this file does not have.
//
// Note there is no minimum length, whatever Figure 4.15 draws ("2-40 characters"): the API has none.

export const PROFILE_LIMITS = {
  maxSkills: 30,
  maxSkillLength: 40,
  maxInterests: 30,
  maxInterestLength: 40,
  maxProgrammeLength: 80,
  maxCourses: 6,
  maxCourseLength: 40,
  maxAspirationLength: 400,
}
