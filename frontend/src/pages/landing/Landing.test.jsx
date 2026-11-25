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
  DEMO_CHAPTERS,
  DEMO_CHAPTERS_LABEL,
  DEMO_FINE_PRINT,
  DEMO_HEADING,
  DEMO_PLAY,
  FAQ,
  FAQ_HEADING,
  FEATURES,
  FEATURES_ASSISTANT,
  FEATURES_HEADING,
  FOOTER_PRIVACY,
  HERO_BODY,
  HERO_FACTS,
  HERO_HEADING,
  PAGE_TITLE,
  PROBLEM_HEADING,
  PRODUCT,
  SIGN_IN,
  STEPS_HEADING,
  TRUST_HEADING,
} from './copy.js'
import { shouldAutoplayFilm } from './media.js'

// The landing page (Decision 159; v2 plan §6.24; its second release, design-system.md §34): what a visitor who is not signed in sees at "/", its ways
// on, the redirects it leaves alone, the bar's Create account, the film, which must not move or fetch for a visitor who asked for less motion or less
// data, and the real screens and wave edges of its look.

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
    /** Tells the observers that watch `target` how much of it is seen, and where its bottom edge is (in px from the top of the screen). */
    seeTarget(target, { ratio, bottom }) {
      act(() => {
        for (const observer of made) {
          if (observer.targets.includes(target)) {
            observer.callback([{ target, isIntersecting: ratio > 0, intersectionRatio: ratio, boundingClientRect: { bottom } }], observer)
          }
        }
      })
    },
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
    // the hero's and the closing call's; the bar's joins them only while neither is on the screen
    expect(hrefs(CREATE_ACCOUNT)).toEqual(['/create-account', '/create-account'])
    // Sign in is in the bar and nowhere else
    expect(hrefs(SIGN_IN)).toEqual(['/sign-in'])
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

  it("has the sections in the plan's order, each named by a heading, and a footer", () => {
    renderLanding()
    const headings = [...document.querySelectorAll('h1, h2')].map((heading) => heading.textContent)
    expect(headings).toEqual([HERO_HEADING, PROBLEM_HEADING, DEMO_HEADING, FEATURES_HEADING, STEPS_HEADING, TRUST_HEADING, FAQ_HEADING, CLOSING_HEADING])
    expect(screen.getByRole('contentinfo')).toBeInTheDocument()
  })

  it('says what the product is in one sentence at the top, and leaves the four parts to the part below it', () => {
    renderLanding()
    expect(HERO_BODY).toBe('TunzaCV is a careers service for university students in Kenya.')
    expect(screen.getByText(HERO_BODY)).toBeInTheDocument()
    expect(screen.queryByText(/coach your CV for a real job and practise the interview, in one place/)).not.toBeInTheDocument()
    // three facts under the hero's button, in the words of the trust part, which keeps them all
    const facts = within(screen.getByRole('heading', { level: 1 }).closest('section')).getAllByRole('listitem').map((item) => item.textContent)
    expect(facts).toEqual(HERO_FACTS)
    expect(HERO_FACTS).toEqual(['Free to use', 'Kenyan facts come with a source', 'Download it or delete it'])
  })

  it('draws a filled button in the hero and one in the closing call, a screen or more apart, and Sign in and the footer as plain links', () => {
    renderLanding()
    const create = screen.getAllByRole('link', { name: CREATE_ACCOUNT })
    expect(create).toHaveLength(2)
    for (const link of create) {
      expect(link.className).toContain('bg-action')
    }
    expect(create[0].closest('section')).toBe(screen.getByRole('heading', { level: 1 }).closest('section'))
    expect(create[1].closest('section')).toBe(screen.getByRole('heading', { name: CLOSING_HEADING }).closest('section'))
    expect(screen.getByRole('link', { name: SIGN_IN }).className).not.toContain('bg-action')
    // the footer holds the privacy link and nothing else to press
    expect(
      within(screen.getByRole('contentinfo'))
        .getAllByRole('link')
        .map((link) => link.textContent),
    ).toEqual([FOOTER_PRIVACY])
  })

  it('offers every question closed, and every caption of the film as text under its four chapters', () => {
    renderLanding()
    for (const { q } of FAQ) {
      expect(screen.getByRole('heading', { name: q }).closest('details')).not.toHaveAttribute('open')
    }
    const chapters = screen.getByRole('list', { name: DEMO_CHAPTERS_LABEL })
    const cards = within(chapters)
      .getAllByRole('heading', { level: 3 })
      .map((heading) => heading.closest('li'))
    expect(cards.map((card) => within(card).getByRole('heading').textContent)).toEqual(['Direction', 'Careers', 'CV', 'Interview'])
    expect(cards.map((card) => within(card.querySelector('ul')).getAllByRole('listitem').map((item) => item.textContent))).toEqual(
      DEMO_CHAPTERS.map((chapter) => chapter.captions),
    )
  })

  it('says under the film what is real in it, and has no paragraph above it', () => {
    renderLanding()
    expect(screen.getByText(DEMO_FINE_PRINT)).toBeInTheDocument()
    expect(DEMO_FINE_PRINT).toMatch(/shown with their permission/)
    expect(DEMO_FINE_PRINT).toMatch(/the CV and the job advert in it are invented/)
    expect(DEMO_FINE_PRINT).toMatch(/the drawings between screens are illustrations/)
    expect(DEMO_FINE_PRINT).toMatch(/It ends on a card that reads: TunzaCV\. Career guidance for Kenyan university students\.$/)
    expect(screen.queryByText(/A student goes from not sure to practising an interview/)).not.toBeInTheDocument()
    // a reader who cannot see the film is told its words and what is real in it
    const described = document.querySelector('video').getAttribute('aria-describedby').split(' ')
    expect(described).toHaveLength(2)
    expect(document.getElementById(described[0])).toBe(screen.getByRole('list', { name: DEMO_CHAPTERS_LABEL }))
    expect(document.getElementById(described[1])).toHaveTextContent(DEMO_FINE_PRINT)
  })

  it('gives each of the four parts its title and two lines, and says once that the assistant runs through all four', () => {
    renderLanding()
    for (const part of FEATURES) {
      expect(screen.getByRole('heading', { level: 3, name: part.title })).toBeInTheDocument()
      for (const line of part.lines) {
        expect(screen.getByText(line)).toBeInTheDocument()
      }
    }
    expect(screen.getAllByText(FEATURES_ASSISTANT)).toHaveLength(1)
  })
})

