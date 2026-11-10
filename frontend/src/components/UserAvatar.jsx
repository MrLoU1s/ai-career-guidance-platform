import { CircleUser } from 'lucide-react'

import { initialsOf, useIdentity, usePhoto } from '../identity.js'

const SIZE = { sm: 'size-[1.625rem] text-[0.6875rem]', md: 'size-8 text-footnote', lg: 'size-12 text-body', xl: 'size-[5.25rem] text-title-1' }

/**
 * The student's face in the app: their photo when one is set, otherwise the initials of their name, otherwise a plain person. Decorative
 * (aria-hidden): whatever holds it carries the spoken name. `ring` draws the current tab's ring in the action colour.
 */
export function UserAvatar({ size = 'md', ring = false, className = '' }) {
  const photo = usePhoto()
  const { name } = useIdentity()
  const initials = initialsOf(name)
  return (
    <span
      aria-hidden="true"
      className={`inline-flex shrink-0 items-center justify-center overflow-hidden rounded-full bg-fill font-bold text-text-secondary ${SIZE[size]} ${
        ring ? 'ring-2 ring-action' : ''
      } ${className}`}
    >
      {photo ? <img src={photo} alt="" className="size-full object-cover" /> : initials !== '' ? initials : <CircleUser strokeWidth={1.75} className="size-full" />}
    </span>
  )
}
