import { useEffect, useId, useRef, useState } from 'react'
import { Link } from 'react-router'

import { Disclosure } from '../../components/Disclosure.jsx'
import { buttonClass } from '../../components/controls.jsx'
import { Brand, TextLink, primaryActionClass } from '../../components/ui.jsx'
import { useCanonical } from '../../canonical.js'
import {
  CLOSING_BODY,
  CLOSING_HEADING,
  CREATE_ACCOUNT,
  DEMO_BODY,
  DEMO_CAPTIONS,
  DEMO_HEADING,
  DEMO_NOTE,
  FAQ,
  FAQ_HEADING,
  FEATURES,
  FEATURES_ASSISTANT,
  FEATURES_HEADING,
  FOOTER_ABOUT,
  FOOTER_CREATE,
  FOOTER_PRIVACY,
  FOOTER_SIGN_IN,
  HERO_BODY,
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

// The landing page at `/` for a visitor who is not signed in (Decision 159; v2 plan §6.24; design-system.md §34). Its words are copy.js, as
// approved; its pictures and film are under /landing/ (public/landing/), which the site serves itself. Only the design system's tokens and
// components are used: one filled button in a view (Create account), plain links for the rest, a `grouped` card for what is set apart.

const PUBLIC_LANDING = '/landing'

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

/** A section of the page: its heading names it, and it keeps the content width and the page's margins (design-system.md §5). */
function Section({ headingId, heading, children }) {
  return (
    <section aria-labelledby={headingId} className="mx-auto flex w-full max-w-wide flex-col gap-8 px-4 py-8 md:px-6 md:py-12">
      <h2 id={headingId} className="max-w-reading text-title-2">
        {heading}
      </h2>
      {children}
    </section>
  )
}

/**
 * The hero's drawing: the tall one on a phone, the wide one from 768 px, which stacks under the words at every width (at 1024 px and over it
 * is the page's full 57 rem, so the 1600 px file is the one a sharp screen asks for); AVIF where the browser has it, WebP where it does not.
 */
function HeroPicture() {
  return (
    <div className="aspect-[900/1118] overflow-hidden rounded-card bg-grouped md:aspect-[1600/894]">
      <picture>
        <source
          media="(min-width: 768px)"
          type="image/avif"
          srcSet={`${PUBLIC_LANDING}/hero-wide-960.avif 960w, ${PUBLIC_LANDING}/hero-wide-1600.avif 1600w`}
          sizes="(min-width: 1024px) 57rem, 100vw"
          width="1600"
          height="894"
        />
        <source
          media="(min-width: 768px)"
          type="image/webp"
          srcSet={`${PUBLIC_LANDING}/hero-wide-960.webp 960w, ${PUBLIC_LANDING}/hero-wide-1600.webp 1600w`}
          sizes="(min-width: 1024px) 57rem, 100vw"
          width="1600"
          height="894"
        />
        <source type="image/avif" srcSet={`${PUBLIC_LANDING}/hero-tall-900.avif`} width="900" height="1118" />
        {/* the largest thing on the first screen: fetched first, never lazily */}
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
    </div>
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

export function Landing() {
  const root = useRef(null)
  const mode = useReveal(root)
  useTitle(PAGE_TITLE)
  useCanonical('/')
  const ids = useId()
  const id = (name) => `${ids}-${name}`

  return (
    <div ref={root} data-reveal={mode} className="flex min-h-dvh flex-col">
      <header className="mx-auto flex w-full max-w-wide items-center px-4 py-3 md:px-6">
        <Brand />
      </header>

      <main>
        {/* 1. The hero: one promise, the way in, and the drawing */}
        <section
          aria-labelledby={id('hero')}
          className="mx-auto flex w-full max-w-wide flex-col gap-8 px-4 pb-8 pt-6 md:px-6 md:pb-12"
        >
          <div className="flex flex-col gap-6">
            <h1 id={id('hero')} className="text-title-1">
              {HERO_HEADING}
            </h1>
            <p className="max-w-reading text-reading">{HERO_BODY}</p>
            <div className="flex flex-wrap gap-3">
              <Link to="/create-account" className={primaryActionClass}>
                {CREATE_ACCOUNT}
              </Link>
              <Link to="/sign-in" className={buttonClass('secondary')}>
                {SIGN_IN}
              </Link>
            </div>
          </div>
          <HeroPicture />
        </section>

        {/* 2. The problem: three plain lines, one to a row, not a sequence */}
        <Section headingId={id('problem')} heading={PROBLEM_HEADING}>
          <ul className="reveal flex max-w-content flex-col gap-3 rounded-card bg-grouped p-4">
            {PROBLEM_LINES.map((line, index) => (
              <li key={line} className={`text-reading ${index === 0 ? '' : 'border-t border-separator pt-3'}`}>
                {line}
              </li>
            ))}
          </ul>
        </Section>

        {/* 3. The film, and its captions as text */}
        <Section headingId={id('demo')} heading={DEMO_HEADING}>
          <div className="reveal flex flex-col gap-6">
            <p className="max-w-reading text-reading">{DEMO_BODY}</p>
            <div className="w-full max-w-content">
              <DemoFilm labelledBy={id('demo')} captionsId={id('captions')} />
            </div>
            <div className="flex max-w-reading flex-col gap-3">
              <p className="text-subhead text-text-secondary">{DEMO_NOTE}</p>
              <ol id={id('captions')} className="flex list-decimal flex-col gap-2 pl-6 text-subhead marker:text-text-secondary">
                {DEMO_CAPTIONS.map((caption) => (
                  <li key={caption}>{caption}</li>
                ))}
              </ol>
            </div>
          </div>
        </Section>

        {/* 4. What it does: four parts, each a drawing and two lines, and the assistant that runs through them */}
        <Section headingId={id('features')} heading={FEATURES_HEADING}>
          <div className="grid gap-8 md:grid-cols-2">
            {FEATURES.map((feature) => (
              <article key={feature.id} className="reveal flex flex-col gap-4">
                <FeaturePicture id={feature.id} alt={feature.imageAlt} />
                <div className="flex flex-col gap-2">
                  <h3 className="text-title-3">{feature.title}</h3>
                  {feature.lines.map((line) => (
                    <p key={line} className="text-reading">
                      {line}
                    </p>
                  ))}
                </div>
              </article>
            ))}
          </div>
          <p className="reveal max-w-reading text-reading text-text-secondary">{FEATURES_ASSISTANT}</p>
        </Section>

        {/* 5. How it works: the one sequence on the page, so the one place numbers stand */}
        <Section headingId={id('steps')} heading={STEPS_HEADING}>
          <ol className="reveal grid gap-6 md:grid-cols-3">
            {STEPS.map((step, index) => (
              <li key={step.title} className="flex items-start gap-3">
                <span
                  aria-hidden="true"
                  className="flex size-8 shrink-0 items-center justify-center rounded-full bg-grouped text-subhead font-semibold tabular-nums"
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
        </Section>

        {/* 6. Trust: what it costs, where its facts come from, and what it does with a student's data */}
        <Section headingId={id('trust')} heading={TRUST_HEADING}>
          <ul className="reveal grid gap-4 md:grid-cols-2">
            {TRUST.map((item) => (
              <li key={item.id} className="flex flex-col items-start gap-2 rounded-card bg-grouped p-4">
                <h3 className="text-headline">{item.title}</h3>
                <p className="text-reading">{item.body}</p>
                {item.link && <TextLink to={item.link.to}>{item.link.label}</TextLink>}
              </li>
            ))}
          </ul>
        </Section>

        {/* 7. Questions, answered from the platform guide; each closed, so the six can be read at once */}
        <Section headingId={id('faq')} heading={FAQ_HEADING}>
          <div className="reveal flex max-w-content flex-col gap-3">
            {FAQ.map((item) => (
              <Disclosure key={item.q} title={item.q} memoryKey={`landing:${item.q}`} titleClass="text-headline">
                <p className="max-w-reading text-reading">{item.a}</p>
              </Disclosure>
            ))}
          </div>
        </Section>

        {/* 8. The closing call: the view's one filled button, a screen below the hero's */}
        <section aria-labelledby={id('closing')} className="mx-auto w-full max-w-wide px-4 py-8 md:px-6 md:py-12">
          <div className="reveal flex flex-col items-start gap-4 rounded-card bg-grouped p-6 md:p-8">
            <h2 id={id('closing')} className="max-w-reading text-title-2">
              {CLOSING_HEADING}
            </h2>
            <p className="max-w-reading text-reading">{CLOSING_BODY}</p>
            <Link to="/create-account" className={primaryActionClass}>
              {CREATE_ACCOUNT}
            </Link>
          </div>
        </section>
      </main>

      {/* 9. The footer: the consent statement is the privacy policy and the terms (Google's Branding names /consent for both) */}
      <footer className="mt-auto border-t border-separator">
        <div className="mx-auto flex w-full max-w-wide flex-col gap-4 px-4 py-8 md:px-6">
          <p className="max-w-reading text-subhead text-text-secondary">{FOOTER_ABOUT}</p>
          <nav aria-label="About this site" className="flex flex-wrap gap-x-6">
            <TextLink to="/consent">{FOOTER_PRIVACY}</TextLink>
            <TextLink to="/sign-in">{FOOTER_SIGN_IN}</TextLink>
            <TextLink to="/create-account">{FOOTER_CREATE}</TextLink>
          </nav>
        </div>
      </footer>
    </div>
  )
}
