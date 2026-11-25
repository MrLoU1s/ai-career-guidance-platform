import { useEffect } from 'react'

// The page's own address for a search engine and for a link preview (Decision 159; v2 plan §6.24). `index.html` is served for every route of
// the app, so the address it names is the home page's, and the one other page a search engine may list, the consent statement (which Google
// holds as the privacy policy and the terms), must not be told that it is a copy of the home page. A page that is its own address says so
// here, once it is open, from the address the visitor reached it by, so that no address is written in `src/` (source-rules.test.js) and a
// copy of the site on another host names itself.

/** Points the canonical link and `og:url` at `path` on this site while the calling page is open, and puts back what `index.html` said. */
export function useCanonical(path) {
  useEffect(() => {
    const address = `${window.location.origin}${path}`
    const link = document.querySelector('link[rel="canonical"]')
    const share = document.querySelector('meta[property="og:url"]')
    const before = [link?.getAttribute('href') ?? null, share?.getAttribute('content') ?? null]
    link?.setAttribute('href', address)
    share?.setAttribute('content', address)
    return () => {
      if (before[0] !== null) {
        link?.setAttribute('href', before[0])
      }
      if (before[1] !== null) {
        share?.setAttribute('content', before[1])
      }
    }
  }, [path])
}
