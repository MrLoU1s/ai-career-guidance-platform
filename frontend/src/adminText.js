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

/** What an account's consent says to the administrator (Decision 154): current, or asked again at the next sign-in. */
export function consentLabel(account) {
  if (account.role !== 'STUDENT') {
    return '—'
  }
  return account.consentCurrent ? 'Current' : `Asked again at next sign-in (agreed to version ${account.consentVersion})`
}

const date = new Intl.DateTimeFormat('en-GB', { day: 'numeric', month: 'short', year: 'numeric' })
const dateTime = new Intl.DateTimeFormat('en-GB', { day: 'numeric', month: 'short', hour: '2-digit', minute: '2-digit' })

/** A date, or a dash when there is none. */
export const formatDate = (iso) => (iso ? date.format(new Date(iso)) : '—')
export const formatWhen = (iso) => (iso ? dateTime.format(new Date(iso)) : '—')

/** The reasons for deactivating, in the order shown; the server keeps one of the four and no free text. */
export const DEACTIVATION_REASONS = [
  { value: 'ABUSE', label: 'Abuse of the platform' },
  { value: 'REQUEST', label: 'The student asked' },
  { value: 'TEST', label: 'A test account' },
  { value: 'OTHER', label: 'Another reason' },
]
export const reasonLabel = (value) => DEACTIVATION_REASONS.find((reason) => reason.value === value)?.label ?? value ?? ''

/** The phrase typed to confirm a purge; matched exactly and case-sensitively, and never sent to the server. */
export const PURGE_PHRASE = 'delete all students'

/** What each administrator action in the record is called. */
const ACTIONS = {
  CREATE_ACCOUNT: 'Created an account',
  DEACTIVATE: 'Deactivated a student',
  REACTIVATE: 'Reactivated a student',
  LOOK_UP: 'Looked up a person',
  DELETE_STUDENT: "Deleted one student's data",
  PURGE_STUDENTS: "Deleted every student's data",
  IMPORT_DATASETS: 'Re-imported careers and the knowledge base',
  SIGN_UP_PAUSED: 'Paused sign-up',
  SIGN_UP_RESUMED: 'Opened sign-up',
  ADMIN_SIGN_IN: 'Administrator signed in',
  ADMIN_SIGN_IN_FAILED: 'Failed sign-in to an administrator account',
}
export const actionLabel = (action) => ACTIONS[action] ?? action
export const ACTION_CHOICES = Object.entries(ACTIONS).map(([value, label]) => ({ value, label }))

export const outcomeLabel = (outcome) =>
  ({ APPLIED: 'Applied', NO_CHANGE: 'Nothing to change', REFUSED: 'Refused' })[outcome] ?? outcome ?? ''

/** The kinds of gap the platform records, in the administrator's words; none of them holds a student's text. */
export const GAP_KINDS = {
  NOT_COVERED: 'A question the knowledge base did not cover',
  UNHELPFUL: 'An answer marked "Not helpful"',
  WEB: 'A question that needed a web search',
  DIRECTION: 'A career outside the catalogue that a student acted on',
}
export const gapKindLabel = (kind) => GAP_KINDS[kind] ?? kind

/** What a call to the model is for, as the usage page names it. */
export const USES = [
  { value: 'chat', label: 'Assistant chat' },
  { value: 'coaching', label: 'CV coaching' },
  { value: 'interview', label: 'Interview practice' },
  { value: 'interest', label: 'Interest check' },
  { value: 'recommend', label: 'Career recommendations' },
  { value: 'background', label: 'Background work' },
  { value: 'title', label: 'Conversation titles' },
]
export const useLabel = (value) => USES.find((use) => use.value === value)?.label ?? value

/** "1.7M", "42k" or "380": tokens in a short form. */
export function tokens(count) {
  if (count >= 1_000_000) {
    return `${(count / 1_000_000).toFixed(count >= 10_000_000 ? 0 : 1)}M`
  }
  if (count >= 10_000) {
    return `${Math.round(count / 1000)}k`
  }
  return new Intl.NumberFormat('en-GB').format(count)
}

/** How full a limit is: a word as well as a bar, so the state is never colour alone. */
export function fullness(used, limit) {
  const share = limit > 0 ? used / limit : 0
  if (share >= 1) {
    return { share, word: 'Used up' }
  }
  if (share >= 0.8) {
    return { share, word: 'Nearly used up' }
  }
  if (share >= 0.5) {
    return { share, word: 'Over half used' }
  }
  return { share, word: 'Plenty left' }
}

/** The administrator's pages: the home lists them with these words, and the header links to the same. */
export const ADMIN_INTRO = 'Choose an administrator function.'
export const ADMIN_SECTIONS = [
  { title: 'Accounts', description: 'Search for a student, see their state and consent, and deactivate or reactivate one.', path: '/admin/accounts' },
  { title: 'Usage', description: 'How many tokens each account used, sorted and filtered.', path: '/admin/usage' },
  { title: 'What students need', description: 'Questions the knowledge base missed and careers outside the catalogue, with no student text.', path: '/admin/gaps' },
  { title: 'Admin actions', description: 'What administrators did, and when.', path: '/admin/actions' },
  { title: 'Personal data', description: "Look up a person and delete one student's data.", path: '/admin/personal-data' },
  { title: 'Careers data and knowledge base', description: 'See the current versions and re-import them from the repository copy.', path: '/admin/careers' },
]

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
