import '@testing-library/jest-dom/vitest'
import { cleanup } from '@testing-library/react'
import { afterEach, vi } from 'vitest'

import { resetIdentity } from '../identity.js'
import { resetPlatformStatus } from '../platformStatus.js'

// jsdom has no layout: a scroll is a note that it was asked for, not an error in the console
window.scrollTo = vi.fn()

afterEach(() => {
  cleanup()
  window.sessionStorage.clear()
  window.localStorage.clear()
  vi.restoreAllMocks()
  vi.unstubAllGlobals()
  resetPlatformStatus()
  resetIdentity()
})
