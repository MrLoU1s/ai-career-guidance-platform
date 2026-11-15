import { useEffect, useRef, useState } from 'react'
import { ChevronRight, Heart, ListChecks, UserRoundPen } from 'lucide-react'
import { Link, useLocation, useMatch, useNavigate } from 'react-router'

import { explainCareer, markCareer, markDirection, readCareer, recommend, recommendCloseToNote, recommendDirections, recommendLinkedToInterests } from '../api.js'
import { loadFace } from '../appearance.js'
import { CLOSE_LOADING, CLOSE_NONE, CLOSE_SUBTITLE } from '../aspiration.js'
import { CAREERS, INTERESTS, WORK_I_WANT, careerPath, directionPath } from '../routes.js'
import { Notice, ErrorMessage } from '../components/ui.jsx'
import { describe } from '../errors.js'
import { CHECK_ENTRY_DESCRIPTION, CHECK_HEADING, LIST_LOADING, LIST_NONE, PANEL_TAKE, TAKE_AGAIN, dayOf, listSubtitle } from '../interestText.js'
import {
  ADD_TO_PROFILE,
  CAREER_NOT_FOUND,
  DETAIL_LOADING,
  DIFFERENT_HEADING,
  DIRECTIONS_LOADING,
  DIRECTIONS_SUBTITLE,
  DIRECTION_EYEBROW,
  DIRECTION_LOADING,
  DIRECTION_NOT_FOUND,
  EDIT_PROFILE,
  FROM_CATALOGUE,
  HIDE,
  LOADING,
  PAGE_HEADING,
  SET_ASIDE_HEADING,
  SET_ASIDE_ROW,
  SHOW,
  SHOW_AGAIN,
  SOURCE_BEYOND,
  SOURCE_FOR_YOU,
  SOURCE_INTERESTS,
  SOURCE_NOTE,
  SUBTITLE,
  SUBTITLE_SHORT,
  THE_WORK_I_WANT,
  directionSetAsideNow,
  reasonsLine,
  setAsideLine,
  setAsideNow,
} from '../recommendationsText.js'
import { buttonClass, Spinner } from '../components/controls.jsx'
import { HowThisWorks } from '../components/HowThisWorks.jsx'
import { EmptyAction, LoadFailed, Loading, SkeletonRows } from '../components/states.jsx'
import { CareerRow, SOURCE_PANEL, SourceTabs, tabIdOf } from '../components/careers/CareerRows.jsx'
import { CareerBody, DetailFailed, DetailFrame, DetailLoading, DetailMissing, DirectionBody } from '../components/careers/CareerDetail.jsx'
import { useWide } from '../wide.js'

// FR-04 / UC-04, screen S10, in layout C (Decision 148; design-system.md §31). Opening the screen is the request: the server ranks everything
// the student confirmed, stores the result and sends the careers in rank order. The sources are tabs under the bar, one list at a time: For
// you (the ranked list and, last, one career from another area of work), By your interests (Decision 83), By your note (Decision 73) and
// Beyond our catalogue (Decision 142), each tab drawn only when its list exists. Every career is a one-line row that opens its detail at its
// own address, `/careers/:careerId` (a direction: `/careers/beyond/:position`), as a sheet below 1024 px and a panel beside the rows from
// there. There is no score, percentage or fit label, because the server sends none (FR-04 Not output), and no save control, history, filter,
// sort or refresh: no requirement covers one. A new visit is a new request.

const closedExplanation = { state: 'closed', body: null, error: null }

