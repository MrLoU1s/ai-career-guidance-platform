import { useEffect, useState } from 'react'
import { ChevronRight, ClipboardList, Compass, FileText, ListChecks, MessageSquare } from 'lucide-react'
import { Link, useNavigate } from 'react-router'

import { getNextStep, getProfile, startConversation } from '../api.js'
import { destinationOf } from '../chat/actions.js'
import { FLOWS } from '../chat/flows.js'
import { describe } from '../errors.js'
import { DASHBOARD_DESCRIPTION, DASHBOARD_TITLE } from '../interestText.js'
import { ErrorMessage, secondaryButtonClass } from '../components/ui.jsx'

// The student dashboard (Figure 4.10; screen S7): the four modules as four equal entry points. No name is
// shown, because none is stored (Decision 53, D11). The only personal detail is the saved programme (the
// Figure 4.10 interpretation), read from the profile as UC-01's main flow loads it. If the profile cannot
// be read, the line simply leaves the programme out.
const MODULES = [
  {
    title: 'Career Guidance',
    description: 'Ask questions and get answers drawn from named source documents.',
    icon: MessageSquare,
    path: '/guidance',
  },
  {
    title: 'Career Recommendations',
    description: 'See five careers ranked from the profile you have written.',
    icon: Compass,
    path: '/recommendations',
  },
  {
    title: 'CV Coaching',
    description: 'Coach your CV against a real job: what it asks for, what your CV shows, and projects for the gaps.',
    icon: FileText,
    path: '/cv-coaching',
  },
  {
    title: 'Interview Practice',
    description: 'Answer questions for a chosen career and get written guidance.',
    icon: ClipboardList,
    path: '/interview',
  },
]

// Decision 83(d): the interest check is reached from the Dashboard too. It is a way to a list of careers, not a fifth module of the
// platform (the four above are), so it sits apart from them. Not now returns here; a finished check goes to the Recommendations.
const INTEREST_CHECK = {
  title: DASHBOARD_TITLE,
  description: DASHBOARD_DESCRIPTION,
  icon: ListChecks,
  path: '/interests',
  state: { back: '/dashboard', done: '/recommendations' },
}

export function Dashboard() {
  const [programme, setProgramme] = useState(null)
  // The one thing to do next, by the server's rules (item J2). A failure shows nothing: the four modules are all that was there.
  const [next, setNext] = useState(null)
  const [startError, setStartError] = useState(null)
  const navigate = useNavigate()

  useEffect(() => {
    let current = true
    getProfile()
      .then((profile) => {
        if (current) {
          setProgramme(profile?.courseHistory?.programme ?? null)
        }
      })
      .catch(() => {})
    return () => {
      current = false
    }
  }, [])

  useEffect(() => {
    let current = true
    getNextStep()
      .then((found) => {
        if (current) {
          setNext(found?.step ?? null)
        }
      })
      .catch(() => {})
    return () => {
      current = false
    }
  }, [])

  const suggestion = next === null ? null : destinationOf(next)
  // A first welcome (item J1): a profile still to set up is offered as a short conversation, with the form as the alternative.
  const startsFlow = next?.kind === 'START' && typeof next.label === 'string' && Object.hasOwn(FLOWS, next.target)

  async function begin() {
    setStartError(null)
    try {
      const created = await startConversation({ flow: FLOWS[next.target] })
      navigate(`/guidance/${created.conversationId}`)
    } catch (error) {
      setStartError(describe(error))
    }
  }

  return (
    <div className="flex flex-col gap-8">
      <div className="flex flex-col gap-2">
        <h1 className="text-title-1">Welcome</h1>
        <p className="text-text-secondary">{programme ? `${programme}. Choose where to continue.` : 'Choose where to continue.'}</p>
      </div>
      {startsFlow && (
        <section aria-label="Suggested next step" className="flex flex-col gap-4 rounded-card bg-grouped p-6">
          <h2 className="text-subhead font-semibold text-text-secondary">Suggested next step</h2>
          <div className="flex flex-wrap items-center gap-4">
            <button type="button" onClick={begin} className={secondaryButtonClass}>
              {next.label}
            </button>
            <Link to="/profile" className="rounded-control font-semibold text-action underline underline-offset-4 transition-colors duration-(--duration-fast) ease-standard hover:bg-fill">
              Fill in the form instead
            </Link>
          </div>
          <ErrorMessage>{startError}</ErrorMessage>
        </section>
      )}
      {suggestion !== null && (
        <section aria-label="Suggested next step" className="flex flex-col gap-2 rounded-card bg-grouped p-6">
          <h2 className="text-subhead font-semibold text-text-secondary">Suggested next step</h2>
          <Link {...suggestion} className="flex items-center gap-4 rounded-control font-semibold text-action underline underline-offset-4 transition-colors duration-(--duration-fast) ease-standard hover:bg-fill">
            <span className="grow">{next.label}</span>
            <ChevronRight aria-hidden="true" strokeWidth={1.75} className="size-[1.25em] shrink-0 text-text-secondary" />
          </Link>
        </section>
      )}
      <ul className="flex flex-col divide-y divide-separator border-y border-separator">
        {MODULES.map((module) => (
          <li key={module.title}>
            <Link
              to={module.path}
              className="flex items-center gap-6 rounded-control px-4 py-6 transition-colors duration-(--duration-fast) ease-standard hover:bg-grouped"
            >
              <ModuleBody module={module} />
              <ChevronRight aria-hidden="true" strokeWidth={1.75} className="size-[1.25em] shrink-0 text-text-secondary" />
            </Link>
          </li>
        ))}
      </ul>
      <section aria-label={DASHBOARD_TITLE}>
        <Link
          to={INTEREST_CHECK.path}
          state={INTEREST_CHECK.state}
          className="flex items-center gap-6 rounded-control px-4 py-6 transition-colors duration-(--duration-fast) ease-standard hover:bg-grouped"
        >
          <ModuleBody module={INTEREST_CHECK} />
          <ChevronRight aria-hidden="true" strokeWidth={1.75} className="size-[1.25em] shrink-0 text-text-secondary" />
        </Link>
      </section>
    </div>
  )
}

function ModuleBody({ module }) {
  const Icon = module.icon
  return (
    <>
      <Icon aria-hidden="true" strokeWidth={1.75} className="size-[1.25em] shrink-0" />
      <span className="flex grow flex-col gap-2">
        <span className="text-headline text-text">{module.title}</span>
        <span className="text-text-secondary">{module.description}</span>
      </span>
    </>
  )
}
