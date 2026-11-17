import '@testing-library/jest-dom/vitest'
import { cleanup, configure } from '@testing-library/react'
import { afterEach, vi } from 'vitest'

import { resetIdentity } from '../identity.js'
import { resetPlatformStatus } from '../platformStatus.js'

// A screen is fetched when it is first opened (lazyScreen), and with the whole suite running at once the first one in a file can take longer
// than the default second to arrive: waiting a little longer (not so long that a test that expects a wait to fail runs past the test limit) stops a slow
// machine from failing a test that is right.
configure({ asyncUtilTimeout: 2500 })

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
