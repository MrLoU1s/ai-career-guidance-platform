import { useSyncExternalStore } from 'react'

import { getMe, saveMe } from './api.js'

// What the student shows of themselves inside the app (the redesign, phase 3; Decision 132). The name and how they are addressed are kept on
// the server (`/account/me`) and are never sent to the language model. The photo is kept on this device only, in the browser's own storage,
// under the account's email so that two students on one device do not see each other's: it is never uploaded. Every reader is told when
// anything changes, so the tab bar, the headers and the Account screen follow a new name or photo at once.

export const PHOTO_KEY = 'tunzacv.photo'
/** What the app calls a student with no name: nothing (the avatar falls back to a plain person). */
export const FIRST_NAME = 'FIRST_NAME'
export const FULL_NAME = 'FULL_NAME'
export const ADDRESS_NONE = 'NONE'

const EMPTY = { loaded: false, email: null, name: null, addressAs: FIRST_NAME }
let identity = EMPTY
const listeners = new Set()

function publish(next) {
  identity = next
  listeners.forEach((listener) => listener())
}

const subscribe = (listener) => {
  listeners.add(listener)
  return () => listeners.delete(listener)
}

const photoKey = (email) => (email ? `${PHOTO_KEY}.${email.toLowerCase()}` : null)

/** The photo of the signed-in student: null until their email is known, and when none is set. */
export function getPhoto() {
  const key = photoKey(identity.email)
  if (key === null) {
    return null
  }
  try {
    return window.localStorage.getItem(key)
  } catch {
    return null
  }
}

/** Keeps a photo (a data URL) on this device, or removes it when given null. A browser that refuses storage simply keeps none. */
export function setPhoto(dataUrl) {
  const key = photoKey(identity.email)
  if (key !== null) {
    try {
      if (dataUrl) {
        window.localStorage.setItem(key, dataUrl)
      } else {
        window.localStorage.removeItem(key)
      }
    } catch {
      /* storage unavailable: the photo is not kept */
    }
  }
  // a new snapshot, so every reader draws again
  publish({ ...identity })
}

export const usePhoto = () => useSyncExternalStore(subscribe, getPhoto, () => null)
export const useIdentity = () => useSyncExternalStore(subscribe, () => identity, () => EMPTY)

/** Reads the name and the way of addressing once per sign-in; a failed read leaves the app as it was (no name). */
let reading = null
export function loadIdentity() {
  if (identity.loaded) {
    return Promise.resolve(identity)
  }
  reading ??= Promise.resolve()
    .then(() => getMe())
    .then((me) => {
      publish({ loaded: true, email: me.email, name: me.name ?? null, addressAs: me.addressAs ?? FIRST_NAME })
      return identity
    })
    .catch(() => identity)
    .finally(() => {
      reading = null
    })
  return reading
}

/** Saves the name and/or the way of addressing; the server trims and bounds the name. Rejects with the server's reason. */
export async function saveIdentity({ name = identity.name, addressAs = identity.addressAs }) {
  const me = await saveMe(name ?? '', addressAs)
  publish({ loaded: true, email: me.email, name: me.name ?? null, addressAs: me.addressAs ?? FIRST_NAME })
  return identity
}

/** Signing out: the next person on this device starts with nothing shown (the photo stays on the device under its owner's email). */
export function resetIdentity() {
  reading = null
  publish(EMPTY)
}

/** Up to two capital letters from a name; empty when there is no name. */
export function initialsOf(name) {
  return (name ?? '')
    .split(/\s+/)
    .map((word) => word[0] ?? '')
    .join('')
    .slice(0, 2)
    .toUpperCase()
}

const PHOTO_SIDE = 256

/**
 * A chosen picture, made small enough to keep in the browser's storage: cropped to a square from the middle and drawn at 256 px, as a
 * JPEG. Where the browser cannot draw it (a test, an unusual format) the file is kept as it was read, if it is small enough to store.
 */
export function photoFromFile(file) {
  return new Promise((resolve, reject) => {
    const reader = new FileReader()
    reader.onerror = () => reject(new Error('The picture could not be read.'))
    reader.onload = () => {
      const url = String(reader.result)
      const image = new Image()
      image.onerror = () => reject(new Error('That file is not a picture the app can use.'))
      image.onload = () => {
        try {
          const side = Math.min(image.naturalWidth, image.naturalHeight)
          const canvas = document.createElement('canvas')
          canvas.width = PHOTO_SIDE
          canvas.height = PHOTO_SIDE
          canvas
            .getContext('2d')
            .drawImage(image, (image.naturalWidth - side) / 2, (image.naturalHeight - side) / 2, side, side, 0, 0, PHOTO_SIDE, PHOTO_SIDE)
          resolve(canvas.toDataURL('image/jpeg', 0.85))
        } catch {
          resolve(url.length < 500_000 ? url : null)
        }
      }
      image.src = url
    }
    reader.readAsDataURL(file)
  })
}

/** What the app calls the student: the first word of the name, the whole name, or nothing, as they chose. */
export function addressOf({ name, addressAs }) {
  if (!name || addressAs === ADDRESS_NONE) {
    return null
  }
  return addressAs === FULL_NAME ? name : name.split(' ')[0]
}
