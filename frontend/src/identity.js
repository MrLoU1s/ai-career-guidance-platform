import { useSyncExternalStore } from 'react'

// What the student shows of themselves inside the app (Phase 3 of the redesign). The photo is kept on this device only, in the browser's own
// storage: it is never uploaded and never sent to the language model, so it needs no migration and no consent. Every reader is told when it
// changes, so the tab bar, the headers and the Account screen follow a new photo at once.

export const PHOTO_KEY = 'tunzacv.photo'

const listeners = new Set()

export function getPhoto() {
  try {
    return window.localStorage.getItem(PHOTO_KEY)
  } catch {
    return null
  }
}

/** Keeps a photo (a data URL) on this device, or removes it when given null. A browser that refuses storage simply keeps none. */
export function setPhoto(dataUrl) {
  try {
    if (dataUrl) {
      window.localStorage.setItem(PHOTO_KEY, dataUrl)
    } else {
      window.localStorage.removeItem(PHOTO_KEY)
    }
  } catch {
    /* storage unavailable: the photo is not kept */
  }
  listeners.forEach((listener) => listener())
}

const subscribe = (listener) => {
  listeners.add(listener)
  return () => listeners.delete(listener)
}

export const usePhoto = () => useSyncExternalStore(subscribe, getPhoto, () => null)

/** Up to two capital letters from a name; empty when there is no name. */
export function initialsOf(name) {
  return (name ?? '')
    .split(/\s+/)
    .map((word) => word[0] ?? '')
    .join('')
    .slice(0, 2)
    .toUpperCase()
}
