import { Check } from 'lucide-react'
import { useEffect, useId, useRef, useState } from 'react'
import { Link } from 'react-router'

import { Disclosure } from '../../components/Disclosure.jsx'
import { buttonClass } from '../../components/controls.jsx'
import { LogoMark } from '../../components/LogoMark.jsx'
import { Brand, TextLink } from '../../components/ui.jsx'
import { useCanonical } from '../../canonical.js'
import {
  CLOSING_BODY,
  CLOSING_HEADING,
  CREATE_ACCOUNT,
  DEMO_CHAPTERS,
  DEMO_CHAPTERS_LABEL,
  DEMO_FINE_PRINT,
  DEMO_HEADING,
  FAQ,
  FAQ_HEADING,
  FEATURES,
  FEATURES_ASSISTANT,
  FEATURES_HEADING,
  FOOTER_ABOUT,
  FOOTER_PRIVACY,
  HERO_BODY,
  HERO_FACTS,
  HERO_HEADING,
  HERO_IMAGE_ALT,
  PAGE_TITLE,
  PROBLEM_HEADING,
  PROBLEM_LINES,
  SIGN_IN,
  STEPS,
  STEPS_HEADING,
  TRUST,
  TRUST_HEADING,
} from './copy.js'
import { DemoFilm } from './DemoFilm.jsx'
import { revealMode } from './media.js'

// The landing page at `/` for a visitor who is not signed in (Decision 159; v2 plan §6.24; design-system.md §34). Its words are copy.js; its drawings,
// the real screens laid over them and its film are under /landing/ (public/landing/), which the site serves itself. The sections are in the order the
// plan sets: the first screen, where most students start, the film, what it does, how it works, what it does with the student's data, the questions,
// and the closing call. Each band after the first begins with a soft wave edge in its own colour, so that the sections flow into each other.

const PUBLIC_LANDING = '/landing'

/** How tall each real screen is at its 750 px width (make_screens.py in frontend/landing-source), so that a picture takes its room before it loads. */
const SCREEN_HEIGHT = { direction: 555, careers: 535, cv: 555, interview: 537 }

/**
 * How the sections come into view (media.js `revealMode`): the mode is written on the page's root, where index.css reads it, and in
 * `observer` mode each `.reveal` gets `in-view` as it arrives. Nothing is hidden until this has decided there is something to show it.
 */
function useReveal(root) {
  const [mode, setMode] = useState('none')
  useEffect(() => {
    const next = revealMode()
    setMode(next)
    if (next !== 'observer') {
      return undefined
    }
    const observer = new IntersectionObserver(
      (entries) => {
        for (const entry of entries) {
          if (entry.isIntersecting) {
            entry.target.classList.add('in-view')
            observer.unobserve(entry.target)
          }
        }
      },
      { rootMargin: '0px 0px -10% 0px' },
    )
    for (const node of root.current.querySelectorAll('.reveal')) {
      observer.observe(node)
    }
    return () => observer.disconnect()
  }, [root])
  return mode
}

/** The page's title while it is open; what the page had (index.html's, the same words) comes back when the visitor goes on. */
function useTitle(title) {
  useEffect(() => {
    const before = document.title
    document.title = title
    return () => {
      document.title = before
    }
  }, [title])
}

/** How far down the screen the bar reaches, in px: a button that has gone under it counts as gone off the top. */
const BAR_EDGE = 60

/**
 * Whether the bar offers its own Create account. The page has two (under the hero's words and in the closing call), and the bar's joins them only
 * while neither is on the screen, so one is always within reach and a view never holds two filled buttons (design-system.md §2.3, rule 3). A browser
 * without IntersectionObserver never shows it: the page's two are still there.
 */
function useBarCreateAccount(hero, closing) {
  const [show, setShow] = useState(false)
  useEffect(() => {
    if (typeof IntersectionObserver !== 'function') {
      return undefined
    }
    const seen = { hero: true, closing: false }
    let past = false
    const observer = new IntersectionObserver(
      (entries) => {
        for (const entry of entries) {
          if (entry.target === hero.current) {
            seen.hero = entry.isIntersecting
            // gone off the top of the screen, not yet to come on at the bottom of a short one
            past = !entry.isIntersecting && (entry.boundingClientRect?.bottom ?? 0) < BAR_EDGE
          } else if (entry.target === closing.current) {
            seen.closing = entry.isIntersecting
          }
        }
        setShow(past && !seen.hero && !seen.closing)
      },
      { rootMargin: `-${BAR_EDGE}px 0px 0px 0px` },
    )
    observer.observe(hero.current)
    observer.observe(closing.current)
    return () => observer.disconnect()
  }, [hero, closing])
  return show
}

