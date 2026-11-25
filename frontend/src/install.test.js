// What makes the product installable and cacheable (Sprint 8C.5; design-system.md §25): a manifest with the product's name and colours, icons
// that exist at the sizes they claim, the page's links to them, and the edge's cache rules. No offline mode: there is no service worker.

import { existsSync, readdirSync, readFileSync, statSync } from 'node:fs'
import { join } from 'node:path'
import { describe, expect, it } from 'vitest'

import { FEATURES, OG_DESCRIPTION, OG_IMAGE_ALT, OG_TITLE, PAGE_DESCRIPTION, PAGE_TITLE } from './pages/landing/copy.js'
import { PRODUCT_NAME } from './routes.js'

const FRONTEND = join(import.meta.dirname, '..')
const PUBLIC = join(FRONTEND, 'public')
const read = (path) => readFileSync(path, 'utf8')
const manifest = JSON.parse(read(join(PUBLIC, 'manifest.webmanifest')))
const page = read(join(FRONTEND, 'index.html'))
const caddy = read(join(FRONTEND, '..', 'caddy', 'frontend.static.caddy'))

/** A PNG's width and height are the two big-endian numbers after its 8-byte signature and the IHDR chunk's header. */
function pngSize(path) {
  const bytes = readFileSync(path)
  expect(bytes.subarray(1, 4).toString('latin1')).toBe('PNG')
  return [bytes.readUInt32BE(16), bytes.readUInt32BE(20)]
}

describe('the web manifest', () => {
  it('names the product and starts it as an app on its own screen', () => {
    expect(manifest.name).toBe(PRODUCT_NAME)
    expect(manifest.short_name).toBe(PRODUCT_NAME)
    expect(manifest.display).toBe('standalone')
    expect(manifest.start_url).toBe('/')
    expect(manifest.scope).toBe('/')
  })

  it("uses the Warm look's page colour for the splash and the bar, the one the page itself starts with", () => {
    expect(manifest.background_color).toBe('#faf8f4')
    expect(manifest.theme_color).toBe('#faf8f4')
    expect(page).toContain('<meta name="theme-color" content="#faf8f4" />')
    expect(read(join(FRONTEND, 'src', 'palettes.css'))).toContain('--theme-page: #faf8f4;')
  })

  it('has icons that exist at the sizes they claim, one of them for a masked shape', () => {
    const sizes = manifest.icons.filter((icon) => icon.type === 'image/png')
    expect(sizes.map((icon) => icon.purpose).sort()).toEqual(['any', 'any', 'maskable'])
    for (const icon of sizes) {
      const path = join(PUBLIC, icon.src)
      expect(existsSync(path), icon.src).toBe(true)
      const [width, height] = icon.sizes.split('x').map(Number)
      expect(pngSize(path), icon.src).toEqual([width, height])
    }
    expect(Math.max(...sizes.map((icon) => Number(icon.sizes.split('x')[0])))).toBeGreaterThanOrEqual(512)
  })

  it('has no service worker, so there is no offline mode to keep true', () => {
    expect(existsSync(join(PUBLIC, 'sw.js'))).toBe(false)
    expect(page).not.toMatch(/serviceWorker/)
    expect(read(join(FRONTEND, 'src', 'main.jsx'))).not.toMatch(/serviceWorker/)
  })
})

describe('the page', () => {
  it('links the manifest, the icons and the touch icon, and each of them exists', () => {
    for (const href of ['/manifest.webmanifest', '/icons/favicon.svg', '/favicon.ico', '/icons/apple-touch-icon.png']) {
      expect(page, href).toContain(`href="${href}"`)
      expect(existsSync(join(PUBLIC, href)), href).toBe(true)
    }
    expect(pngSize(join(PUBLIC, 'icons', 'apple-touch-icon.png'))).toEqual([180, 180])
  })

  it('fills the whole screen behind the notch and the home indicator, and does not stop a student zooming', () => {
    expect(page).toContain('viewport-fit=cover')
    expect(page).not.toMatch(/user-scalable\s*=\s*no|maximum-scale/)
  })
})

