// Turning an ApiError into the one sentence a screen shows in its error area (the specification's rule R2).
//
// - When the server sent field messages, they appear under their fields and the error area stays empty:
//   its detail then is only "One or more fields are invalid.", which the fields already say better.
// - When the server sent a detail, it is shown as sent.
// - Only when there is no server text at all (no connection, a timeout) does the app supply its own words.

export const NETWORK_MESSAGE = 'The platform could not be reached. Check your connection and try again.'
export const TIMEOUT_MESSAGE = 'The platform did not answer in time. Please try again.'
export const FALLBACK_MESSAGE = 'Something went wrong. Please try again.'

export function describe(failure) {
  if (failure?.kind === 'network') {
    return NETWORK_MESSAGE
  }
  if (failure?.kind === 'timeout') {
    return TIMEOUT_MESSAGE
  }
  if (Object.keys(failure?.fieldErrors ?? {}).length > 0) {
    return null
  }
  return failure?.detail ?? FALLBACK_MESSAGE
}
