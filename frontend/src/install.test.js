// What makes the product installable and cacheable (Sprint 8C.5; design-system.md §25): a manifest with the product's name and colours, icons
// that exist at the sizes they claim, the page's links to them, and the edge's cache rules. No offline mode: there is no service worker.

import { existsSync, readFileSync } from 'node:fs'
import { join } from 'node:path'
import { describe, expect, it } from 'vitest'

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

  it('never lets a rule give one address two cache policies', () => {
    const shell = caddy.match(/@shell not path ([^\n]+)/)[1].split(/\s+/)
    expect(shell).toEqual(expect.arrayContaining(['/assets/*', '/icons/*', '/favicon.ico']))
  })
})
