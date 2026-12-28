import { Loader2, Search } from 'lucide-react'
import { useEffect, useId, useState, type KeyboardEvent } from 'react'
import { useNavigate } from 'react-router'

import { useDebouncedValue } from '@/hooks/useDebouncedValue'
import { usePatientList } from '@/hooks/usePatients'
import { usePopover } from '@/hooks/usePopover'
import { formatPhone } from '@/lib/phone'
import { cn } from '@/lib/utils'
import { errorMessage } from '@/services/http'

const MIN_CHARS = 2
const MAX_RESULTS = 6

/**
 * Patient search in the top bar, available on every page. Type a name,
 * mobile number or patient number; pick a result to open that patient, or
 * see all matches on the Patients page. Arrow keys and Enter work.
 */
export function GlobalSearch() {
  const navigate = useNavigate()
  const listId = useId()
  const { open, setOpen, close, containerRef } = usePopover<HTMLDivElement>()
  const [text, setText] = useState('')
  const [active, setActive] = useState(-1)
  const query = useDebouncedValue(text, 250).trim()
  const enabled = query.length >= MIN_CHARS

  const results = usePatientList({ query: enabled ? query : '', page: 0, size: MAX_RESULTS })
  const patients = enabled && results.data ? results.data.items : []
  const total = enabled && results.data ? results.data.totalItems : 0
  // Options are the patients, then one "see all" row.
  const optionCount = patients.length > 0 ? patients.length + 1 : 0

  useEffect(() => setActive(-1), [query])

  function go(path: string) {
    close()
    setText('')
    navigate(path)
  }

  function choose(index: number) {
    if (index >= 0 && index < patients.length) go(`/patients/${patients[index].id}`)
    else go(`/patients?q=${encodeURIComponent(query)}`)
  }

  function onKeyDown(event: KeyboardEvent<HTMLInputElement>) {
    if (event.key === 'ArrowDown' && optionCount > 0) {
      event.preventDefault()
      setOpen(true)
      setActive((current) => (current + 1) % optionCount)
    } else if (event.key === 'ArrowUp' && optionCount > 0) {
      event.preventDefault()
      setActive((current) => (current <= 0 ? optionCount - 1 : current - 1))
    } else if (event.key === 'Enter' && enabled) {
      event.preventDefault()
      choose(active)
    }
  }

  const showPanel = open && text.trim().length >= MIN_CHARS
  const waiting = showPanel && (!enabled || results.isFetching) && patients.length === 0

  return (
    <div ref={containerRef} className="relative w-full max-w-md">
      <Search
        className="pointer-events-none absolute left-3 top-1/2 size-4 -translate-y-1/2 text-muted-foreground"
        aria-hidden="true"
      />
      <input
        type="search"
        role="combobox"
        aria-label="Search patients"
        aria-expanded={showPanel}
        aria-controls={listId}
        aria-autocomplete="list"
        aria-activedescendant={active >= 0 ? `${listId}-${active}` : undefined}
        autoComplete="off"
        placeholder="Search patients"
        className="h-10 w-full rounded-md border border-input bg-background pl-9 pr-3 text-base placeholder:text-muted-foreground sm:text-sm [&::-webkit-search-cancel-button]:hidden"
        value={text}
        onChange={(event) => {
          setText(event.target.value)
          setOpen(true)
        }}
        onFocus={() => setOpen(true)}
        onKeyDown={onKeyDown}
      />

      {showPanel && (
        <div className="absolute left-0 right-0 top-full z-30 mt-1 overflow-hidden rounded-md border border-border bg-card shadow-lg">
          {waiting ? (
            <p role="status" className="flex items-center gap-2 px-3 py-3 text-sm text-muted-foreground">
              <Loader2 className="size-4 animate-spin" aria-hidden="true" />
              Searching…
            </p>
          ) : results.isError ? (
            <p role="alert" className="px-3 py-3 text-sm text-destructive">
              {errorMessage(results.error)}
            </p>
          ) : patients.length === 0 ? (
            <p className="px-3 py-3 text-sm text-muted-foreground">No patient matches “{query}”.</p>
          ) : (
            <ul id={listId} role="listbox" aria-label="Patients">
              {patients.map((patient, index) => (
                <li
                  key={patient.id}
                  id={`${listId}-${index}`}
                  role="option"
                  aria-selected={active === index}
                  className={cn('cursor-pointer px-3 py-2', active === index ? 'bg-muted' : 'hover:bg-muted/60')}
                  onMouseDown={(event) => event.preventDefault()}
                  onClick={() => choose(index)}
                >
                  <span className="flex items-center justify-between gap-3">
                    <span className="truncate text-sm font-medium">{patient.fullName}</span>
                    <span className="shrink-0 font-mono text-xs text-muted-foreground">{patient.patientCode}</span>
                  </span>
                  <span className="block text-xs tabular-nums text-muted-foreground">{formatPhone(patient.phone)}</span>
                </li>
              ))}
              <li
                id={`${listId}-${patients.length}`}
                role="option"
                aria-selected={active === patients.length}
                className={cn(
                  'cursor-pointer border-t border-border px-3 py-2 text-sm font-medium text-primary',
                  active === patients.length ? 'bg-muted' : 'hover:bg-muted/60',
                )}
                onMouseDown={(event) => event.preventDefault()}
                onClick={() => choose(patients.length)}
              >
                {total > patients.length ? `See all ${total} matches` : 'Open in Patients'}
              </li>
            </ul>
          )}
        </div>
      )}
    </div>
  )
}