/**
 * A band's soft wave edge, in the band's own colour (`fill`), laid over the foot of the section above it (index.css `.landing-wave`). It is the same
 * shape at every edge, and where two sections share a colour it is not drawn at all. Decoration, so it is hidden from assistive technology.
 */
function Wave({ fill }) {
  return (
    <svg aria-hidden="true" focusable="false" viewBox="0 0 1200 100" preserveAspectRatio="none" className={`landing-wave ${fill}`}>
      <path d="M0 100V58C200 8 400 8 600 52S1000 96 1200 46V100Z" />
    </svg>
  )
}

/** The hero's drawing, the tall one at every width, AVIF where the browser has it and WebP where it does not; the largest thing on the first screen, fetched first. */
function HeroPicture() {
  return (
    <picture>
      <source type="image/avif" srcSet={`${PUBLIC_LANDING}/hero-tall-900.avif`} width="900" height="1118" />
      <img
        src={`${PUBLIC_LANDING}/hero-tall-900.webp`}
        width="900"
        height="1118"
        alt={HERO_IMAGE_ALT}
        fetchPriority="high"
        decoding="async"
        className="landing-art size-full object-cover"
      />
    </picture>
  )
}

/** One of the four drawings (800 px wide, 4:3): lazily, because every one of them is below the first screen. */
function FeaturePicture({ id, alt }) {
  return (
    <picture>
      <source type="image/avif" srcSet={`${PUBLIC_LANDING}/feature-${id}-800.avif`} width="800" height="598" />
      <img
        src={`${PUBLIC_LANDING}/feature-${id}-800.webp`}
        width="800"
        height="598"
        alt={alt}
        loading="lazy"
        decoding="async"
        className="landing-art aspect-[800/598] w-full rounded-card bg-grouped object-cover"
      />
    </picture>
  )
}

/**
 * A real screen of the platform (the Warm look, light, as it is: it is a recording of the platform, so it is never darkened). The first screen's is
 * fetched after the drawing, which is the largest thing there, and every other one lazily.
 */
function Screen({ part, first = false }) {
  return (
    <picture>
      <source type="image/avif" srcSet={`${PUBLIC_LANDING}/screen-${part.id}-750.avif`} width="750" height={SCREEN_HEIGHT[part.id]} />
      <img
        src={`${PUBLIC_LANDING}/screen-${part.id}-750.webp`}
        width="750"
        height={SCREEN_HEIGHT[part.id]}
        alt={part.screenAlt}
        loading={first ? undefined : 'lazy'}
        fetchPriority={first ? 'low' : undefined}
        decoding="async"
        className="block h-auto w-full"
      />
    </picture>
  )
}

