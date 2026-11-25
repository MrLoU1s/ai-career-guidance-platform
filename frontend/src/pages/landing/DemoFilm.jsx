import { Play } from 'lucide-react'
import { useEffect, useId, useRef, useState } from 'react'

import { DEMO_PLAY, DEMO_POSTER_ALT } from './copy.js'
import { filmMayAutoplay } from './media.js'

/** What of the film is in view before it starts on its own: most of it, so a film glimpsed at the edge of the screen never spends the data. */
const START_AT = 0.6

const POSTER = '/landing/demo-poster.webp'
/** How far below the screen the film may be before its poster is fetched: about a screen, so it is there when the visitor arrives and not before. */
const POSTER_MARGIN = '600px 0px'

/**
 * The demo film (Decision 159; v2 plan §6.24, "The film"). It is the system's own video element, so its controls, its keyboard (Space plays
 * and pauses it) and its full-screen and picture-in-picture are the device's (`playing-video.md › Best practices`), shown at its own 16:9 with
 * no padding. Until it has been played there is no file to fetch (`preload="none"`) and no controls, only its poster under one button that
 * plays it; after that the device's controls are there to pause it, which is what a film that moves by itself needs (WCAG 2.2.2).
 *
 * It starts by itself only where `filmMayAutoplay` says so (a wide screen, no request for less motion or less data), silent, once, when
 * most of it is in view, and stops when it has left the screen. On a phone it starts when pressed. It has no sound, so its captions are
 * the page's chapters under it, and what it is (a real student's screens, an invented CV) is the fine print under those; `describedBy` names both,
 * so a reader who cannot see the film is told its words and what is real in it.
 *
 * @param labelledBy the id of the heading that names it
 * @param describedBy the ids, separated by a space, of the chapters of its captions and of the fine print
 */
export function DemoFilm({ labelledBy, describedBy }) {
  const video = useRef(null)
  const frame = useRef(null)
  const [started, setStarted] = useState(false)
  // a browser fetches a video's poster at once, whatever its `preload` says; the film is the third section, so on a phone that would put 27 KB
  // beside the hero drawing, the largest thing on the first screen (measured: it delayed it). The poster is named when the film is near.
  const [poster, setPoster] = useState(typeof IntersectionObserver === 'function' ? undefined : POSTER)
  const posterId = useId()

  useEffect(() => {
    if (typeof IntersectionObserver !== 'function') {
      return undefined
    }
    const near = new IntersectionObserver(
      (entries) => {
        if (entries.some((entry) => entry.isIntersecting)) {
          setPoster(POSTER)
          near.disconnect()
        }
      },
      { rootMargin: POSTER_MARGIN },
    )
    near.observe(frame.current)
    return () => near.disconnect()
  }, [])

  useEffect(() => {
    const element = video.current
    // the property, not the attribute, is what a browser's autoplay rule reads (React does not write the attribute reliably)
    element.muted = true
    if (!filmMayAutoplay() || typeof IntersectionObserver !== 'function') {
      return undefined
    }
    let byItself = false
    const observer = new IntersectionObserver(
      (entries) => {
        for (const entry of entries) {
          if (!byItself && entry.intersectionRatio >= START_AT) {
            byItself = true
            // a refusal (a browser that will not play on its own) leaves the poster and its button, which is the same page as on a phone
            element.play()?.catch?.(() => {})
          } else if (byItself && entry.intersectionRatio === 0 && !element.paused) {
            element.pause()
          }
        }
      },
      { threshold: [0, START_AT] },
    )
    observer.observe(frame.current)
    return () => observer.disconnect()
  }, [])

  function play() {
    video.current.play()?.catch?.(() => {})
  }

  return (
    <div ref={frame} className="relative overflow-hidden rounded-card bg-grouped">
      <video
        ref={video}
        // the first frame, 27 KB; a poster has no fallback, and WebP is the one the page's pictures already need
        poster={poster}
        preload="none"
        muted
        playsInline
        controls={started}
        width="1280"
        height="720"
        aria-labelledby={labelledBy}
        aria-describedby={describedBy}
        onPlay={() => setStarted(true)}
        className="aspect-video w-full object-contain"
      >
        <source src="/landing/demo.webm" type='video/webm; codecs="vp9"' />
        <source src="/landing/demo.mp4" type="video/mp4" />
      </video>
      {/* what the poster shows, said to a reader who cannot see it; it describes the button and is not part of its name */}
      <span id={posterId} className="sr-only">
        {DEMO_POSTER_ALT}
      </span>
      {!started && (
        <button
          type="button"
          onClick={play}
          aria-describedby={posterId}
          className="group absolute inset-0 flex items-center justify-center rounded-card"
        >
          <span className="inline-flex min-h-11 items-center justify-center gap-2 rounded-control bg-grouped px-4 py-2 text-body font-semibold text-action shadow-float transition-colors duration-(--duration-fast) ease-standard group-active:bg-fill group-active:duration-0">
            <Play aria-hidden="true" strokeWidth={1.75} fill="currentColor" className="size-[1.25em]" />
            {DEMO_PLAY}
          </span>
        </button>
      )}
    </div>
  )
}