describe("the bar's Create account (design-system.md §2.3, rule 3: one filled button in a view)", () => {
  const barLinks = () => within(screen.getByRole('banner')).queryAllByRole('link', { name: CREATE_ACCOUNT })

  it("is not there while the hero's button is on the screen, and comes when that has gone off the top and the closing call is not yet in view", () => {
    const observers = fakeObservers()
    renderLanding()
    const [hero, closing] = screen.getAllByRole('link', { name: CREATE_ACCOUNT })
    expect(barLinks()).toHaveLength(0)
    observers.seeTarget(hero, { ratio: 0, bottom: -300 })
    expect(barLinks()).toHaveLength(1)
    expect(barLinks()[0]).toHaveAttribute('href', '/create-account')
    expect(barLinks()[0].className).toContain('bg-action')
    // back up the page: the hero's own is the one in view again
    observers.seeTarget(hero, { ratio: 1, bottom: 300 })
    expect(barLinks()).toHaveLength(0)
    // and at the foot, where the closing call's is in view, the bar lets go of its own
    observers.seeTarget(hero, { ratio: 0, bottom: -300 })
    expect(barLinks()).toHaveLength(1)
    observers.seeTarget(closing, { ratio: 1, bottom: 700 })
    expect(barLinks()).toHaveLength(0)
  })

  it("is not offered before the hero's button has come on the screen, when a short screen has it below the fold", () => {
    const observers = fakeObservers()
    renderLanding()
    const [hero] = screen.getAllByRole('link', { name: CREATE_ACCOUNT })
    observers.seeTarget(hero, { ratio: 0, bottom: 900 })
    expect(barLinks()).toHaveLength(0)
  })

  it("never comes in a browser without IntersectionObserver, which still has the hero's and the closing call's", () => {
    vi.stubGlobal('IntersectionObserver', undefined)
    renderLanding()
    expect(screen.getAllByRole('link', { name: CREATE_ACCOUNT })).toHaveLength(2)
    expect(barLinks()).toHaveLength(0)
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
    // the one drawing for every width (the first screen is split, so it no longer has a wide one)
    const sources = [...hero.closest('picture').querySelectorAll('source')].map((s) => [s.getAttribute('media'), s.getAttribute('type'), s.getAttribute('srcset')])
    expect(sources).toEqual([[null, 'image/avif', '/landing/hero-tall-900.avif']])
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

  it('lays a real screen of the platform over the hero and over each of the four drawings, as AVIF or WebP at its own size, never darkened', () => {
    renderLanding()
    const heights = { direction: '555', careers: '535', cv: '555', interview: '537' }
    for (const part of FEATURES) {
      const found = screen.getAllByAltText(part.screenAlt)
      // the careers list is on the first screen as well as in its row
      expect(found).toHaveLength(part.id === 'careers' ? 2 : 1)
      for (const picture of found) {
        expect(picture.getAttribute('src')).toBe(`/landing/screen-${part.id}-750.webp`)
        expect(picture.closest('picture').querySelector('source').getAttribute('srcset')).toBe(`/landing/screen-${part.id}-750.avif`)
        expect(picture).toHaveAttribute('width', '750')
        expect(picture).toHaveAttribute('height', heights[part.id])
        expect(picture).not.toHaveClass('landing-art')
      }
      // the row's screen is lazy; the first screen's is fetched after the drawing, which is the largest thing there
      expect(found[found.length - 1]).toHaveAttribute('loading', 'lazy')
      if (part.id === 'careers') {
        expect(found[0]).toHaveAttribute('fetchpriority', 'low')
        expect(found[0]).not.toHaveAttribute('loading', 'lazy')
      }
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

describe('the sections flow into each other (design-system.md §34)', () => {
  it("begins each band that changes colour with a wave edge in that band's own colour, hidden from assistive technology", () => {
    renderLanding()
    const waves = [...document.querySelectorAll('svg.landing-wave')]
    // the problem band, the film, the four rows, how it works, the trust list, the closing call and the footer; the questions share the list's colour and have none
    expect(waves).toHaveLength(10)
    for (const wave of waves) {
      expect(wave).toHaveAttribute('aria-hidden', 'true')
      const fill = [...wave.classList].find((name) => name.startsWith('fill-')).slice('fill-'.length)
      expect(wave.parentElement.className, `the section that holds a ${fill} wave`).toContain(`bg-${fill}`)
    }
  })

  it('alternates the four rows between a sand band and the page, so that each edge between them is seen', () => {
    renderLanding()
    const rows = [...document.querySelectorAll('article')]
    expect(rows).toHaveLength(FEATURES.length)
    expect(rows.map((row) => (row.className.includes('bg-grouped') ? 'sand' : 'page'))).toEqual(['sand', 'page', 'sand', 'page'])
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
