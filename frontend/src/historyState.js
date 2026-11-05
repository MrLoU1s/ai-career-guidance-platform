// What the browser's history keeps for a screen besides its address (T-22, IX-01, IX-02; design-system.md §21): which parts of it were open,
// and whether a drawer or a sheet is over it. The router is the plain one (Decision 114: it does not move to a data router), which stores
// the entry's own state under `usr`; this adds to that state in place and never replaces what the router put there.

const OPEN = '__open'
const MODAL = '__modal'

function entry() {
  try {
    const state = window.history.state
    return state !== null && typeof state === 'object' ? state : {}
  } catch {
    return {}
  }
}

/** Whether the part called `id` was left open (`true`) or closed (`false`) on this history entry; `undefined` when it was never touched. */
export function recalledOpen(id) {
  const held = entry().usr?.[OPEN]
  return held !== null && typeof held === 'object' ? held[id] : undefined
}

/** Remembers on this history entry that the part called `id` is open or closed, so Back and Forward return to the screen as it was left. */
export function rememberOpen(id, open) {
  try {
    const state = entry()
    const usr = state.usr !== null && typeof state.usr === 'object' ? state.usr : {}
    if (usr[OPEN]?.[id] === open) {
      return
    }
    window.history.replaceState({ ...state, usr: { ...usr, [OPEN]: { ...usr[OPEN], [id]: open } } }, '')
  } catch {
    // a browser that will not let the state be written keeps the part's state for this visit only
  }
}

// Back closes a drawer or a sheet before it leaves the screen (T-22). Opening one adds an entry to the history; Back, which lands on the
// entry before it, closes whatever was opened after that entry; closing one on the page takes its entry off again, when it is the one
// showing. An entry that cannot be taken off (the student went to another screen with the drawer open) is stepped over when Back reaches
// it, so one press of Back is one step, never an invisible one.

let next = 1
const open = []
const spent = new Set()
let listening = false

const markOf = (state) => (state !== null && typeof state === 'object' ? (state[MODAL] ?? null) : null)

function onPop() {
  const showing = markOf(window.history.state)
  if (showing !== null && spent.has(showing)) {
    window.history.back()
    return
  }
  const above = showing === null ? -1 : open.findIndex((modal) => modal.id === showing)
  for (let index = open.length - 1; index > above; index -= 1) {
    open[index].left = true
    open[index].close()
  }
}

/**
 * A modal (a sheet, the drawer) has opened over the screen: adds a history entry for it and says what to call when Back leaves it.
 * @returns what to call when the modal closes for any other reason (a button, Escape, the screen changing)
 */
export function openModalEntry(close) {
  if (!listening) {
    listening = true
    window.addEventListener('popstate', onPop)
  }
  const modal = { id: next, close, left: false }
  next += 1
  open.push(modal)
  try {
    window.history.pushState({ ...entry(), [MODAL]: modal.id }, '')
  } catch {
    // without a history to write to, Back simply leaves the screen as it always did
  }
  return function release() {
    const at = open.indexOf(modal)
    if (at >= 0) {
      open.splice(at, 1)
    }
    spent.add(modal.id)
    if (!modal.left) {
      // closed on the page: its entry comes off the history if it is the one showing, and is stepped over later if it is not
      setTimeout(() => {
        if (markOf(window.history.state) === modal.id) {
          window.history.back()
        }
      }, 0)
    }
  }
}
