import { useId, useMemo, useState, type KeyboardEvent } from 'react'

import { searchMedicines, type MedicineOption } from '@/components/prescriptions/medicineSearch'
import { Input } from '@/components/ui/input'
import { cn } from '@/lib/utils'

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
          id={listId}
          role="listbox"
          aria-label="Medicine suggestions"
          className="absolute left-0 right-0 top-full z-20 mt-1 overflow-hidden rounded-md border border-border bg-card shadow-lg"
        >
          {matches.map((name, index) => (
            <li
              key={name}
              id={`${listId}-${index}`}
              role="option"
              aria-selected={active === index}
              className={cn('cursor-pointer px-3 py-2 text-sm', active === index ? 'bg-muted' : 'hover:bg-muted/60')}
              // Keeps focus in the input, so the click lands before the list closes.
              onMouseDown={(event) => event.preventDefault()}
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