describe('the edge', () => {
  it('keeps a hashed bundle for a year and checks everything else again', () => {
    expect(caddy).toMatch(/@hashed path \/assets\/\*\s+header @hashed Cache-Control "public, max-age=31536000, immutable"/)
    expect(caddy).toMatch(/@shell not path [^\n]*\s+header @shell Cache-Control "no-cache"/)
  })

  it('lets the icons rest for a day, and the manifest answer with its own type', () => {
    expect(caddy).toMatch(/@icons path \/icons\/\* \/favicon\.ico\s+header @icons Cache-Control "public, max-age=86400"/)
    expect(caddy).toContain('header @manifest Content-Type "application/manifest+json"')
  })

  it("lets the landing page's film and drawings rest for a day, so that the edge keeps them (Decision 159)", () => {
    expect(caddy).toMatch(/@landing path \/landing\/\*\s+header @landing Cache-Control "public, max-age=86400"/)
  })

  it('never lets a rule give one address two cache policies', () => {
    const shell = caddy.match(/@shell not path ([^\n]+)/)[1].split(/\s+/)
    expect(shell).toEqual(expect.arrayContaining(['/assets/*', '/icons/*', '/favicon.ico', '/landing/*']))
  })

  it("does not change the Content-Security-Policy for the landing page: no media-src, so the film falls back to default-src 'self' (Decision 159)", () => {
    const policy = caddy.match(/header Content-Security-Policy "([^"]+)"/)[1]
    expect(policy).toContain("default-src 'self'")
    expect(policy).toContain("img-src 'self' data: blob:")
    expect(policy).not.toMatch(/media-src/)
    expect(policy).toContain("script-src 'self'")
  })
})

describe('search and sharing (Decision 159; v2 plan §6.24)', () => {
  const robots = read(join(PUBLIC, 'robots.txt'))
  const sitemap = read(join(PUBLIC, 'sitemap.xml'))
  const meta = (attribute, name) => page.match(new RegExp(`<meta ${attribute}="${name}" content="([^"]*)"`))?.[1]

  it("carries the page's words, the same as copy.js, in the title, the description and the link previews", () => {
    expect(page).toContain(`<title>${PAGE_TITLE}</title>`)
    expect(meta('name', 'description')).toBe(PAGE_DESCRIPTION)
    expect(meta('property', 'og:title')).toBe(OG_TITLE)
    expect(meta('property', 'og:description')).toBe(OG_DESCRIPTION)
    expect(meta('property', 'og:image:alt')).toBe(OG_IMAGE_ALT)
    expect(meta('name', 'twitter:title')).toBe(OG_TITLE)
    expect(meta('name', 'twitter:description')).toBe(OG_DESCRIPTION)
    expect(meta('name', 'twitter:image:alt')).toBe(OG_IMAGE_ALT)
    expect(meta('name', 'twitter:card')).toBe('summary_large_image')
    expect(meta('property', 'og:site_name')).toBe(PRODUCT_NAME)
  })

  it('names the home page as canonical, and the self-hosted image by its absolute address, which exists', () => {
    expect(page).toContain('<link rel="canonical" href="https://careers.stream.sarl/" />')
    expect(meta('property', 'og:url')).toBe('https://careers.stream.sarl/')
    for (const image of [meta('property', 'og:image'), meta('name', 'twitter:image')]) {
      expect(image).toBe('https://careers.stream.sarl/landing/og.jpg')
      expect(existsSync(join(PUBLIC, 'landing', 'og.jpg'))).toBe(true)
    }
    expect([meta('property', 'og:image:width'), meta('property', 'og:image:height')]).toEqual(['1200', '630'])
  })

  it('keeps the noscript home page and its link to the privacy policy for a reader that does not run scripts (Google checks both)', () => {
    expect(page).toMatch(/<noscript>[\s\S]*<h1>TunzaCV<\/h1>[\s\S]*<a href="\/consent">Privacy policy and terms[\s\S]*<\/noscript>/)
  })

  it('lists the home page and the consent statement in the sitemap, and nothing else', () => {
    expect([...sitemap.matchAll(/<loc>([^<]+)<\/loc>/g)].map((match) => match[1])).toEqual(['https://careers.stream.sarl/', 'https://careers.stream.sarl/consent'])
    expect(robots).toContain('Sitemap: https://careers.stream.sarl/sitemap.xml')
  })

  it("lets a crawler fetch what draws the page and the two pages it may list, and keeps it out of the app's own screens and the API", () => {
    const disallowed = [...robots.matchAll(/^Disallow:\s*(\S+)/gm)].map((match) => match[1])
    expect(disallowed).not.toContain('/')
    for (const open of ['/', '/consent', '/assets/index.js', '/landing/hero-tall-900.avif', '/icons/favicon.svg', '/manifest.webmanifest', '/appearance-init.js']) {
      expect(disallowed.filter((prefix) => open.startsWith(prefix)), open).toEqual([])
    }
    for (const closed of ['/api/', '/admin', '/assistant', '/careers', '/cv', '/interview', '/you', '/settings', '/sign-in', '/create-account', '/set-password']) {
      expect(disallowed.filter((prefix) => closed.startsWith(prefix)), closed).not.toEqual([])
    }
  })
})

