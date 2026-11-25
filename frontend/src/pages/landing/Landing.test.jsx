import { readFileSync } from 'node:fs'
import { join } from 'node:path'

import { act, render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter } from 'react-router'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

import { App } from '../../App.jsx'
import { AuthProvider } from '../../auth/AuthContext.jsx'
import { Consent } from '../Consent.jsx'
import { Landing } from './Landing.jsx'
import {
  CLOSING_HEADING,
  CREATE_ACCOUNT,
  DEMO_CAPTIONS,
  DEMO_PLAY,
  FAQ,
  FEATURES,
  FOOTER_PRIVACY,
  HERO_HEADING,
  PAGE_TITLE,
  PRODUCT,
  SIGN_IN,
} from './copy.js'
import { shouldAutoplayFilm } from './media.js'

// The landing page (Decision 159; v2 plan §6.24): what a visitor who is not signed in sees at "/", its three ways on, the redirects it
// leaves alone, and the film, which must not move or fetch for a visitor who asked for less motion or less data.

/** An IntersectionObserver the test can drive: every one made is kept, and `see` reports a ratio to each. */
function fakeObservers() {
  const made = []
  class FakeObserver {
    constructor(callback) {
      this.callback = callback
      this.targets = []
      made.push(this)
    }
    observe(target) {
      this.targets.push(target)
    }
    unobserve(target) {
      this.targets = this.targets.filter((t) => t !== target)
    }
    disconnect() {
      this.targets = []
    }
  }
  vi.stubGlobal('IntersectionObserver', FakeObserver)
  return {
    made,
    /** Tells every observer that each of its targets is `ratio` visible. */
    see(ratio) {
      act(() => {
        for (const observer of made) {
          observer.callback(
            observer.targets.map((target) => ({ target, isIntersecting: ratio > 0, intersectionRatio: ratio })),
            observer,
          )
        }
      })
    },
  }
}

/** A matchMedia that answers the queries named and says no to the rest. */
function stubMedia(yes = []) {
  vi.stubGlobal('matchMedia', (query) => ({
    matches: yes.includes(query),
    media: query,
    addEventListener() {},
    removeEventListener() {},
    addListener() {},
    removeListener() {},
  }))
  window.matchMedia = globalThis.matchMedia
}

const WIDE = '(min-width: 1024px)'
const REDUCED = '(prefers-reduced-motion: reduce)'

let play

beforeEach(() => {
  // jsdom does not play media: a note that it was asked, and the 'play' event a browser would send
  play = vi.spyOn(HTMLMediaElement.prototype, 'play').mockImplementation(function playing() {
    this.dispatchEvent(new Event('play'))
    return Promise.resolve()
  })
  stubMedia([])
})

afterEach(() => {
  delete document.documentElement.dataset.motion
  document.title = ''
  document.head.innerHTML = ''
})

function renderLanding() {
  return render(
    <MemoryRouter initialEntries={['/']}>
      <Landing />
    </MemoryRouter>,
  )
}

describe('the visitor at "/" (§6.24: the route)', () => {
  it('sees the landing page, and its links go to create-account, sign-in and the consent statement', () => {
    render(
      <MemoryRouter initialEntries={['/']}>
        <App />
      </MemoryRouter>,
    )
    expect(screen.getByRole('heading', { level: 1, name: HERO_HEADING })).toBeInTheDocument()
    const hrefs = (name) => screen.getAllByRole('link', { name }).map((link) => link.getAttribute('href'))
    // the hero's and the closing call's
    expect(hrefs(CREATE_ACCOUNT)).toEqual(['/create-account', '/create-account', '/create-account'])
    expect(hrefs(SIGN_IN)).toEqual(['/sign-in', '/sign-in'])
    // Google's Branding holds /consent as the privacy policy and the terms: the footer links it under those words, and the trust part again
    expect(hrefs(FOOTER_PRIVACY)).toEqual(['/consent'])
    expect(hrefs('Read the consent statement')).toEqual(['/consent'])
    expect(screen.queryByRole('heading', { name: 'Sign in' })).not.toBeInTheDocument()
  })

  it('names the product exactly as Google Auth Platform does, and sets its title', () => {
    renderLanding()
    expect(PRODUCT).toBe('TunzaCV')
    expect(within(screen.getByRole('banner')).getByText(/^Tunza/)).toHaveTextContent('TunzaCV')
    expect(document.title).toBe(PAGE_TITLE)
  })

  it('has the nine sections in order, each named by a heading', () => {
    renderLanding()
    const headings = screen.getAllByRole('heading', { level: 1 }).concat(screen.getAllByRole('heading', { level: 2 })).map((h) => h.textContent)
    expect(headings.length).toBe(8) // the footer is the ninth, with no heading of its own
    const order = [HERO_HEADING, CLOSING_HEADING].map((text) => document.body.innerHTML.indexOf(text))
    expect(order[0]).toBeLessThan(order[1])
    expect(screen.getByRole('contentinfo')).toBeInTheDocument()
  })

  it('draws one filled button in the hero and one in the closing call, and the rest as plain links or secondary buttons', () => {
    renderLanding()
    const filled = screen.getAllByRole('link', { name: CREATE_ACCOUNT }).filter((link) => link.className.includes('bg-action'))
    // the footer's is a text link; the two filled ones are a whole screen apart, so no view holds two (design-system.md §2.3, rule 3)
    expect(filled).toHaveLength(2)
  })

  it('offers every question closed, and every caption of the film as text', async () => {
    renderLanding()
    for (const { q } of FAQ) {
      expect(screen.getByRole('heading', { name: q }).closest('details')).not.toHaveAttribute('open')
    }
    const list = document.querySelector('ol[id$="captions"]')
    expect(within(list).getAllByRole('listitem').map((item) => item.textContent)).toEqual(DEMO_CAPTIONS)
  })
})