export function Landing() {
  const root = useRef(null)
  const heroCreate = useRef(null)
  const closingCreate = useRef(null)
  const mode = useReveal(root)
  const barCreate = useBarCreateAccount(heroCreate, closingCreate)
  useTitle(PAGE_TITLE)
  useCanonical('/')
  const ids = useId()
  const id = (name) => `${ids}-${name}`
  const [problemLead, ...problemRest] = PROBLEM_LINES
  const careers = FEATURES.find((part) => part.id === 'careers')

  return (
    <div ref={root} data-reveal={mode} className="landing flex min-h-dvh flex-col overflow-x-clip">
      {/* The bar stays on screen: the brand, Sign in, and Create account while no other Create account is in view. The only place Sign in is. */}
      <header className="glass sticky top-0 z-10 border-b border-separator pt-[env(safe-area-inset-top)]">
        <div className="mx-auto flex min-h-14 w-full max-w-landing items-center justify-between gap-3 px-4 md:px-6">
          <Brand />
          <nav aria-label="Account" className="flex items-center gap-1">
            <TextLink to="/sign-in">{SIGN_IN}</TextLink>
            {barCreate && (
              <Link to="/create-account" className={buttonClass('primary', 'landing-bar-cta')}>
                {CREATE_ACCOUNT}
              </Link>
            )}
          </nav>
        </div>
      </header>

      <main>
        {/* 1. The first screen: one promise, the way in, three facts a student weighs, and the drawing with a real screen of the platform over it */}
        <section aria-labelledby={id('hero')} className="landing-hero landing-split mx-auto grid w-full max-w-landing gap-8 px-4 md:grid-cols-2 md:items-center md:px-6">
          <div className="flex flex-col gap-6">
            <h1 id={id('hero')} className="text-balance text-display-1">
              {HERO_HEADING}
            </h1>
            <p className="max-w-reading text-reading">{HERO_BODY}</p>
            <div>
              <Link ref={heroCreate} to="/create-account" className={buttonClass('primary')}>
                {CREATE_ACCOUNT}
              </Link>
            </div>
            <ul className="flex flex-col gap-2 text-subhead text-text-secondary">
              {HERO_FACTS.map((fact) => (
                <li key={fact} className="flex items-center gap-2">
                  <Check aria-hidden="true" strokeWidth={1.75} className="size-[1.25em] shrink-0" />
                  {fact}
                </li>
              ))}
            </ul>
          </div>
          <div className="relative mb-8 md:mb-0">
            <div className="aspect-[900/1000] overflow-hidden rounded-card bg-grouped md:aspect-[4/4.5]">
              <HeroPicture />
            </div>
            <figure className="landing-hero-screen overflow-hidden rounded-card shadow-float">
              <Screen part={careers} first />
            </figure>
          </div>
        </section>

        {/* 2. Where most students start: the first line set large on a sand band, the other two beside it */}
        <section aria-labelledby={id('problem')} className="landing-band relative bg-grouped">
          <Wave fill="fill-grouped" />
          <div className="reveal mx-auto flex w-full max-w-landing flex-col gap-6 px-4 md:px-6">
            <h2 id={id('problem')} className="text-subhead font-semibold text-text-secondary">
              {PROBLEM_HEADING}
            </h2>
            <p className="max-w-content text-balance text-display-2">{problemLead}</p>
            <div className="grid gap-4 text-reading text-text-secondary md:grid-cols-2 md:gap-12">
              {problemRest.map((line) => (
                <p key={line}>{line}</p>
              ))}
            </div>
          </div>
        </section>

        {/* 3. The film: its poster and play button, its four chapters as text, and the fine print, which says what is real in it */}
        <section aria-labelledby={id('demo')} className="landing-band-s relative bg-page">
          <Wave fill="fill-page" />
          <div className="reveal mx-auto flex w-full max-w-landing flex-col gap-6 px-4 md:px-6">
            <h2 id={id('demo')} className="text-balance text-display-2">
              {DEMO_HEADING}
            </h2>
            <div className="w-full max-w-wide">
              <DemoFilm labelledBy={id('demo')} describedBy={`${id('chapters')} ${id('fine-print')}`} />
            </div>
            <ol id={id('chapters')} aria-label={DEMO_CHAPTERS_LABEL} className="grid max-w-wide gap-3 sm:grid-cols-2 lg:grid-cols-4">
              {DEMO_CHAPTERS.map((chapter, index) => (
                <li key={chapter.id} className="flex flex-col gap-4 rounded-card bg-grouped p-4">
                  <div className="flex items-center gap-3">
                    <span
                      aria-hidden="true"
                      className="flex size-8 shrink-0 items-center justify-center rounded-full bg-text text-subhead font-semibold tabular-nums text-page"
                    >
                      {index + 1}
                    </span>
                    <h3 className="text-headline">{chapter.name}</h3>
                  </div>
                  <ul className="landing-beats flex flex-col gap-3 text-subhead">
                    {chapter.captions.map((caption) => (
                      <li key={caption}>{caption}</li>
                    ))}
                  </ul>
                </li>
              ))}
            </ol>
            <p id={id('fine-print')} className="max-w-reading text-subhead text-text-secondary">
              {DEMO_FINE_PRINT}
            </p>
          </div>
        </section>

        {/* 4. What it does: four rows on alternating bands, each a drawing with a real screen laid over it and its two lines beside it */}
        <section aria-labelledby={id('parts')}>
          <div className="landing-parts-head mx-auto w-full max-w-landing px-4 pt-2 md:px-6">
            <h2 id={id('parts')} className="text-balance text-display-2">
              {FEATURES_HEADING}
            </h2>
          </div>
          {FEATURES.map((part, index) => {
            const sand = index % 2 === 0
            const flipped = index % 2 === 1
            return (
              <article key={part.id} className={`landing-row relative ${sand ? 'bg-grouped' : 'bg-page'} ${flipped ? 'landing-row-alt' : ''}`}>
                <Wave fill={sand ? 'fill-grouped' : 'fill-page'} />
                <div className="landing-split reveal mx-auto grid w-full max-w-landing items-center gap-6 px-4 md:grid-cols-2 md:px-6">
                  <div className={`relative mb-8 md:mb-0 ${flipped ? 'md:order-2' : ''}`}>
                    <FeaturePicture id={part.id} alt={part.imageAlt} />
                    <figure className="landing-row-screen overflow-hidden rounded-card shadow-float">
                      <Screen part={part} />
                    </figure>
                  </div>
                  <div className="flex flex-col gap-3">
                    <h3 className="text-balance text-display-3">{part.title}</h3>
                    {part.lines.map((line) => (
                      <p key={line} className="max-w-reading text-reading">
                        {line}
                      </p>
                    ))}
                  </div>
                </div>
              </article>
            )
          })}
          <div className="landing-parts-note mx-auto w-full max-w-landing px-4 pt-12 md:px-6">
            <p className="reveal max-w-reading text-reading text-text-secondary">{FEATURES_ASSISTANT}</p>
          </div>
        </section>

        {/* 5. How it works: the one sequence on the page, so the one place numbers stand, on a sand band */}
        <section aria-labelledby={id('steps')} className="landing-band relative bg-grouped">
          <Wave fill="fill-grouped" />
          <div className="reveal mx-auto flex w-full max-w-landing flex-col gap-8 px-4 md:px-6">
            <h2 id={id('steps')} className="text-balance text-display-2">
              {STEPS_HEADING}
            </h2>
            <ol className="grid gap-6 md:grid-cols-3 md:gap-8">
              {STEPS.map((step, index) => (
                <li key={step.title} className="flex items-start gap-3">
                  <span
                    aria-hidden="true"
                    className="flex size-8 shrink-0 items-center justify-center rounded-full bg-page text-subhead font-semibold tabular-nums"
                  >
                    {index + 1}
                  </span>
                  <div className="flex min-w-0 flex-col gap-1">
                    <h3 className="text-headline">{step.title}</h3>
                    <p className="text-reading text-text-secondary">{step.body}</p>
                  </div>
                </li>
              ))}
            </ol>
          </div>
        </section>

        {/* 6. What it does with a student: a list, each line a thing it promises (what it will not do is in the questions) */}
        <section aria-labelledby={id('trust')} className="landing-band-s relative bg-page">
          <Wave fill="fill-page" />
          <div className="reveal mx-auto flex w-full max-w-landing flex-col gap-6 px-4 md:px-6">
            <h2 id={id('trust')} className="text-balance text-display-2">
              {TRUST_HEADING}
            </h2>
            <ul className="max-w-wide border-t border-separator">
              {TRUST.map((item) => (
                <li key={item.id} className="grid gap-2 border-b border-separator py-4 md:grid-cols-[5fr_7fr] md:gap-8">
                  <h3 className="flex items-start gap-3 text-title-3">
                    <span className="flex h-[1.5625rem] shrink-0 items-center">
                      <Check aria-hidden="true" strokeWidth={1.75} className="size-[1.25em]" />
                    </span>
                    {item.title}
                  </h3>
                  <div className="flex flex-col items-start gap-2">
                    <p className="max-w-reading text-reading">{item.body}</p>
                    {item.link && <TextLink to={item.link.to}>{item.link.label}</TextLink>}
                  </div>
                </li>
              ))}
            </ul>
          </div>
        </section>

        {/* 7. Questions, answered from the platform guide; each closed, so the six can be read at once */}
        <section aria-labelledby={id('faq')} className="landing-band-s">
          <div className="reveal mx-auto flex w-full max-w-landing flex-col gap-6 px-4 md:px-6">
            <h2 id={id('faq')} className="text-balance text-display-2">
              {FAQ_HEADING}
            </h2>
            <div className="flex max-w-content flex-col gap-3">
              {FAQ.map((item) => (
                <Disclosure key={item.q} title={item.q} memoryKey={`landing:${item.q}`} titleClass="text-headline">
                  <p className="max-w-reading text-reading">{item.a}</p>
                </Disclosure>
              ))}
            </div>
          </div>
        </section>

        {/* 8. The closing call: the green tint, the one filled button in view (the hero's is far above, and the bar's has left) */}
        <section aria-labelledby={id('closing')} className="landing-band relative bg-action-tint text-center">
          <Wave fill="fill-action-tint" />
          <div className="reveal mx-auto flex w-full max-w-landing flex-col items-center gap-6 px-4 md:px-6">
            <LogoMark size={44} />
            <h2 id={id('closing')} className="text-balance text-display-2">
              {CLOSING_HEADING}
            </h2>
            <p className="max-w-reading text-reading">{CLOSING_BODY}</p>
            <Link ref={closingCreate} to="/create-account" className={buttonClass('primary')}>
              {CREATE_ACCOUNT}
            </Link>
          </div>
        </section>
      </main>

      {/* 9. The footer: the consent statement is the privacy policy and the terms (Google's Branding names /consent for both) */}
      <footer className="relative mt-auto bg-page">
        <Wave fill="fill-page" />
        <div className="mx-auto flex w-full max-w-landing flex-col gap-3 px-4 py-8 md:px-6">
          <p className="max-w-reading text-subhead text-text-secondary">{FOOTER_ABOUT}</p>
          <nav aria-label="About this site">
            <TextLink to="/consent">{FOOTER_PRIVACY}</TextLink>
          </nav>
        </div>
      </footer>
    </div>
  )
}
