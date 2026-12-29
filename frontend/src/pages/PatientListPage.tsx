import { QrCode, Search, UserPlus, Users, X } from 'lucide-react'
import { useEffect, useState } from 'react'
import { Link, useNavigate, useSearchParams } from 'react-router'

import { PageHeader } from '@/components/PageHeader'
import { Avatar } from '@/components/Avatar'
import { Pagination } from '@/components/Pagination'
import { PendingRegistrations } from '@/components/patients/PendingRegistrations'
import { EmptyState, ErrorState } from '@/components/StateViews'
import { Button, buttonVariants } from '@/components/ui/button'
import { Card } from '@/components/ui/card'
import { Input } from '@/components/ui/input'
import { Skeleton } from '@/components/ui/skeleton'
import { Table, TableBody, TableCell, TableHead, TableHeaderCell, TableRow } from '@/components/ui/table'
import { useDebouncedValue } from '@/hooks/useDebouncedValue'
import { usePatientList } from '@/hooks/usePatients'
import { formatAge, formatInstantDate, GENDER_LABELS } from '@/lib/format'
import { formatPhone } from '@/lib/phone'
import { cn } from '@/lib/utils'
import { errorMessage } from '@/services/http'
import type { Patient } from '@/services/patients'

export const PATIENT_PAGE_SIZE = 20
const SEARCH_DEBOUNCE_MS = 300

/**
 * The patient list. The search text and page number live in the URL
 * (?q=…&page=…), so a search can be bookmarked and Back returns to it.
 */