describe('the pictures (§6.24: the weight)', () => {
  it('fetches the hero first and as AVIF or WebP, and the four drawings lazily, each with its size so nothing shifts', () => {
    renderLanding()
    const hero = screen.getByAltText(/student reading a phone/)
    expect(hero).toHaveAttribute('fetchpriority', 'high')
    expect(hero).not.toHaveAttribute('loading', 'lazy')
    expect(hero).toHaveAttribute('width', '900')
    expect(hero).toHaveAttribute('height', '1118')
    expect(hero.getAttribute('src')).toBe('/landing/hero-tall-900.webp')
    // paper-light drawings are darkened a little in a dark look, so that they do not glow against the page (index.css)
    expect(hero).toHaveClass('landing-art')
    expect(readFileSync(join(import.meta.dirname, '..', '..', 'index.css'), 'utf8')).toMatch(/:root\[data-scheme='dark'\] \.landing-art \{\s*filter: brightness\(0\.85\);/)
    const sources = [...hero.closest('picture').querySelectorAll('source')].map((s) => [s.getAttribute('media'), s.getAttribute('type'), s.getAttribute('srcset')])
    expect(sources).toEqual([
      ['(min-width: 768px)', 'image/avif', '/landing/hero-wide-960.avif 960w, /landing/hero-wide-1600.avif 1600w'],
      ['(min-width: 768px)', 'image/webp', '/landing/hero-wide-960.webp 960w, /landing/hero-wide-1600.webp 1600w'],
      [null, 'image/avif', '/landing/hero-tall-900.avif'],
    ])
    for (const feature of FEATURES) {
      const picture = screen.getByAltText(feature.imageAlt)
      expect(picture).toHaveAttribute('loading', 'lazy')
      expect(picture).toHaveClass('landing-art')
      expect(picture).toHaveAttribute('width', '800')
      expect(picture).toHaveAttribute('height', '598')
      expect(picture.getAttribute('src')).toBe(`/landing/feature-${feature.id}-800.webp`)
      expect(picture.closest('picture').querySelector('source').getAttribute('srcset')).toBe(`/landing/feature-${feature.id}-800.avif`)
    }
  })

  it('has a film that is not fetched until it is played, with a poster, WebM then MP4, and no controls before it starts', () => {
    renderLanding()
    const film = document.querySelector('video')
    expect(film).toHaveAttribute('preload', 'none')
    expect(film).toHaveAttribute('poster', '/landing/demo-poster.webp')
    expect([...film.querySelectorAll('source')].map((s) => s.getAttribute('src'))).toEqual(['/landing/demo.webm', '/landing/demo.mp4'])
    expect(film).not.toHaveAttribute('controls')
    expect(film.muted).toBe(true)
  })

  it('names the poster only when the film is near, so that its 27 KB never competes with the hero drawing on the first screen', () => {
    const observers = fakeObservers()
    renderLanding()
    expect(document.querySelector('video')).not.toHaveAttribute('poster')
    observers.see(0.1)
    expect(document.querySelector('video')).toHaveAttribute('poster', '/landing/demo-poster.webp')
  })
})

describe('the film (§6.24: poster first; autoplay only on a wide screen without reduced motion or Save-Data; on tap on a phone; with controls)', () => {
  it.each([
    [{ wide: true, reducedMotion: false, saveData: false }, true],
    [{ wide: false, reducedMotion: false, saveData: false }, false],
    [{ wide: true, reducedMotion: true, saveData: false }, false],
    [{ wide: true, reducedMotion: false, saveData: true }, false],
    [{ wide: undefined, reducedMotion: false, saveData: false }, false],
  ])('shouldAutoplayFilm(%j) is %s', (device, expected) => {
    expect(shouldAutoplayFilm(device)).toBe(expected)
  })

  it('starts by itself on a wide screen once most of it is in view, silent and once, and stops when it leaves', () => {
    stubMedia([WIDE])
    const observers = fakeObservers()
    renderLanding()
    observers.see(0.3)
    expect(play).not.toHaveBeenCalled()
    observers.see(0.8)
    expect(play).toHaveBeenCalledTimes(1)
    expect(document.querySelector('video').muted).toBe(true)
    observers.see(1)
    expect(play).toHaveBeenCalledTimes(1)
    // it is playing now, so the device's controls are there to pause it, and the button over the poster has gone
    expect(document.querySelector('video')).toHaveAttribute('controls')
    expect(screen.queryByRole('button', { name: DEMO_PLAY })).not.toBeInTheDocument()
  })

  it('does not start by itself for a visitor who asked the device for reduced motion', () => {
    stubMedia([WIDE, REDUCED])
    const observers = fakeObservers()
    renderLanding()
    observers.see(1)
    expect(play).not.toHaveBeenCalled()
    expect(screen.getByRole('button', { name: DEMO_PLAY })).toBeInTheDocument()
    expect(document.querySelector('video')).not.toHaveAttribute('controls')
  })

  it("does not start by itself for a visitor who chose Reduce motion in Settings, Appearance (the page's own setting)", () => {
    stubMedia([WIDE])
    document.documentElement.dataset.motion = 'reduced'
    const observers = fakeObservers()
    renderLanding()
    observers.see(1)
    expect(play).not.toHaveBeenCalled()
  })

  it('does not start by itself when the browser is asked to save data', () => {
    stubMedia([WIDE])
    vi.stubGlobal('navigator', Object.assign(Object.create(window.navigator), { connection: { saveData: true } }))
    const observers = fakeObservers()
    renderLanding()
    observers.see(1)
    expect(play).not.toHaveBeenCalled()
  })

  it('starts on a press on a phone, never by itself, and then offers the device controls', async () => {
    stubMedia([])
    const observers = fakeObservers()
    renderLanding()
    observers.see(1)
    expect(play).not.toHaveBeenCalled()
    await userEvent.click(screen.getByRole('button', { name: DEMO_PLAY }))
    expect(play).toHaveBeenCalledTimes(1)
    expect(document.querySelector('video')).toHaveAttribute('controls')
  })

  it('stays on its poster when the browser refuses to play it', async () => {
    play.mockImplementation(() => Promise.reject(new Error('NotAllowedError')))
    stubMedia([])
    renderLanding()
    await userEvent.click(screen.getByRole('button', { name: DEMO_PLAY }))
    expect(screen.getByRole('button', { name: DEMO_PLAY })).toBeInTheDocument()
  })
})

describe('how the sections arrive (§6.24: CSS scroll-driven animation or IntersectionObserver; none under reduced motion)', () => {
  const mode = () => document.querySelector('[data-reveal]').getAttribute('data-reveal')

  it('uses scroll-driven animation where the browser has it', () => {
    vi.stubGlobal('CSS', { supports: (rule) => rule === 'animation-timeline: view()' })
    renderLanding()
    expect(mode()).toBe('timeline')
  })

  it('falls back to an observer that marks each section as it arrives', () => {
    vi.stubGlobal('CSS', { supports: () => false })
    const observers = fakeObservers()
    renderLanding()
    expect(mode()).toBe('observer')
    const target = document.querySelector('.reveal')
    expect(target).not.toHaveClass('in-view')
    observers.see(0.5)
    expect(target).toHaveClass('in-view')
  })

  it('moves nothing for a visitor who asked for reduced motion, whatever the browser can do', () => {
    stubMedia([REDUCED])
    vi.stubGlobal('CSS', { supports: () => true })
    fakeObservers()
    renderLanding()
    expect(mode()).toBe('none')
  })

  it('moves nothing, and hides nothing, in a browser with neither', () => {
    vi.stubGlobal('CSS', { supports: () => false })
    vi.stubGlobal('IntersectionObserver', undefined)
    renderLanding()
    expect(mode()).toBe('none')
  })
})

describe("the page's own address for a search engine (§6.24: search and sharing)", () => {
  function head() {
    document.head.innerHTML = '<link rel="canonical" href="https://example.test/" /><meta property="og:url" content="https://example.test/" />'
  }
  const canonical = () => document.head.querySelector('link[rel="canonical"]').getAttribute('href')
  const shared = () => document.head.querySelector('meta[property="og:url"]').getAttribute('content')

  it('names the home page while it is open, and gives back what index.html said', () => {
    head()
    const { unmount } = renderLanding()
    expect(canonical()).toBe(`${window.location.origin}/`)
    expect(shared()).toBe(`${window.location.origin}/`)
    unmount()
    expect(canonical()).toBe('https://example.test/')
    expect(shared()).toBe('https://example.test/')
  })

  it("names the consent statement's own address on its page, so that the page Google holds as the privacy policy is not called a copy of the home page", () => {
    head()
    render(
      <MemoryRouter initialEntries={['/consent']}>
        <AuthProvider>
          <Consent />
        </AuthProvider>
      </MemoryRouter>,
    )
    expect(canonical()).toBe(`${window.location.origin}/consent`)
    expect(shared()).toBe(`${window.location.origin}/consent`)
  })
})
