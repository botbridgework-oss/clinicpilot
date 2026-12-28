import { Search, UserPlus } from 'lucide-react'
import { useState } from 'react'
import { Link } from 'react-router'

import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { Skeleton } from '@/components/ui/skeleton'
import { useDebouncedValue } from '@/hooks/useDebouncedValue'
import { usePatientList } from '@/hooks/usePatients'
import { formatPhone } from '@/lib/phone'
import { errorMessage } from '@/services/http'
import type { Patient } from '@/services/patients'

interface PatientPickerProps {
  selected: Pick<Patient, 'id' | 'fullName' | 'patientCode' | 'phone'> | null
  onSelect: (patient: Patient | null) => void
}

const RESULT_LIMIT = 6

/** Search the clinic's patients and choose one; shows the choice once made. */
export function PatientPicker({ selected, onSelect }: PatientPickerProps) {
  const [text, setText] = useState('')
  const query = useDebouncedValue(text, 300).trim()
  const results = usePatientList({ query, page: 0, size: RESULT_LIMIT })

  if (selected) {
    return (
      <div className="flex items-center justify-between gap-3 rounded-md border border-border bg-muted/50 px-3 py-2">
        <div className="min-w-0">
          <p className="truncate font-medium">{selected.fullName}</p>
          <p className="text-sm text-muted-foreground">
            <span className="font-mono text-xs">{selected.patientCode}</span> ·{' '}
            <span className="tabular-nums">{formatPhone(selected.phone)}</span>
          </p>
        </div>
        <Button variant="outline" size="sm" onClick={() => onSelect(null)}>
          Change
        </Button>
      </div>
    )
  }

  return (
    <div>
      <div className="relative">
        <Search
          className="pointer-events-none absolute left-3 top-1/2 size-4 -translate-y-1/2 text-muted-foreground"
          aria-hidden="true"
        />
        <Input
          type="search"
          aria-label="Search patients"
          placeholder="Search by name, mobile number or patient number"
          className="pl-9"
          value={text}
          onChange={(event) => setText(event.target.value)}
        />
      </div>

      <div className="mt-2 overflow-hidden rounded-md border border-border">
        {results.isPending ? (
          <div role="status" aria-label="Loading patients" className="space-y-2 p-3">
            <Skeleton className="h-4 w-2/5" />
            <Skeleton className="h-4 w-3/5" />
          </div>
        ) : results.isError ? (
          <p role="alert" className="p-3 text-sm text-destructive">
            {errorMessage(results.error)}
          </p>
        ) : results.data.items.length === 0 ? (
          <p className="p-3 text-sm text-muted-foreground">
            {query ? `No patient matches “${query}”.` : 'No patients registered yet.'}
          </p>
        ) : (
          <ul className="divide-y divide-border">
            {results.data.items.map((patient) => (
              <li key={patient.id}>
                <button
                  type="button"
                  onClick={() => onSelect(patient)}
                  className="flex w-full items-center justify-between gap-3 px-3 py-2 text-left hover:bg-muted"
                >
                  <span className="min-w-0">
                    <span className="block truncate font-medium">{patient.fullName}</span>
                    <span className="block text-sm tabular-nums text-muted-foreground">
                      {formatPhone(patient.phone)}
                    </span>
                  </span>
                  <span className="shrink-0 font-mono text-xs text-muted-foreground">{patient.patientCode}</span>
                </button>
              </li>
            ))}
          </ul>
        )}
      </div>

      <Link
        to="/patients/new"
        className="mt-2 inline-flex items-center gap-1 text-sm font-medium text-primary hover:underline"
      >
        <UserPlus className="size-4" aria-hidden="true" />
        Register a new patient
      </Link>
    </div>
  )
}