export function PatientListPage() {
  const [searchParams, setSearchParams] = useSearchParams()
  const query = searchParams.get('q') ?? ''
  const page = Math.max(Number(searchParams.get('page') ?? '1') || 1, 1) - 1

  // The box updates on every keystroke; the URL (and so the request) follows
  // once typing pauses.
  const [searchText, setSearchText] = useState(query)
  const debouncedText = useDebouncedValue(searchText, SEARCH_DEBOUNCE_MS)

  useEffect(() => {
    const next = debouncedText.trim()
    if (next === query) return
    setSearchParams(next ? { q: next } : {}, { replace: true })
    // Only react to the debounced text; `query` changing by navigation is
    // handled by the effect below.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [debouncedText])

  // Back/forward navigation changes the URL without touching the box.
  useEffect(() => {
    setSearchText((current) => (current.trim() === query ? current : query))
  }, [query])

  const list = usePatientList({ query, page, size: PATIENT_PAGE_SIZE })
  const data = list.data
  const isSearching = query !== ''

  function goToPage(nextPage: number) {
    const params: Record<string, string> = {}
    if (query) params.q = query
    if (nextPage > 0) params.page = String(nextPage + 1)
    setSearchParams(params)
    window.scrollTo({ top: 0 })
  }

  function clearSearch() {
    setSearchText('')
    setSearchParams({}, { replace: true })
  }

  return (
    <>
      <PageHeader
        title="Patients"
        description={data ? `${data.totalItems} ${isSearching ? 'found' : 'registered'}` : undefined}
        actions={
          <>
            <Link to="/patients/qr" className={buttonVariants({ variant: 'outline' })}>
              <QrCode aria-hidden="true" />
              QR code
            </Link>
            <Link to="/patients/new" className={buttonVariants()}>
              <UserPlus aria-hidden="true" />
              Register patient
            </Link>
          </>
        }
      />

      <PendingRegistrations />

      <div className="relative mb-4">
        <Search
          className="pointer-events-none absolute left-3 top-1/2 size-4 -translate-y-1/2 text-muted-foreground"
          aria-hidden="true"
        />
        <Input
          type="search"
          aria-label="Search patients"
          placeholder="Search by name, mobile number or patient number"
          className="pl-9 pr-10 [&::-webkit-search-cancel-button]:hidden"
          value={searchText}
          onChange={(event) => setSearchText(event.target.value)}
        />
        {searchText && (
          <button
            type="button"
            onClick={clearSearch}
            aria-label="Clear search"
            className="absolute right-1 top-1/2 flex size-8 -translate-y-1/2 items-center justify-center rounded-md text-muted-foreground hover:bg-muted hover:text-foreground"
          >
            <X className="size-4" aria-hidden="true" />
          </button>
        )}
      </div>

      <Card className="overflow-hidden">
        {list.isPending ? (
          <LoadingRows />
        ) : list.isError ? (
          <ErrorState
            title="Patients could not be loaded"
            message={errorMessage(list.error)}
            onRetry={() => void list.refetch()}
          />
        ) : data && data.items.length === 0 ? (
          isSearching ? (
            <EmptyState
              icon={Search}
              title="No patients match your search"
              description={`Nothing found for “${query}”. Check the spelling, or try the mobile number or patient number.`}
              action={
                <Button variant="outline" onClick={clearSearch}>
                  Show all patients
                </Button>
              }
            />
          ) : (
            <EmptyState
              icon={Users}
              title="No patients yet"
              description="Register your first patient to start keeping their records here."
              action={
                <Link to="/patients/new" className={buttonVariants()}>
                  <UserPlus aria-hidden="true" />
                  Register patient
                </Link>
              }
            />
          )
        ) : data ? (
          <div
            aria-busy={list.isPlaceholderData}
            className={cn('transition-opacity', list.isPlaceholderData && 'opacity-60')}
          >
            <PatientTable patients={data.items} />
            <PatientCards patients={data.items} />
            <div className="border-t border-border">
              <Pagination
                page={data.page}
                size={data.size}
                totalItems={data.totalItems}
                totalPages={data.totalPages}
                itemLabel="patients"
                disabled={list.isPlaceholderData}
                onPageChange={goToPage}
              />
            </div>
          </div>
        ) : null}
      </Card>
    </>
  )
}

/** Desktop and tablet: a table whose rows open the patient. */
function PatientTable({ patients }: { patients: Patient[] }) {
  const navigate = useNavigate()
  return (
    <div className="hidden md:block">
      <Table>
        <TableHead>
          <TableRow>
            <TableHeaderCell>Patient no.</TableHeaderCell>
            <TableHeaderCell>Name</TableHeaderCell>
            <TableHeaderCell>Mobile</TableHeaderCell>
            <TableHeaderCell>Age / Gender</TableHeaderCell>
            <TableHeaderCell>Registered</TableHeaderCell>
          </TableRow>
        </TableHead>
        <TableBody>
          {patients.map((patient) => (
            <TableRow
              key={patient.id}
              onClick={() => navigate(`/patients/${patient.id}`)}
              className="cursor-pointer hover:bg-muted/50"
            >
              <TableCell className="whitespace-nowrap font-mono text-xs text-muted-foreground">
                {patient.patientCode}
              </TableCell>
              <TableCell>
                <div className="flex items-center gap-3">
                  <Avatar name={patient.fullName} />
                  <Link
                    to={`/patients/${patient.id}`}
                    onClick={(event) => event.stopPropagation()}
                    className="font-medium text-foreground hover:text-primary hover:underline"
                  >
                    {patient.fullName}
                  </Link>
                </div>
              </TableCell>
              <TableCell className="whitespace-nowrap tabular-nums">{formatPhone(patient.phone)}</TableCell>
              <TableCell className="whitespace-nowrap">
                {formatAge(patient)} · {GENDER_LABELS[patient.gender]}
              </TableCell>
              <TableCell className="whitespace-nowrap text-muted-foreground">
                {formatInstantDate(patient.createdAt)}
              </TableCell>
            </TableRow>
          ))}
        </TableBody>
      </Table>
    </div>
  )
}

/** Phones: one tappable card per patient. */
function PatientCards({ patients }: { patients: Patient[] }) {
  return (
    <ul className="divide-y divide-border md:hidden">
      {patients.map((patient) => (
        <li key={patient.id}>
          <Link to={`/patients/${patient.id}`} className="flex items-center gap-3 px-4 py-3 hover:bg-muted/50">
            <Avatar name={patient.fullName} />
            <div className="min-w-0 flex-1">
            <div className="flex items-start justify-between gap-3">
              <span className="min-w-0 truncate font-medium">{patient.fullName}</span>
              <span className="shrink-0 font-mono text-xs text-muted-foreground">{patient.patientCode}</span>
            </div>
            <div className="mt-0.5 text-sm text-muted-foreground">
              <span className="tabular-nums">{formatPhone(patient.phone)}</span> · {formatAge(patient)} ·{' '}
              {GENDER_LABELS[patient.gender]}
            </div>
            </div>
          </Link>
        </li>
      ))}
    </ul>
  )
}

function LoadingRows() {
  return (
    <div role="status" aria-label="Loading patients" className="divide-y divide-border">
      {Array.from({ length: 6 }, (_, index) => (
        <div key={index} className="flex items-center gap-4 px-4 py-4 sm:px-6">
          <Skeleton className="hidden h-4 w-20 md:block" />
          <div className="min-w-0 flex-1 space-y-2">
            <Skeleton className="h-4 w-2/5" />
            <Skeleton className="h-3 w-3/5 md:hidden" />
          </div>
          <Skeleton className="hidden h-4 w-32 md:block" />
          <Skeleton className="hidden h-4 w-24 md:block" />
        </div>
      ))}
    </div>
  )
}
