import { useEffect } from 'react'
import { Brain, Download, LogOut, Palette, Shield, Smartphone, Trash2, UserRound, BookOpen } from 'lucide-react'
import { Link } from 'react-router'

import { useAuth } from '../auth/AuthContext.jsx'
import { LogoMark } from '../components/LogoMark.jsx'
import { Row, RowGroup } from '../components/ListRows.jsx'
import { UserAvatar } from '../components/UserAvatar.jsx'
import { OPTIONS, useAppearance } from '../appearance.js'
import { loadIdentity, useIdentity } from '../identity.js'

export const SETTINGS_INTRO = 'How TunzaCV looks, and your account. What shapes your careers is on You.'

/**
 * Settings (the redesign, phase 5; design-system.md §24): an index, like the settings of the apps a student already uses. Their name, photo
 * and email at the top open the account; then rows in groups, each saying what is inside and what is set now; Sign out and Delete my account
 * last and apart. Every row opens a short screen of its own, so none of them is a long page. Reached from You and from the sidebar's foot;
 * its arrow goes back to You. There are no rows for notifications or for downloading one's data: the platform has neither.
 */
export function Settings() {
  const { signOut } = useAuth()
  const identity = useIdentity()
  const { settings } = useAppearance()
  useEffect(() => {
    loadIdentity()
  }, [])
  const look = OPTIONS.palette.find((option) => option.value === settings.palette)?.label
  const accent = OPTIONS.accent.find((option) => option.value === settings.accent)?.label

  return (
    <div className="flex max-w-content flex-col gap-6">
      <h1 className="sr-only">Settings</h1>
      <Link
        to="/settings/account"
        className="flex min-h-[4.5rem] items-center gap-3 rounded-card bg-grouped px-4 py-3 transition-colors duration-(--duration-fast) ease-standard active:bg-fill active:duration-0"
      >
        <UserAvatar size="lg" />
        <span className="flex min-w-0 grow flex-col">
          <span className="truncate text-headline">{identity.name ?? 'Your account'}</span>
          <span className="truncate text-subhead text-text-secondary">{identity.email ?? 'Name, photo, email, password'}</span>
        </span>
      </Link>

      <RowGroup label="Personalise">
        <Row to="/settings/account" icon={UserRound} title="Account" subtitle="Name, photo, email, password" />
        <Row
          to="/settings/appearance"
          icon={Palette}
          title="Appearance"
          subtitle="Look, accent, typeface, density"
          value={accent ? `${look} · ${accent}` : look}
        />
        <Row to="/settings/memory" icon={Brain} title="Memory" subtitle="What the assistant remembers" />
      </RowGroup>

      <RowGroup label="Privacy and data">
        <Row to="/settings/devices" icon={Smartphone} title="Signed-in devices" subtitle="See them, or sign out of all" />
        <Row to="/settings/consent" icon={Shield} title="Consent statement" subtitle="What is kept and what leaves the server" />
        <Row to="/settings/data" icon={Download} title="Download my data" subtitle="A copy of everything kept about you" />
      </RowGroup>

      <RowGroup label="About">
        <Row to="/sources" icon={BookOpen} title="Sources and credits" />
        <Row
          to="/settings/about"
          leading={<LogoMark size={32} />}
          title="TunzaCV"
          subtitle="The mark, the name and the app icon"
        />
      </RowGroup>

      <RowGroup>
        <Row icon={LogOut} title="Sign out" chevron={false} onClick={() => signOut()} />
        <Row to="/settings/delete" icon={Trash2} tone="clay" title="Delete my account" subtitle="Restorable for 14 days" />
      </RowGroup>
    </div>
  )
}

