import { useEffect, useId, useMemo, useRef, useState, type KeyboardEvent, type UIEvent } from 'react'

import { searchMedicines, type MedicineOption } from '@/components/prescriptions/medicineSearch'
import { Input } from '@/components/ui/input'
import { cn } from '@/lib/utils'

/** Rows drawn at first, and added each time the end of the list comes near, so typing stays fast. */
const ROWS = 50

interface MedicineNameInputProps {
  id: string
  value: string
  options: MedicineOption[]
  onChange: (name: string) => void
  /** Called after a suggestion is picked, to move on to the next field. */
  onPicked: () => void
}

/**
 * The medicine name, with matching names listed from the first letter. The
 * names are already in the browser, so nothing is fetched while typing. Any
 * other name can still be typed, and none is chosen until the doctor picks it.
 */
export function MedicineNameInput({ id, value, options, onChange, onPicked }: MedicineNameInputProps) {
  const listId = useId()
  const [open, setOpen] = useState(false)
  const [active, setActive] = useState(-1)
  const matches = useMemo(() => (open ? searchMedicines(options, value) : []), [open, options, value])
  const showList = matches.length > 0
  const [rows, setRows] = useState(ROWS)
  const shown = matches.slice(0, Math.max(rows, active + 1))
  const listRef = useRef<HTMLUListElement>(null)

  // A new search starts again from the top of the list.
  useEffect(() => {
    setRows(ROWS)
    if (listRef.current) listRef.current.scrollTop = 0
  }, [matches])

  useEffect(() => {
    if (active >= 0) listRef.current?.children[active]?.scrollIntoView?.({ block: 'nearest' })
  }, [active])

  function onScroll(event: UIEvent<HTMLUListElement>) {
    const list = event.currentTarget
    if (rows < matches.length && list.scrollHeight - list.scrollTop - list.clientHeight < 200) {
      setRows(rows + ROWS)
    }
  }

  function close() {
    setOpen(false)
    setActive(-1)
  }

  function pick(name: string) {
    onChange(name)
    close()
    onPicked()
  }

  function onKeyDown(event: KeyboardEvent<HTMLInputElement>) {
    if (event.key === 'ArrowDown') {
      event.preventDefault()
      if (!open) setOpen(true)
      else if (showList) setActive((current) => (current + 1) % matches.length)
    } else if (event.key === 'ArrowUp' && showList) {
      event.preventDefault()
      setActive((current) => (current <= 0 ? matches.length - 1 : current - 1))
    } else if (event.key === 'Enter' && showList && active >= 0 && active < matches.length) {
      event.preventDefault()
      pick(matches[active])
    } else if (event.key === 'Escape' && open) {
      close()
    }
  }

  return (
    <div className="relative">
      <Input
        id={id}
        role="combobox"
        aria-expanded={showList}
        aria-controls={listId}
        aria-autocomplete="list"
        aria-activedescendant={showList && active >= 0 ? `${listId}-${active}` : undefined}
        autoComplete="off"
        spellCheck={false}
        maxLength={200}
        value={value}
        onChange={(event) => {
          onChange(event.target.value)
          setOpen(true)
          setActive(-1)
        }}
        onKeyDown={onKeyDown}
        onBlur={close}
      />
      {showList && (
        <ul
          ref={listRef}
          id={listId}
          role="listbox"
          onScroll={onScroll}
          // Keeps focus in the input, so a click or a drag of the scroll bar does not close the list first.
          onMouseDown={(event) => event.preventDefault()}
          aria-label="Medicine suggestions"
          className="absolute left-0 right-0 top-full z-20 mt-1 max-h-72 overflow-y-auto overscroll-contain rounded-md border border-border bg-card shadow-lg"
        >
          {shown.map((name, index) => (
            <li
              key={name}
              id={`${listId}-${index}`}
              role="option"
              aria-selected={active === index}
              aria-setsize={matches.length}
              aria-posinset={index + 1}
              className={cn('cursor-pointer px-3 py-2 text-sm', active === index ? 'bg-muted' : 'hover:bg-muted/60')}
              onClick={() => pick(name)}
            >
              {name}
            </li>
          ))}
        </ul>
      )}
    </div>
  )
}
