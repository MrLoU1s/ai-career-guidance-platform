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
