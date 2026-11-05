// The words around the note a student may keep about what they enjoy (Decision 73). The consent sentence is the same one the
// assistant's card says (Proposals.ASPIRATION_CONSENT in the backend); a test holds the two equal. It is interface copy awaiting
// Muiyuro's approval, not a model prompt.

export const ASPIRATION_CONSENT =
  'It stays on your profile, only you can see it, you can edit or delete it on the Profile screen, and it is erased if you delete your account.'

// Only on the Profile screen, where the note saves itself a moment after the student stops typing: so what is kept is what is on the screen,
// and emptying the box removes the note. The assistant's card still asks first and does not say this.
export const ASPIRATION_AUTOSAVE = 'It saves itself a moment after you stop typing, and clearing the box removes it.'

export const ASPIRATION_TITLE = 'What you enjoy, in your own words'
export const ASPIRATION_HINT =
  'Optional. Write a few sentences about what you enjoy or want from a career. The Recommendations screen can then also show careers close to what you wrote.'

// The second list on the Recommendations screen. Its words never name a score, a match or a fit (FR-04's non-outputs).
export const CLOSE_HEADING = 'Careers close to what you said you enjoy'
export const CLOSE_SUBTITLE = 'Ranked from the note you kept on your profile, not from your skills or course history.'
export const CLOSE_LOADING = 'Looking for careers close to your note…'
export const CLOSE_NONE = 'Everything close to your note is already in your top careers above.'
