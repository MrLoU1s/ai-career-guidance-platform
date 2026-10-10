import { useEffect, useState } from 'react'
import { ChevronRight, ClipboardList, Compass, FileText, MessageSquare } from 'lucide-react'
import { Link } from 'react-router'

import { getProfile } from '../api.js'
import { NOT_AVAILABLE_YET } from '../components/ui.jsx'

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
    title: 'CV Review',
    description: 'Upload a CV and read section-by-section suggestions.',
    icon: FileText,
    path: '/cv-review',
  },
  {
    title: 'Interview Practice',
    description: 'Answer questions for a chosen career and get written guidance.',
    icon: ClipboardList,
    path: null,
  },
]

export function Dashboard() {
  const [programme, setProgramme] = useState(null)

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

  return (
    <div className="flex flex-col gap-8">
      <div className="flex flex-col gap-2">
        <h1 className="text-3xl">Welcome</h1>
        <p className="text-muted-ink">{programme ? `${programme}. Choose where to continue.` : 'Choose where to continue.'}</p>
      </div>
      <ul className="flex flex-col divide-y divide-border-tint border-y border-border-tint">
        {MODULES.map((module) => (
          <li key={module.title}>
            {module.path ? (
              <Link
                to={module.path}
                className="flex items-center gap-6 rounded-lg px-4 py-6 transition duration-200 hover:bg-surface"
              >
                <ModuleBody module={module} />
                <ChevronRight aria-hidden="true" className="size-6 shrink-0 text-primary" />
              </Link>
            ) : (
              <div aria-disabled="true" className="flex items-center gap-6 px-4 py-6">
                <ModuleBody module={module} unavailable />
              </div>
            )}
          </li>
        ))}
      </ul>
    </div>
  )
}

function ModuleBody({ module, unavailable = false }) {
  const Icon = module.icon
  return (
    <>
      <Icon aria-hidden="true" className={`size-6 shrink-0 ${unavailable ? 'text-muted-ink' : 'text-primary'}`} />
      <span className="flex grow flex-col gap-2">
        <span className={`font-heading text-xl font-semibold ${unavailable ? 'text-muted-ink' : 'text-ink'}`}>
          {module.title}
        </span>
        <span className="text-muted-ink">{module.description}</span>
        {unavailable && <span className="text-sm font-semibold text-muted-ink">{NOT_AVAILABLE_YET}</span>}
      </span>
    </>
  )
}
