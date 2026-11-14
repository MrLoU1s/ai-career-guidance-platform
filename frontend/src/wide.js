import { useSyncExternalStore } from 'react'

// Whether the screen is 1024 px or wider (design-system.md §19): the sidebar is on screen, a tab's history is drawn in it, and Careers shows a
// career's detail in a panel beside its rows rather than in a sheet over them (Decision 148).

const WIDE = '(min-width: 64rem)'

const subscribeWide = (notify) => {
  const query = window.matchMedia?.(WIDE)
  query?.addEventListener?.('change', notify)
  return () => query?.removeEventListener?.('change', notify)
}

export const useWide = () => useSyncExternalStore(subscribeWide, () => Boolean(window.matchMedia?.(WIDE)?.matches), () => false)
