import { AccountDeletionPanel } from '../components/AccountDeletionPanel.jsx'
import { AccountPanel } from '../components/AccountPanel.jsx'
import { AppearanceSettings } from '../components/AppearanceSettings.jsx'
import { SessionsPanel } from '../components/SessionsPanel.jsx'

export const SETTINGS_INTRO = 'How TunzaCV looks, and your account. What shapes your careers is on your profile.'

/**
 * Settings (design-system.md §24; Decision 128): the things that are about the app and the account and are changed rarely, which left the
 * Profile so that it holds only what shapes a student's careers. Appearance first, since it is what a student comes here for; then the
 * account, the signed-in devices and deleting the account. A page reached from the Profile and from the sidebar's foot, not a sixth tab:
 * a tab bar holds five areas people use every day (`tab-bars.md › Best practices`), and `settings.md` puts "general, infrequently changed
 * settings" in a settings area of their own. Its arrow goes back to the Profile.
 */
export function Settings() {
  return (
    <div className="flex flex-col gap-6">
      <div className="flex max-w-content flex-col gap-2">
        <h1 className="text-title-1">Settings</h1>
        <p className="text-text-secondary">{SETTINGS_INTRO}</p>
      </div>
      <div className="flex max-w-content flex-col gap-6">
        <AppearanceSettings />
        <AccountPanel />
        <SessionsPanel />
        <AccountDeletionPanel />
      </div>
    </div>
  )
}
