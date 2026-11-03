// The password rule as the set-password screen shows it (Decision 100(a); v2 plan 6.16). The server decides
// (PasswordRules.java); this only ticks the checklist and works out the meter in the browser, so nothing is sent
// while the student types. The checklist's words are the server's own (a test pins them).

export const MIN_LENGTH = 12
export const MAX_LENGTH = 64
export const MAX_BYTES = 72

const length = (password) => [...password].length

const isLetterOrDigit = (char) => /[\p{L}\p{N}]/u.test(char)
const isSpace = (char) => /\s/u.test(char)

export const RULES = [
  { id: 'length', label: '12 to 64 characters', met: (p) => length(p) >= MIN_LENGTH && length(p) <= MAX_LENGTH },
  { id: 'lower', label: 'A lower-case letter', met: (p) => /\p{Ll}/u.test(p) },
  { id: 'upper', label: 'An upper-case letter', met: (p) => /\p{Lu}/u.test(p) },
  { id: 'number', label: 'A number', met: (p) => /\p{Nd}/u.test(p) },
  {
    id: 'special',
    label: 'A special character, such as ! or #',
    met: (p) => [...p].some((char) => !isLetterOrDigit(char) && !isSpace(char)),
  },
]

export const SERVER_ALSO_REFUSES =
  'Common passwords, and passwords containing your email address, are refused when you save.'

export const TOO_LONG_MESSAGE = `Too long to store: at most ${MAX_BYTES} bytes (an accented letter or emoji counts as more than one).`

export function fitsBytes(password) {
  return new TextEncoder().encode(password).length <= MAX_BYTES
}

export function meetsRules(password) {
  return RULES.every((rule) => rule.met(password)) && fitsBytes(password)
}

// Words a password is too often built on. The server holds the full list; these only stop the meter calling an
// obvious one strong.
const OBVIOUS = [
  'password', 'passw0rd', 'qwerty', 'letmein', 'welcome', 'admin', 'iloveyou', 'sunshine', 'monkey', 'dragon',
  'football', 'princess', 'abc123', 'strathmore', 'kenya', 'nairobi', 'safaricom', 'mpesa', 'career', 'student',
]

const SEQUENCES = ['abcdefghijklmnopqrstuvwxyz', '01234567890', 'qwertyuiop', 'asdfghjkl', 'zxcvbnm']

function hasSequence(lower) {
  for (const run of SEQUENCES) {
    for (let i = 0; i + 4 <= run.length; i += 1) {
      const piece = run.slice(i, i + 4)
      if (lower.includes(piece) || lower.includes([...piece].reverse().join(''))) {
        return true
      }
    }
  }
  return false
}

/**
 * 'weak', 'medium' or 'strong', worked out here and never sent. Weak until the rule is met, or when built on an
 * obvious word; strong when long or varied, and not made of repeats or keyboard runs.
 */
export function strength(password) {
  if (!meetsRules(password)) {
    return 'weak'
  }
  const lower = password.toLowerCase()
  if (OBVIOUS.some((word) => lower.includes(word))) {
    return 'weak'
  }
  let score = 0
  const chars = length(password)
  if (chars >= 16) score += 1
  if (chars >= 20) score += 1
  const extras = [...password].filter((char) => !/\p{L}/u.test(char)).length
  if (extras >= 3) score += 1
  if (new Set(lower).size >= Math.min(chars, 10)) score += 1
  if (/(.)\1\1/u.test(password)) score -= 1
  if (hasSequence(lower)) score -= 1
  return score >= 2 ? 'strong' : 'medium'
}

export const STRENGTH_LABEL = { weak: 'Weak', medium: 'Medium', strong: 'Strong' }