export function Recommendations() {
  const location = useLocation()
  const navigate = useNavigate()
  const wide = useWide()
  const careerMatch = useMatch('/careers/:careerId')
  const directionMatch = useMatch('/careers/beyond/:position')
  const detailCareerId = careerMatch ? careerMatch.params.careerId : null
  const detailPosition = directionMatch ? Number(directionMatch.params.position) : null
  const detailOpen = detailCareerId !== null || detailPosition !== null

  const [view, setView] = useState({ state: 'loading', results: [], different: null, marking: false, error: null, status: null })
  // Decision 94 option 5: the student's marks, by career, and the careers set aside. A mark changes the list only on the next visit; a career
  // set aside now leaves every list at once.
  const [marks, setMarks] = useState({})
  const [setAside, setSetAside] = useState([])
  const [markError, setMarkError] = useState(null)
  // Ledger V-31: while a mark is saving every mark button is locked, so repeated clicks on a slow network send nothing more.
  const [saving, setSaving] = useState(false)
  const savingNow = useRef(false)
  const [justSetAside, setJustSetAside] = useState(null)
  const [showSetAside, setShowSetAside] = useState(false)
  // Decision 73: careers close to the note the student kept. 'none' is a student with no note.
  const [close, setClose] = useState({ state: 'idle', results: [], error: null })
  // Decision 83: careers linked to the student's interest check result. 'none' is a student who has not taken the check.
  const [linked, setLinked] = useState({ state: 'idle', results: [], takenAt: null, ordered: false, error: null })
  // Decision 142: directions beyond the catalogue, written by the model once the main list is shown. 'none' is nothing known yet.
  const [directions, setDirections] = useState({ state: 'idle', items: [], notice: null, marking: false, error: null })
  // Decision 150: the marks on directions, by title, and the one just marked Not for me (it leaves the list at once, as a career does)
  const [directionMarks, setDirectionMarks] = useState({})
  const [directionsAside, setDirectionsAside] = useState([])
  const [justDirectionAside, setJustDirectionAside] = useState(null)
  // the tab shown, and whether the student chose it (a detail opened directly shows its own list's tab until they choose)
  const [source, setSource] = useState('foryou')
  const chose = useRef(false)
  // Decision 94 option 6: "Why this might suit you", asked for once per career and kept for the visit
  const [explanations, setExplanations] = useState({})
  // careers read on their own for a detail whose career is in none of the lists (Decision 148), by id
  const [fetched, setFetched] = useState({})

  // Careers' numerals and heading are drawn in Lora: the page fetches it once, so a student who never opens Careers never downloads it
  useEffect(() => {
    loadFace('lora')
  }, [])

  function loadDirections() {
    setDirections({ state: 'loading', items: [], notice: null, marking: false, error: null })
    return recommendDirections()
      .then((body) => {
        const items = body.directions ?? []
        setDirections({ state: 'ready', items, notice: body.notice ?? null, marking: body.marking === true, error: null })
        setDirectionsAside([])
        setDirectionMarks(Object.fromEntries(items.map((direction) => [direction.title, direction.mark ?? null])))
      })
      .catch((failure) =>
        setDirections(
          failure?.status === 409
            ? { state: 'none', items: [], notice: null, marking: false, error: null }
            : { state: 'failed', items: [], notice: null, marking: false, error: describe(failure) },
        ),
      )
  }

  // Each list reads itself, and each can be read again after a failure ("Try again", T-32). Returns the request, so a button can hold busy.
  function loadLinked() {
    setLinked({ state: 'loading', results: [], takenAt: null, ordered: false, error: null })
    return recommendLinkedToInterests()
      .then((third) =>
        setLinked({ state: 'ready', results: third.results, takenAt: third.takenAt, ordered: third.orderedByFacets === true, error: null }),
      )
      .catch((failure) =>
        setLinked(
          failure?.status === 409
            ? { state: 'none', results: [], takenAt: null, ordered: false, error: null }
            : { state: 'failed', results: [], takenAt: null, ordered: false, error: describe(failure) },
        ),
      )
  }

  function loadClose() {
    setClose({ state: 'loading', results: [], error: null })
    return recommendCloseToNote()
      .then((second) => setClose({ state: 'ready', results: second.results, error: null }))
      .catch((failure) =>
        setClose(failure?.status === 409 ? { state: 'none', results: [], error: null } : { state: 'failed', results: [], error: describe(failure) }),
      )
  }

  function rank() {
    setView({ state: 'loading', results: [], different: null, marking: false, error: null, status: null })
    return recommend()
      .then((body) => {
        setView({
          state: 'ready',
          results: body.results,
          different: body.different ?? null,
          improve: body.improve ?? null,
          marking: body.marking === true,
          error: null,
          status: null,
        })
        const marked = [...body.results, ...(body.different ? [body.different] : [])]
        setMarks((current) => ({ ...current, ...Object.fromEntries(marked.map((c) => [c.careerId, c.mark ?? null])) }))
        setSetAside(body.setAside ?? [])
        loadLinked()
        loadClose()
        loadDirections()
      })
      .catch((failure) =>
        setView({ state: 'failed', results: [], different: null, marking: false, error: describe(failure), status: failure?.status ?? null }),
      )
  }

  // One request for one visit. React's development mode runs an effect twice on mount, which would rank and store twice; the ref keeps the
  // first request, and its answer reaches the same screen. Opening a career's detail is the same screen, so it ranks nothing again.
  const requested = useRef(false)
  useEffect(() => {
    if (requested.current) {
      return
    }
    requested.current = true
    rank()
  }, [])

  function saveMark(id, value, send = markCareer) {
    if (savingNow.current) {
      return null
    }
    savingNow.current = true
    setSaving(true)
    setMarkError(null)
    return send(id, value).finally(() => {
      savingNow.current = false
      setSaving(false)
    })
  }

  // One mark at a time; the server's refusal is shown in its own words and nothing changes. "Not for me" sets the career aside at once,
  // so its detail closes and the line under the list says so.
  function mark(career, value) {
    saveMark(career.careerId, value)
      ?.then(() => {
        if (value === 'not-for-me') {
          // the detail closes first, so the career leaving the list is never read on its own
          closeDetail()
          setSetAside((current) => [...current.filter((c) => c.careerId !== career.careerId), { careerId: career.careerId, title: career.title }])
          setJustSetAside(career.title)
        }
        setMarks((current) => ({ ...current, [career.careerId]: value === 'interested' ? 'interested' : null }))
      })
      .catch((failure) => setMarkError(describe(failure)))
  }

  // Decision 150: a mark on a direction is kept by its title. "Not for me" closes the detail and the direction leaves the list at once.
  function markADirection(direction, value) {
    saveMark(direction.title, value, markDirection)
      ?.then(() => {
        if (value === 'not-for-me') {
          closeDetail()
          setDirectionsAside((current) => [...current, direction.title])
          setJustDirectionAside(direction.title)
        }
        setDirectionMarks((current) => ({ ...current, [direction.title]: value === 'interested' ? 'interested' : null }))
      })
      .catch((failure) => setMarkError(describe(failure)))
  }

  function bringBack(career) {
    saveMark(career.careerId, null)
      ?.then(() => {
        setSetAside((current) => current.filter((c) => c.careerId !== career.careerId))
        setJustSetAside(null)
      })
      .catch((failure) => setMarkError(describe(failure)))
  }

  function explain(careerId) {
    setExplanations((current) => ({ ...current, [careerId]: { state: 'loading', body: null, error: null } }))
    return explainCareer(careerId)
      .then((body) => setExplanations((current) => ({ ...current, [careerId]: { state: 'ready', body, error: null } })))
      .catch((failure) => setExplanations((current) => ({ ...current, [careerId]: { state: 'failed', body: null, error: describe(failure) } })))
  }

  // The lists, each without the careers set aside and without one an earlier list already shows; numbering restarts inside each.
  const setAsideIds = new Set(setAside.map((c) => c.careerId))
  const mainShown = view.results.filter((career) => !setAsideIds.has(career.careerId))
  const different = view.different && !setAsideIds.has(view.different.careerId) ? view.different : null
  const shown = new Set([...view.results, ...(view.different ? [view.different] : [])].map((career) => career.careerId))
  const linkedHere = linked.results.filter((career) => !shown.has(career.careerId) && !setAsideIds.has(career.careerId))
  linkedHere.forEach((career) => shown.add(career.careerId))
  const closer = close.results.filter((career) => !shown.has(career.careerId) && !setAsideIds.has(career.careerId))

  // the directions without the ones just marked Not for me; positions, counts and the detail all read this list, as the server's next one is
  const directionItems = directions.items.filter((direction) => !directionsAside.includes(direction.title))

  // A tab is drawn only when its list exists: the ranked list, the check taken, a note kept, directions written (or on their way).
  const exists = (list) => list.state !== 'idle' && list.state !== 'none'
  const sources =
    view.state !== 'ready'
      ? []
      : [
          { key: 'foryou', label: SOURCE_FOR_YOU, count: mainShown.length + (different ? 1 : 0) },
          exists(linked) && { key: 'interests', label: SOURCE_INTERESTS, count: linked.state === 'ready' ? linkedHere.length : null },
          exists(close) && { key: 'note', label: SOURCE_NOTE, count: close.state === 'ready' ? closer.length : null },
          exists(directions) && { key: 'beyond', label: SOURCE_BEYOND, count: directions.state === 'ready' ? directionItems.length : null },
        ].filter(Boolean)
  const showing = sources.some((s) => s.key === source) ? source : 'foryou'

  // ---- the detail ------------------------------------------------------------------------------------------------------------------

  // Where it was opened from: a row (depth 1), or a link inside a detail (deeper). Close goes back as many steps, to the list; opened
  // directly (a shared address, the assistant's link) it goes to the list in place of the detail.
  const depth = Number(location.state?.depth) || 0
  function closeDetail() {
    if (!detailOpen) {
      return
    }
    if (depth > 0) {
      navigate(-depth)
    } else {
      navigate(CAREERS, { replace: true })
    }
  }
  // a row opened while a detail is open replaces it, so Back and Close return to the list in one step
  const rowState = { depth: detailOpen ? Math.max(depth, 1) : 1 }
  const nearestState = { depth: depth + 1 }

  const listed = [
    ...mainShown.map((career) => ({ career, origin: 'foryou', eyebrow: SOURCE_FOR_YOU })),
    ...(different ? [{ career: different, origin: 'foryou', eyebrow: DIFFERENT_HEADING }] : []),
    ...linkedHere.map((career) => ({ career, origin: 'interests', eyebrow: SOURCE_INTERESTS })),
    ...closer.map((career) => ({ career, origin: 'note', eyebrow: SOURCE_NOTE })),
  ]
  const hit = detailCareerId === null ? null : (listed.find((entry) => entry.career.careerId === detailCareerId) ?? null)
  const own = detailCareerId === null ? null : fetched[detailCareerId]

  function fetchCareer(careerId) {
    setFetched((current) => ({ ...current, [careerId]: { state: 'loading', detail: null, error: null } }))
    return readCareer(careerId)
      .then((detail) => {
        setFetched((current) => ({ ...current, [careerId]: { state: 'ready', detail, error: null } }))
        setMarks((current) => (careerId in current ? current : { ...current, [careerId]: detail.career?.mark ?? null }))
      })
      .catch((failure) =>
        setFetched((current) => ({
          ...current,
          [careerId]: failure?.status === 404 ? { state: 'missing', detail: null, error: null } : { state: 'failed', detail: null, error: describe(failure) },
        })),
      )
  }

  // A career in none of the lists (a direction's nearest career, an address opened directly) is read on its own once the list has settled.
  useEffect(() => {
    if (detailCareerId !== null && hit === null && own === undefined && view.state !== 'loading' && !setAsideIds.has(detailCareerId)) {
      fetchCareer(detailCareerId)
    }
  })

  // A direction opened directly while the list could not be made still reads the directions.
  useEffect(() => {
    if (detailPosition !== null && view.state === 'failed' && directions.state === 'idle') {
      loadDirections()
    }
  })

  // A detail opened directly shows its own list's tab, until the student picks one.
  const detailOrigin = detailPosition !== null ? 'beyond' : (hit?.origin ?? null)
  useEffect(() => {
    if (!chose.current && detailOrigin !== null && sources.some((s) => s.key === detailOrigin)) {
      setSource(detailOrigin)
    }
  }, [detailOrigin, sources.length])

  function choose(key) {
    chose.current = true
    setSource(key)
  }

  // Focus returns to the row a panel was opened from when it closes (the sheet's modal does this itself).
  const lastRow = useRef(null)
  const detailKey = detailCareerId !== null ? `career-${detailCareerId}` : detailPosition !== null ? `direction-${detailPosition}` : null
  useEffect(() => {
    if (detailKey !== null) {
      lastRow.current = detailKey
      return
    }
    if (lastRow.current !== null && wide) {
      document.querySelector(`[data-row="${lastRow.current}"]`)?.focus()
    }
    lastRow.current = null
  }, [detailKey, wide])

  function detail() {
    if (detailCareerId !== null) {
      const entry = hit ?? (own?.state === 'ready' ? { career: own.detail.career, eyebrow: FROM_CATALOGUE } : null)
      const title = entry?.career.title ?? ''
      let body
      if (entry) {
        const career = entry.career
        body = (
          <CareerBody
            career={career}
            line={lineOf(career)}
            wide={wide}
            explanation={explanations[career.careerId] ?? closedExplanation}
            onExplain={() => explain(career.careerId)}
            marking={hit ? view.marking : own.detail.marking === true}
            mark={marks[career.careerId] ?? career.mark ?? null}
            onMark={mark}
            saving={saving}
            markError={markError}
          />
        )
      } else if (own?.state === 'missing') {
        body = <DetailMissing onClose={closeDetail}>{CAREER_NOT_FOUND}</DetailMissing>
      } else if (own?.state === 'failed') {
        body = <DetailFailed error={own.error} onRetry={() => fetchCareer(detailCareerId)} />
      } else {
        body = <DetailLoading what={DETAIL_LOADING} />
      }
      return (
        <DetailFrame wide={wide} eyebrow={entry?.eyebrow ?? null} title={title} contentKey={detailKey} onClose={closeDetail}>
          {body}
        </DetailFrame>
      )
    }
    const direction = directions.state === 'ready' ? directionItems[detailPosition - 1] : undefined
    let body
    if (direction) {
      body = (
        <DirectionBody
          direction={direction}
          line={direction.reasons?.length > 0 ? reasonsLine(direction.reasons) : null}
          wide={wide}
          nearestState={nearestState}
          marking={directions.marking}
          mark={directionMarks[direction.title] ?? direction.mark ?? null}
          onMark={markADirection}
          saving={saving}
          markError={markError}
        />
      )
    } else if (directions.state === 'failed') {
      body = <DetailFailed error={directions.error} onRetry={loadDirections} />
    } else if (directions.state === 'none' || directions.state === 'ready' || (view.state !== 'loading' && view.state !== 'failed' && directions.state === 'idle')) {
      body = <DetailMissing onClose={closeDetail}>{DIRECTION_NOT_FOUND}</DetailMissing>
    } else {
      body = <DetailLoading what={DIRECTION_LOADING} />
    }
    return (
      <DetailFrame wide={wide} eyebrow={DIRECTION_EYEBROW} title={direction?.title ?? ''} contentKey={detailKey} onClose={closeDetail}>
        {body}
      </DetailFrame>
    )
  }

  // ---- the lists -------------------------------------------------------------------------------------------------------------------

  const careerRow = (career, number) => (
    <CareerRow
      number={number}
      title={career.title}
      field={career.field}
      industry={career.industry}
      line={lineOf(career)}
      to={careerPath(career.careerId)}
      state={rowState}
      replace={detailOpen}
      current={detailCareerId === career.careerId}
      rowKey={`career-${career.careerId}`}
    />
  )

  function forYou() {
    return (
      <>
        {view.improve && <Notice>{view.improve}</Notice>}
        <ol aria-label={SOURCE_FOR_YOU} className="flex flex-col divide-y divide-separator">
          {mainShown.map((career, index) => (
            <li key={career.careerId}>{careerRow(career, index + 1)}</li>
          ))}
          {/* Decision 94 option 7: one career from an area of work the list does not reach, the last row under a thin label, not a section */}
          {different && (
            <li key={different.careerId} className="flex flex-col pt-3">
              <p className="label-caps flex items-center gap-3 text-text-secondary after:h-px after:grow after:bg-separator">{DIFFERENT_HEADING}</p>
              {careerRow(different, mainShown.length + 1)}
            </li>
          )}
        </ol>
        {markError && !detailOpen && <ErrorMessage>{markError}</ErrorMessage>}
        {justSetAside && (
          <p role="status" className="text-subhead text-text-secondary">
            {setAsideNow(justSetAside)}
          </p>
        )}
        {/* The careers set aside: one quiet line, and under it, when shown, each with Bring back */}
        {setAside.length > 0 && (
          <div className="flex flex-col gap-2">
            <p className="flex flex-wrap items-center gap-1 text-subhead text-text-secondary">
              {setAsideLine(setAside.length)}
              {' · '}
              <button
                type="button"
                aria-expanded={showSetAside}
                aria-controls="careers-set-aside"
                onClick={() => setShowSetAside((now) => !now)}
                className="min-h-11 font-semibold text-action underline-offset-4 hover:underline"
              >
                {showSetAside ? HIDE : SHOW}
              </button>
            </p>
            {showSetAside && (
              <ul id="careers-set-aside" aria-label={SET_ASIDE_HEADING} className="flex flex-col divide-y divide-separator">
                {setAside.map((career) => (
                  <li key={career.careerId} className="flex min-h-15 flex-wrap items-center gap-3 py-2">
                    <span className="flex min-w-0 grow flex-col">
                      <span className="font-semibold wrap-anywhere">{career.title}</span>
                      <span className="text-subhead text-text-secondary">{SET_ASIDE_ROW}</span>
                    </span>
                    <button type="button" onClick={() => bringBack(career)} className={markClass} disabled={saving}
                      aria-label={`${SHOW_AGAIN}: ${career.title}`}>
                      {SHOW_AGAIN}
                    </button>
                  </li>
                ))}
              </ul>
            )}
          </div>
        )}
      </>
    )
  }

  function byInterests() {
    return (
      <>
        {linked.state === 'ready' && (
          <div className="flex flex-wrap items-center gap-x-4 gap-y-2">
            <p className="text-subhead text-text-secondary">{listSubtitle(dayOf(linked.takenAt), linked.ordered)}</p>
            <Link to={INTERESTS} state={{ back: CAREERS, done: CAREERS }} className="min-h-11 content-center text-subhead font-semibold text-action underline-offset-4 hover:underline">
              {TAKE_AGAIN}
            </Link>
          </div>
        )}
        {linked.state === 'loading' && (
          <Loading what={LIST_LOADING}>
            <SkeletonRows rows={3} />
          </Loading>
        )}
        {linked.state === 'failed' && (
          <LoadFailed what="This list" onRetry={loadLinked}>
            {linked.error}
          </LoadFailed>
        )}
        {linked.state === 'ready' && linkedHere.length === 0 && <p className="text-text-secondary">{LIST_NONE}</p>}
        {linked.state === 'ready' && linkedHere.length > 0 && (
          <ol aria-label={SOURCE_INTERESTS} className="flex flex-col divide-y divide-separator">
            {linkedHere.map((career, index) => (
              <li key={career.careerId}>{careerRow(career, index + 1)}</li>
            ))}
          </ol>
        )}
      </>
    )
  }

  function byNote() {
    return (
      <>
        <p className="text-subhead text-text-secondary">{CLOSE_SUBTITLE}</p>
        {close.state === 'loading' && (
          <Loading what={CLOSE_LOADING}>
            <SkeletonRows rows={3} />
          </Loading>
        )}
        {close.state === 'failed' && (
          <LoadFailed what="This list" onRetry={loadClose}>
            {close.error}
          </LoadFailed>
        )}
        {close.state === 'ready' && closer.length === 0 && <p className="text-text-secondary">{CLOSE_NONE}</p>}
        {close.state === 'ready' && closer.length > 0 && (
          <ol aria-label={SOURCE_NOTE} className="flex flex-col divide-y divide-separator">
            {closer.map((career, index) => (
              <li key={career.careerId}>{careerRow(career, index + 1)}</li>
            ))}
          </ol>
        )}
      </>
    )
  }

  function beyond() {
    return (
      <>
        <p className="text-subhead text-text-secondary">{DIRECTIONS_SUBTITLE}</p>
        {directions.state === 'loading' && (
          <p role="status" className="flex items-center gap-2 text-text-secondary">
            <Spinner />
            {DIRECTIONS_LOADING}
          </p>
        )}
        {directions.state === 'failed' && (
          <LoadFailed what="These directions" onRetry={loadDirections}>
            {directions.error}
          </LoadFailed>
        )}
        {directions.state === 'ready' && (
          <>
            {/* the server's notice, above the list: the model's general knowledge, not the platform's checked data */}
            {directions.notice && <p className={`${noteBox} text-subhead`}>{directions.notice}</p>}
            {justDirectionAside && (
              <p role="status" className="text-subhead text-text-secondary">
                {directionSetAsideNow(justDirectionAside)}
              </p>
            )}
            {markError && !detailOpen && <ErrorMessage>{markError}</ErrorMessage>}
            <ol aria-label={SOURCE_BEYOND} className="flex flex-col divide-y divide-separator">
              {directionItems.map((direction, index) => (
                <li key={direction.title}>
                  <CareerRow
                    number={index + 1}
                    title={direction.title}
                    field={direction.field}
                    line={direction.reasons?.length > 0 ? reasonsLine(direction.reasons) : null}
                    to={directionPath(index + 1)}
                    state={rowState}
                    replace={detailOpen}
                    current={detailPosition === index + 1}
                    rowKey={`direction-${index + 1}`}
                  />
                </li>
              ))}
            </ol>
          </>
        )}
      </>
    )
  }

  const panels = { foryou: forYou, interests: byInterests, note: byNote, beyond }

  return (
    <div className="flex flex-col gap-6">
      <div className="flex flex-col gap-4">
        <div className="flex max-w-content flex-col gap-2">
          <h1 className="editorial-heading text-title-1">{PAGE_HEADING}</h1>
          <p className="text-text-secondary">{SUBTITLE_SHORT}</p>
          <HowThisWorks>
            <p>{SUBTITLE}</p>
          </HowThisWorks>
        </div>
        {/* What the list is made from, in words: the work the student wants, and the way back to the profile (UC-04); quiet outlined pills,
            not the one filled button, since the careers are what this screen is for */}
        <div className="flex w-full flex-wrap items-center gap-2">
          <Link to={WORK_I_WANT} className={pillClass}>
            <Heart aria-hidden="true" strokeWidth={1.75} className="size-[1.25em]" />
            {THE_WORK_I_WANT}
            <ChevronRight aria-hidden="true" strokeWidth={1.75} className="size-[1.25em]" />
          </Link>
          <Link to="/you" className={pillClass}>
            <UserRoundPen aria-hidden="true" strokeWidth={1.75} className="size-[1.25em]" />
            {EDIT_PROFILE}
          </Link>
        </div>
      </div>

      {/* T-04: the interest check is a way into this screen's list, so it is reached from here, at the top: a hairline row */}
      <div className="border-y border-separator py-1 lg:max-w-content">
        <Link
          to={INTERESTS}
          state={{ back: CAREERS, done: CAREERS }}
          className="-mx-2 flex min-h-15 items-center gap-4 rounded-card px-2 py-2 transition-colors duration-(--duration-fast) ease-standard hover:bg-grouped active:bg-fill active:duration-0"
        >
          <ListChecks aria-hidden="true" strokeWidth={1.75} className="size-[1.25em] shrink-0 text-action" />
          <span className="flex min-w-0 grow flex-col">
            <span className="text-headline">{CHECK_HEADING}</span>
            <span className="text-subhead text-text-secondary">{CHECK_ENTRY_DESCRIPTION}</span>
          </span>
          <ChevronRight aria-hidden="true" strokeWidth={1.75} className="size-[1.25em] shrink-0 text-text-secondary" />
        </Link>
      </div>

      {view.state === 'loading' && (
        <Loading what={LOADING}>
          <SkeletonRows rows={5} />
        </Loading>
      )}
      {/* The server's own words. A profile that is not enough is a direction to the profile, not a fault, and it ends in the two ways to
          give it what it needs (T-15). */}
      {view.state === 'failed' && view.status === 409 && (
        <>
          <Notice>{view.error}</Notice>
          <div className="flex flex-wrap gap-3">
            <EmptyAction to={INTERESTS} state={{ back: CAREERS, done: CAREERS }}>
              {PANEL_TAKE}
            </EmptyAction>
            <EmptyAction to="/you">{ADD_TO_PROFILE}</EmptyAction>
          </div>
        </>
      )}
      {view.state === 'failed' && view.status !== 409 && (
        <LoadFailed what="Your careers" onRetry={rank}>
          {view.error}
        </LoadFailed>
      )}

      {view.state === 'ready' && (
        <div className={detailOpen && wide ? 'grid grid-cols-[minmax(0,5fr)_minmax(0,7fr)] items-start gap-6' : 'flex flex-col lg:max-w-content'}>
          <div className="flex min-w-0 flex-col gap-4">
            <SourceTabs sources={sources} value={showing} onChange={choose} />
            <div id={SOURCE_PANEL} role="tabpanel" aria-labelledby={tabIdOf(showing)} className="flex flex-col gap-4">
              {panels[showing]()}
            </div>
          </div>
          {detailOpen && wide && detail()}
        </div>
      )}
      {/* below 1024 px the detail is a sheet over the screen; it can open before the list has loaded (an address opened directly) */}
      {detailOpen && (!wide || view.state !== 'ready') && detail()}
    </div>
  )
}

/** The line under a career's title: the reason it is on the interest list (Decision 83(g)(5)) or the kinds of work it shares (Decision 142). */
function lineOf(career) {
  if (career.reason) {
    return career.reason
  }
  return career.reasons?.length > 0 ? reasonsLine(career.reasons) : null
}

const pillClass =
  'inline-flex min-h-11 items-center gap-2 rounded-full border border-separator px-4 text-subhead font-semibold text-action transition-colors duration-(--duration-fast) ease-standard hover:bg-grouped active:bg-fill active:duration-0'
const markClass = buttonClass('secondary', 'aria-pressed:bg-fill')
const noteBox = 'rounded-card bg-grouped px-4 py-3 text-text-secondary'