describe("the landing page's files (Decision 159, addendum (o), and the second release's real screens)", () => {
  const landing = join(PUBLIC, 'landing')
  const sizeKb = (name) => statSync(join(landing, name)).size / 1024

  it('are exactly the ones the page uses: each still as AVIF with a WebP of the same name, the film as WebM and MP4 with a poster, and the link preview', () => {
    const names = readdirSync(landing).sort()
    // the four drawings and the hero's; the four real screens laid over them (frontend/landing-source/make_screens.py); the wide hero is gone with the split first screen
    const stills = [
      'feature-careers-800',
      'feature-cv-800',
      'feature-direction-800',
      'feature-interview-800',
      'hero-tall-900',
      'screen-careers-750',
      'screen-cv-750',
      'screen-direction-750',
      'screen-interview-750',
    ]
    expect(names).toEqual(
      [...stills.flatMap((still) => [`${still}.avif`, `${still}.webp`]), 'demo-poster.jpg', 'demo-poster.webp', 'demo.mp4', 'demo.webm', 'og.jpg'].sort(),
    )
  })

  it('weigh what a phone on a data bundle can bear: the hero under 200 KB, the film under 6 MB, each drawing and each real screen under 50 KB', () => {
    for (const hero of ['hero-tall-900.avif', 'hero-tall-900.webp']) {
      expect(sizeKb(hero), hero).toBeLessThan(200)
    }
    for (const screen of FEATURES.flatMap((feature) => [`screen-${feature.id}-750.avif`, `screen-${feature.id}-750.webp`])) {
      expect(sizeKb(screen), screen).toBeLessThan(50)
    }
    for (const film of ['demo.mp4', 'demo.webm']) {
      expect(sizeKb(film), film).toBeLessThan(6 * 1024)
    }
    for (const drawing of FEATURES.flatMap((feature) => [`feature-${feature.id}-800.avif`, `feature-${feature.id}-800.webp`])) {
      expect(sizeKb(drawing), drawing).toBeLessThan(50)
    }
  })

  it("keep the sources out of the build and the image: landing-source/ is outside public/ and in .dockerignore", () => {
    expect(existsSync(join(PUBLIC, 'landing-source'))).toBe(false)
    expect(read(join(FRONTEND, '.dockerignore'))).toMatch(/^landing-source\/$/m)
  })
})
