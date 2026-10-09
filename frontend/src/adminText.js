// The words the administrator screens share (Decision 55; administrator-screens-specification.md, Part 4).
// Everything else on these screens is the server's own text, shown as sent.

/** An account's state as the administrator reads it (A7): deactivation outranks a missing password. */
export function stateOf(account) {
  if (!account.active) {
    return 'Deactivated'
  }
  return account.passwordSet ? 'Active' : 'Waiting for password'
}

export function roleLabel(role) {
  return role === 'ADMINISTRATOR' ? 'Administrator' : 'Student'
}

/** "1 student account" or "12 student accounts". */
export function studentAccounts(count) {
  return `${count} student ${count === 1 ? 'account' : 'accounts'}`
}

/** Shown on the create form (A4): the administrator's attestation, which sets `consented_at`. */
export const CONSENT_CONFIRMATION_LABEL = 'I have shown this student the consent statement and they have agreed to it'

/** The phrase typed to confirm a purge; matched exactly and case-sensitively, and never sent to the server. */
export const PURGE_PHRASE = 'delete all students'

/** After a successful create: what the administrator should expect, and what to say if the mail does not arrive. */
export const createdMessage = (address) =>
  `Account created for ${address}. A link to choose a password has been emailed; it works once and expires in 30 minutes. ` +
  'If it does not arrive or has expired, the student can use "Forgot password?".'

export const NOTHING_FOUND = 'No account has that address. Nothing was deleted.'
export const ADMINISTRATOR_NOT_DELETABLE = 'This is an administrator account and cannot be deleted here.'
export const deletedOne = (address) => `The account for ${address} and all personal data held for it were deleted.`
export const deletedMany = (count) =>
  `${studentAccounts(count)} and all personal data held for ${count === 1 ? 'it' : 'them'} were deleted.`

// ===== Careers data and knowledge base (FR-07, FR-08; screen AS4; task 5.3 Stage 4) ================================
// The words this screen adds. The report's own records, fields and messages, and the server's refusals (an import
// already running, the model server unavailable), are shown as sent. Nothing here offers to edit anything.

export const DATASETS_INTRO =
  'Career records and knowledge-base documents are changed only in the repository, with their sources. This page loads the repository copy into the platform.'
export const IMPORT_BUTTON = 'Re-import from the repository copy'
export const IMPORTING = 'Importing… this can take a few minutes while passages are embedded.'
export const NOTHING_LOADED = 'Nothing loaded'

export const APPLIED_TEXT = 'The import was applied.'
export const NO_CHANGE_TEXT = 'The repository copy matches what is loaded. Nothing was changed.'
export const REFUSED_TEXT = 'The import was refused. Nothing was changed.'
export const RECOMMENDER_REFRESHED = 'The recommender was given the new careers.'
export const RECOMMENDER_NOT_REFRESHED =
  'The recommender could not be refreshed. Recommendations stay unavailable until it is; the next recommendation request retries.'

const PARTS = { careers: 'Careers dataset', knowledgeBase: 'Knowledge base', copy: 'The copy' }

/** Which half a finding is about, in the administrator's words. */
export const partLabel = (part) => PARTS[part] ?? part

/** "0.2.0 → 0.2.1", or "none → 0.2.0" for a first load. */
export const versionChange = (before, after) => `${before ?? 'none'} → ${after ?? 'none'}`

/** "C017 (description, entry_routes)": a record and the names of the fields that changed, never their values. */
export const updatedLine = (id, fields) => `${id} (${fields.join(', ')})`
