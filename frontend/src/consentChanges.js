// What each consent statement version changed, in one plain sentence each, for the card a returning student is shown (Decision 126;
// T-16). The statement's own words are the version's text (consent.js) and are not changed here: these sentences only say, in the
// words of someone who is not reading a legal text, what a student who stopped at an older version has not yet agreed to. Each is
// drawn from the comment that opens its version in consent.js. A version added to User.CONSENT_VERSION adds its sentence here.
export const CONSENT_CHANGES = {
  2:
    'Answers are now written by an AI service run by Fireworks AI, outside Kenya, which is sent your questions and profile with ' +
    'your contact details hidden; every page also passes through Cloudflare.',
  3:
    'The assistant can remember more about you and suggest things to keep after a conversation (kept only if you press Keep), and ' +
    'what it remembers is sent to the AI service with your questions.',
  4:
    'The interest check’s questions are now written by the AI service, which is sent your answers to them; the lines you keep about ' +
    'the work you enjoy are kept and used to order your careers.',
  5:
    'The interest check is now the platform’s own, and what you save and keep is read into a stored picture of the work you want and ' +
    'would rather avoid, which you can see on your Profile.',
  6:
    'Your record and the CVs made from it are now stored, and the AI service reads your record; a CV you upload to fill it is sent, ' +
    'from its first section onward, to be divided into entries.',
  7:
    'You can now delete your account yourself. The statement says when a deleted account goes, and that copies of the database keep ' +
    'its data for up to 30 days.',
  8:
    'Deleting your account is now done in Settings, which you reach from your Profile. Nothing about what is kept or sent has changed.',
  10:
    'You can now sign in with Google, which then confirms your email address and name to the platform; codes by email replace links; ' +
    'your skills are kept once, in your record, which can also hold a place and a project’s link; and a conversation’s first ' +
    'question and answer are read by the AI service to give it a title.',
  11:
    'The interest check’s later questions are now written by the AI service for you, from what you have told the platform and your ' +
    'answers to the check so far, which are sent to it and not kept.',
  12:
    'The statement now says that the platform counts, for each account and day, the tokens its calls to the AI service used and for ' +
    'what kind of work (never the words); that the administrator can see those counts with your address but not what you wrote; and ' +
    'that you can download a copy of your own data in Settings.',
  9:
    'The platform can now keep a name you give it and how you want to be addressed, shown only inside the platform and never sent to the AI service; a photo you choose stays in your browser.',
}

/** Said when a version in between has no sentence of its own, so a student is never shown nothing under "What has changed". */
export const CONSENT_CHANGED_GENERALLY = 'The statement has changed. The full statement is below.'

/**
 * The sentences for the versions a student has not agreed to, oldest first: those after the one they agreed to, up to the current one.
 * Where the server did not say which version they agreed to, only the current version's sentence (as before).
 */
export function changesSince(agreedVersion, currentVersion) {
  const current = Number.isInteger(currentVersion) ? currentVersion : Math.max(...Object.keys(CONSENT_CHANGES).map(Number))
  const from = Number.isInteger(agreedVersion) ? agreedVersion + 1 : current
  const found = []
  for (let version = Math.max(from, 1); version <= current; version += 1) {
    if (Object.hasOwn(CONSENT_CHANGES, version)) {
      found.push(CONSENT_CHANGES[version])
    }
  }
  return found.length > 0 ? found : [CONSENT_CHANGED_GENERALLY]
}
