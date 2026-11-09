import { useEffect, useId, useRef, useState } from 'react'
import { Ellipsis } from 'lucide-react'

import { TrashIcon } from './AnimatedIcons.jsx'
import { IconButton } from './controls.jsx'

/**
 * An overflow menu (design-system.md §6.1, §7 and §17; T-29): the More icon button (`Ellipsis`) in a bar or on a row, opening a short list
 * of what can be done to one thing (rename, delete). The menu is `page` with the float shadow and `radius-card`, under the button and
 * aligned to its trailing edge, each item a 44 px row of words with its icon, a destructive one with its icon in clay and its words as the others
 * (Decision 131, "quiet"; pressed, the clay fill, as the destructive button). It follows the menu button pattern: the button says it opens a menu and whether it is open; opening moves focus
 * to the first item; the arrow keys, Home and End move between items; Escape closes it and returns focus to the button; Tab, a press
 * outside it, or choosing an item closes it. Choosing runs the item's `onSelect` after the menu has closed, so an item that opens a sheet
 * hands the sheet the button to return focus to.
 *
 * @param items each `{ label, onSelect, destructive, icon }`; a destructive item without an icon is drawn with the trash
 */
export function OverflowMenu({ label, items, disabled = false, className = '' }) {
  const [open, setOpen] = useState(false)
  const button = useRef(null)
  const menu = useRef(null)
  const menuId = useId()

  const entries = () => [...(menu.current?.querySelectorAll('[role="menuitem"]') ?? [])]

  useEffect(() => {
    if (!open) {
      return undefined
    }
    entries()[0]?.focus()
    function outside(event) {
      if (!menu.current?.contains(event.target) && !button.current?.contains(event.target)) {
        setOpen(false)
      }
    }
    document.addEventListener('pointerdown', outside)
    return () => document.removeEventListener('pointerdown', outside)
  }, [open])

  function close(refocus) {
    setOpen(false)
    if (refocus) {
      button.current?.focus()
    }
  }

  function onKeyDown(event) {
    const list = entries()
    const at = list.indexOf(document.activeElement)
    const go = (index) => {
      event.preventDefault()
      list[(index + list.length) % list.length]?.focus()
    }
    if (event.key === 'ArrowDown') {
      go(at + 1)
    } else if (event.key === 'ArrowUp') {
      go(at - 1)
    } else if (event.key === 'Home') {
      go(0)
    } else if (event.key === 'End') {
      go(list.length - 1)
    } else if (event.key === 'Escape') {
      event.preventDefault()
      event.stopPropagation()
      close(true)
    } else if (event.key === 'Tab') {
      close(false)
    }
  }

  function choose(item) {
    // focus goes back to the button first, so what the item opens (a sheet) returns focus there when it closes
    close(true)
    item.onSelect()
  }

  return (
    <div className={`relative inline-flex ${className}`}>
      <IconButton
        ref={button}
        label={label}
        icon={Ellipsis}
        disabled={disabled}
        aria-haspopup="menu"
        aria-expanded={open}
        aria-controls={open ? menuId : undefined}
        onClick={() => setOpen((current) => !current)}
        onKeyDown={(event) => {
          if (event.key === 'ArrowDown' && !open) {
            event.preventDefault()
            setOpen(true)
          }
        }}
      />
      {open && (
        <ul
          ref={menu}
          id={menuId}
          role="menu"
          aria-label={label}
          onKeyDown={onKeyDown}
          className={
            'absolute top-full right-0 z-40 mt-1 flex w-max max-w-[85vw] min-w-[12rem] flex-col rounded-card bg-page py-1 shadow-float ' +
            'transition-opacity duration-(--duration-fast) ease-standard starting:opacity-0'
          }
        >
          {items.map((item) => {
            const Icon = item.icon ?? (item.destructive ? TrashIcon : null)
            return (
            <li key={item.label} role="none">
              <button
                type="button"
                role="menuitem"
                tabIndex={-1}
                onClick={() => choose(item)}
                className={
                  'group flex min-h-11 w-full items-center gap-3 px-4 text-left wrap-anywhere transition-colors duration-(--duration-fast) ' +
                  'ease-standard active:duration-0 ' +
                  (item.destructive ? 'text-text active:bg-clay active:text-on-clay' : 'text-text active:bg-fill')
                }
              >
                {Icon && (
                  <Icon
                    aria-hidden="true"
                    strokeWidth={1.75}
                    className={`size-[1.25em] shrink-0 ${item.destructive ? 'text-clay group-active:text-on-clay' : 'text-text-secondary'}`}
                  />
                )}
                {item.label}
              </button>
            </li>
            )
          })}
        </ul>
      )}
    </div>
  )
}
