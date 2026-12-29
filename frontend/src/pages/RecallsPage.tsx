import { keepPreviousData, useQuery } from '@tanstack/react-query'
import {
  AlarmClock,
  ArrowDown,
  ArrowUp,
  ArrowUpDown,
  BellOff,
  CalendarCheck2,
  CalendarClock,
  CalendarDays,
  CalendarX2,
  Search,
  SlidersHorizontal,
  type LucideIcon,
} from 'lucide-react'
import { useState, type ReactNode } from 'react'
import { Link } from 'react-router'

import { Pagination } from '@/components/Pagination'
import { RecallActionDialog, type RecallAction } from '@/components/recalls/RecallDialogs'
import { TreatmentCheckPanel } from '@/components/recalls/TreatmentCheckPanel'
import { StatTile } from '@/components/StatTile'
import { EmptyState, ErrorState } from '@/components/StateViews'
import { Badge } from '@/components/ui/badge'
import { Button, buttonVariants } from '@/components/ui/button'
import { Input, Select } from '@/components/ui/input'
import { Skeleton } from '@/components/ui/skeleton'
import { useDoctors } from '@/hooks/useAppointments'
import { useAuth } from '@/hooks/useAuth'
import { useDebouncedValue } from '@/hooks/useDebouncedValue'
import { formatDate, formatDateTime } from '@/lib/format'
import { formatPhone } from '@/lib/phone'
import type { Tone } from '@/lib/tones'
import { cn } from '@/lib/utils'
import { errorMessage } from '@/services/http'
import {
  CATEGORIES,
  getRecallDashboard,
  outcomeLabel,
  STATUS_LABELS,
  type FollowUpStatus,
  type RecallCategory,
  type RecallRow,
  type RecallSort,
  type RecallSummary,
  type SortDirection,
} from '@/services/recalls'

const PAGE_SIZES = [10, 20, 50]

interface Filters {
  from: string
  to: string
  doctorId: string
  query: string
  category: RecallCategory
  status: FollowUpStatus | ''
  minDaysOverdue: string
}

const NO_FILTERS: Filters = {
  from: '',
  to: '',
  doctorId: '',
  query: '',
  category: 'ALL',
  status: '',
  minDaysOverdue: '',
}

const STATUS_BADGES: Record<FollowUpStatus, 'neutral' | 'primary' | 'success' | 'warning' | 'danger'> = {
  NO_FOLLOW_UP: 'neutral',
  OVERDUE: 'danger',
  DUE_TODAY: 'warning',
  UPCOMING: 'primary',
  SNOOZED: 'neutral',
  BOOKED: 'primary',
  COMPLETED: 'success',
}

const COLUMNS: { key: RecallSort | null; label: string; className?: string }[] = [
  { key: 'patient', label: 'Patient' },
  { key: 'doctor', label: 'Doctor' },
  { key: 'lastVisit', label: 'Last visit' },
  { key: 'followUpDate', label: 'Follow-up date' },
  { key: 'daysOverdue', label: 'Days overdue', className: 'text-right' },
  { key: 'status', label: 'Follow-up status' },
  { key: null, label: 'WhatsApp reminder' },
  { key: null, label: 'Actions', className: 'bg-zinc-800 text-right md:sticky md:right-0' },
]

/** Labels on the dark filter panel. */
const PANEL_LABEL = 'mb-1.5 block text-xs font-medium uppercase tracking-wide text-zinc-300'

/**
 * Patient Follow-Ups: every patient the clinic has seen, with their latest
 * follow-up and where they stand on it. Read-only; all figures come from the
 * server.
 */
export function RecallsPage() {
  const { user } = useAuth()
  const doctors = useDoctors()
  const [filters, setFilters] = useState<Filters>(NO_FILTERS)
  const [sort, setSort] = useState<{ key: RecallSort; direction: SortDirection }>({
    key: 'daysOverdue',
    direction: 'desc',
  })
  const [page, setPage] = useState(0)
  const [size, setSize] = useState(20)
  const [showAdvanced, setShowAdvanced] = useState(true)
  const [acting, setActing] = useState<{ action: RecallAction; row: RecallRow; recallId: string } | null>(null)
  const debouncedQuery = useDebouncedValue(filters.query, 300)

  const params = {
    ...filters,
    query: debouncedQuery,
    sort: sort.key,
    direction: sort.direction,
    page,
    size,
  }
  const dashboard = useQuery({
    queryKey: ['recalls', 'dashboard', params],
    queryFn: ({ signal }) => getRecallDashboard(params, signal),
    placeholderData: keepPreviousData,
    // Bookings and visits made elsewhere in the app, or by a colleague, change this list.
    staleTime: 0,
  })

  /** Any change to what is shown starts again from the first page. */
  function change(patch: Partial<Filters>) {
    setFilters((current) => ({ ...current, ...patch }))
    setPage(0)
  }

  function sortBy(key: RecallSort) {
    setSort((current) =>
      current.key === key
        ? { key, direction: current.direction === 'asc' ? 'desc' : 'asc' }
        : { key, direction: key === 'daysOverdue' || key === 'lastVisit' ? 'desc' : 'asc' },
    )
    setPage(0)
  }

  const data = dashboard.data
  const filtered = JSON.stringify(filters) !== JSON.stringify(NO_FILTERS)

  return (
    <div>
      <header className="mb-5 flex flex-col gap-4 lg:flex-row lg:items-end lg:justify-between">
        <div className="min-w-0">
          <h1 className="flex items-center gap-3 text-3xl font-bold tracking-tight sm:text-4xl">
            <span
              aria-hidden="true"
              className="flex size-12 shrink-0 items-center justify-center rounded-xl bg-fuchsia-700 text-white"
            >
              <CalendarClock className="size-6" />
            </span>
            Patient Follow-Ups
          </h1>
          <p className="mt-2 text-sm text-muted-foreground">
            Patients seen at the clinic, their follow-up date and whether they have come back. Bookings and visits
            update the status and the WhatsApp reminder automatically.
          </p>
        </div>
        <div className="grid gap-3 sm:grid-cols-3 lg:w-auto">
          <div>
            <label htmlFor="recall-clinic" className="mb-1.5 block text-sm font-medium">
              Clinic
            </label>
            {/* A sign-in belongs to one clinic, so there is one choice. */}
            <Select id="recall-clinic" value="own" onChange={() => undefined}>
              <option value="own">{user?.clinicName ?? 'This clinic'}</option>
            </Select>
          </div>
          <div>
            <label htmlFor="recall-from" className="mb-1.5 block text-sm font-medium">
              Follow-up from
            </label>
            <Input
              id="recall-from"
              type="date"
              max={filters.to || undefined}
              value={filters.from}
              onChange={(event) => change({ from: event.target.value })}
            />
          </div>
          <div>
            <label htmlFor="recall-to" className="mb-1.5 block text-sm font-medium">
              Follow-up to
            </label>
            <Input
              id="recall-to"
              type="date"
              min={filters.from || undefined}
              value={filters.to}
              onChange={(event) => change({ to: event.target.value })}
            />
          </div>
        </div>
      </header>

      <TreatmentCheckPanel />

      <div className="mb-4 flex flex-wrap items-center gap-2" role="group" aria-label="Category">
        {CATEGORIES.map((category) => {
          const active = filters.category === category.value
          return (
            <button
              key={category.value}
              type="button"
              aria-pressed={active}
              onClick={() => change({ category: category.value })}
              className={cn(
                'rounded-full border px-4 py-1.5 text-sm font-medium transition-colors',
                active
                  ? 'border-fuchsia-700 bg-fuchsia-700 text-white'
                  : 'border-fuchsia-700 bg-card text-fuchsia-800 hover:bg-fuchsia-50',
              )}
            >
              {category.label}
            </button>
          )
        })}
      </div>

      <section aria-label="Advanced filters" className="mb-5 rounded-xl bg-zinc-800 text-white">
        <div className="flex items-center justify-between gap-3 px-4 py-3 sm:px-5">
          <h2 className="flex items-center gap-2 text-sm font-semibold uppercase tracking-wide">
            <SlidersHorizontal className="size-4" aria-hidden="true" />
            Advanced filters
          </h2>
          <div className="flex items-center gap-2">
            {filtered && (
              <button
                type="button"
                className="rounded-md px-3 py-1.5 text-sm font-medium text-zinc-200 hover:bg-zinc-700"
                onClick={() => {
                  setFilters(NO_FILTERS)
                  setPage(0)
                }}
              >
                Clear filters
              </button>
            )}
            <button
              type="button"
              aria-expanded={showAdvanced}
              className="rounded-md border border-zinc-600 px-3 py-1.5 text-sm font-medium hover:bg-zinc-700"
              onClick={() => setShowAdvanced((shown) => !shown)}
            >
              {showAdvanced ? 'Hide' : 'Show'}
            </button>
          </div>
        </div>
        {showAdvanced && (
          <div className="grid gap-4 border-t border-zinc-700 px-4 py-4 sm:grid-cols-2 sm:px-5 lg:grid-cols-4">
            <div>
              <label htmlFor="recall-search" className={PANEL_LABEL}>
                Search
              </label>
              <div className="relative">
                <Search
                  className="pointer-events-none absolute left-3 top-1/2 size-4 -translate-y-1/2 text-muted-foreground"
                  aria-hidden="true"
                />
                <Input
                  id="recall-search"
                  type="search"
                  className="pl-9"
                  placeholder="Name, patient number or phone"
                  value={filters.query}
                  onChange={(event) => change({ query: event.target.value })}
                />
              </div>
            </div>
            <div>
              <label htmlFor="recall-doctor" className={PANEL_LABEL}>
                Doctor
              </label>
              <Select
                id="recall-doctor"
                value={filters.doctorId}
                onChange={(event) => change({ doctorId: event.target.value })}
              >
                <option value="">All doctors</option>
                {doctors.data?.map((doctor) => (
                  <option key={doctor.id} value={doctor.id}>
                    {doctor.fullName}
                  </option>
                ))}
              </Select>
            </div>
            <div>
              <label htmlFor="recall-status" className={PANEL_LABEL}>
                Follow-up status
              </label>
              <Select
                id="recall-status"
                value={filters.status}
                onChange={(event) => change({ status: event.target.value as FollowUpStatus | '' })}
              >
                <option value="">Any status</option>
                {(Object.keys(STATUS_LABELS) as FollowUpStatus[]).map((status) => (
                  <option key={status} value={status}>
                    {STATUS_LABELS[status]}
                  </option>
                ))}
              </Select>
            </div>
            <div>
              <label htmlFor="recall-min-overdue" className={PANEL_LABEL}>
                Overdue by at least (days)
              </label>
              <Input
                id="recall-min-overdue"
                type="number"
                min={0}
                inputMode="numeric"
                placeholder="Any"
                value={filters.minDaysOverdue}
                onChange={(event) => change({ minDaysOverdue: event.target.value.replace(/[^0-9]/g, '') })}
              />
            </div>
          </div>
        )}
      </section>

      <SummaryCards summary={data?.summary} />

      <section aria-label="Patients" className="overflow-hidden rounded-xl border border-border bg-card shadow-sm">
        {dashboard.isError ? (
          <ErrorState
            title="The follow-ups could not be loaded"
            message={errorMessage(dashboard.error)}
            onRetry={() => void dashboard.refetch()}
          />
        ) : (
          <>
            <div className="overflow-x-auto">
              <table className="w-full text-left text-sm">
                <thead className="bg-zinc-800 text-xs uppercase tracking-wide text-white">
                  <tr>
                    {COLUMNS.map((column) => (
                      <th
                        key={column.label}
                        scope="col"
                        className={cn('whitespace-nowrap px-3 py-2 font-semibold', column.className)}
                        aria-sort={
                          column.key && sort.key === column.key
                            ? sort.direction === 'asc'
                              ? 'ascending'
                              : 'descending'
                            : undefined
                        }
                      >
                        {column.key ? (
                          <SortButton
                            label={column.label}
                            direction={sort.key === column.key ? sort.direction : null}
                            onClick={() => sortBy(column.key as RecallSort)}
                          />
                        ) : (
                          column.label
                        )}
                      </th>
                    ))}
                  </tr>
                </thead>
                <tbody className="divide-y divide-border">
                  {dashboard.isPending &&
                    Array.from({ length: 6 }, (_, index) => (
                      <tr key={index}>
                        <td colSpan={COLUMNS.length} className="px-3 py-2">
                          <Skeleton className="h-5 w-full" />
                        </td>
                      </tr>
                    ))}
                  {data?.items.map((row) => (
                    <PatientRow
                      key={row.patientId}
                      row={row}
                      onAction={(action, recallId) => setActing({ action, row, recallId })}
                    />
                  ))}
                </tbody>
              </table>
            </div>
            {data && data.totalItems === 0 && (
              <EmptyState
                icon={CalendarClock}
                title={filtered ? 'No patients match these filters' : 'No patients to follow up yet'}
                description={
                  filtered
                    ? 'Try a different category, date range or search.'
                    : 'Patients appear here once they have had a completed visit.'
                }
              />
            )}
            {data && data.totalItems > 0 && (
              <div className="flex flex-col border-t border-border sm:flex-row sm:items-center">
                <div className="flex items-center gap-2 px-4 pt-3 sm:px-6 sm:py-3">
                  <label htmlFor="recall-page-size" className="text-sm text-muted-foreground">
                    Rows per page
                  </label>
                  <Select
                    id="recall-page-size"
                    className="w-20"
                    value={String(size)}
                    onChange={(event) => {
                      setSize(Number(event.target.value))
                      setPage(0)
                    }}
                  >
                    {PAGE_SIZES.map((option) => (
                      <option key={option} value={option}>
                        {option}
                      </option>
                    ))}
                  </Select>
                </div>
                <div className="flex-1">
                  <Pagination
                    page={data.page}
                    size={data.size}
                    totalItems={data.totalItems}
                    totalPages={data.totalPages}
                    itemLabel="patients"
                    disabled={dashboard.isFetching}
                    onPageChange={setPage}
                  />
                </div>
              </div>
            )}
          </>
        )}
      </section>

      {acting && (
        <RecallActionDialog
          action={acting.action}
          row={acting.row}
          recallId={acting.recallId}
          onClose={() => setActing(null)}
        />
      )}
    </div>
  )
}

function SummaryCards({ summary }: { summary: RecallSummary | undefined }) {
  const cards: { label: string; icon: LucideIcon; tone: Tone; value: number | undefined }[] = [
    { label: 'Patients with Follow-up', icon: CalendarCheck2, tone: 'fuchsia', value: summary?.withFollowUp },
    { label: 'Patients without Follow-up Date', icon: CalendarX2, tone: 'amber', value: summary?.withoutFollowUpDate },
    { label: 'Overdue', icon: AlarmClock, tone: 'rose', value: summary?.overdue },
    { label: 'Future Follow-ups', icon: CalendarDays, tone: 'blue', value: summary?.futureFollowUps },
    { label: 'Do Not Contact', icon: BellOff, tone: 'indigo', value: summary?.doNotContact },
  ]
  return (
    <dl className="mb-5 grid grid-cols-2 gap-3 md:grid-cols-3 xl:grid-cols-5">
      {cards.map((card) => (
        <StatTile
          key={card.label}
          {...card}
          plain
          value={card.value === undefined ? <Skeleton className="h-9 w-16" /> : card.value.toLocaleString('en-IN')}
        />
      ))}
    </dl>
  )
}

function SortButton({
  label,
  direction,
  onClick,
}: {
  label: string
  direction: SortDirection | null
  onClick: () => void
}) {
  const Icon = direction === 'asc' ? ArrowUp : direction === 'desc' ? ArrowDown : ArrowUpDown
  return (
    <button
      type="button"
      className="inline-flex items-center gap-1 uppercase tracking-wide hover:text-fuchsia-200"
      onClick={onClick}
    >
      {label}
      <Icon className={cn('size-3.5', direction === null && 'opacity-50')} aria-hidden="true" />
    </button>
  )
}

function PatientRow({
  row,
  onAction,
}: {
  row: RecallRow
  onAction: (action: RecallAction, recallId: string) => void
}) {
  const { recallId, status } = row
  const actions: { action: RecallAction; label: string; name: string }[] = [
    { action: 'contact', label: 'Contact', name: 'Record contact' },
    ...(['UPCOMING', 'DUE_TODAY', 'OVERDUE', 'SNOOZED'].includes(status)
      ? [{ action: 'snooze' as const, label: 'Snooze', name: 'Snooze' }]
      : []),
    ...(status !== 'COMPLETED' ? [{ action: 'complete' as const, label: 'Complete', name: 'Mark completed' }] : []),
    ...(status === 'SNOOZED' || row.closedByStaff
      ? [{ action: 'reopen' as const, label: 'Reopen', name: 'Reopen' }]
      : []),
  ]
  return (
    <tr className="hover:bg-muted/40">
      <th scope="row" className="min-w-48 px-3 py-2 font-normal">
        <Link to={`/patients/${row.patientId}`} className="font-medium hover:text-primary hover:underline">
          {row.patientName}
        </Link>
        <div className="text-xs text-muted-foreground">
          <span className="font-mono">{row.patientCode}</span> ·{' '}
          <span className="tabular-nums">{formatPhone(row.phone)}</span>
        </div>
      </th>
      <Cell>{row.doctorName}</Cell>
      <Cell>{formatDate(row.lastVisit)}</Cell>
      <Cell>
        {row.followUpDate ? formatDate(row.followUpDate) : <span className="text-muted-foreground">—</span>}
        {row.instructions && (
          <div className="max-w-56 truncate text-xs text-muted-foreground" title={row.instructions}>
            {row.instructions}
          </div>
        )}
      </Cell>
      <Cell className="text-right tabular-nums">
        {row.status === 'OVERDUE' ? (
          <span className="font-semibold text-destructive">{row.daysOverdue}</span>
        ) : (
          <span className="text-muted-foreground">—</span>
        )}
      </Cell>
      <Cell>
        <div className="flex flex-wrap items-center gap-1">
          <Badge variant={STATUS_BADGES[row.status]}>{STATUS_LABELS[row.status]}</Badge>
          {row.doNotContact && <Badge variant="neutral">Do not contact</Badge>}
        </div>
        {status === 'SNOOZED' && row.snoozedUntil && (
          <div className="text-xs text-muted-foreground">until {formatDate(row.snoozedUntil)}</div>
        )}
        {row.closedByStaff && <div className="text-xs text-muted-foreground">Marked by staff</div>}
        {row.lastContactAt && row.lastContactOutcome && (
          <div className="text-xs text-muted-foreground">
            {outcomeLabel(row.lastContactOutcome)} · {formatDateTime(row.lastContactAt)}
            {row.contactCount > 1 && <> · {row.contactCount} contacts</>}
          </div>
        )}
      </Cell>
      <Cell>
        <ReminderState row={row} />
      </Cell>
      <Cell className="border-l border-border bg-card text-right md:sticky md:right-0">
        <div className="flex justify-end gap-2">
          <Link
            to={`/patients/${row.patientId}`}
            className={buttonVariants({ variant: 'outline', size: 'sm' })}
            aria-label={`View patient: ${row.patientName}`}
          >
            View
          </Link>
          {row.status !== 'BOOKED' && (
            <Link
              to={`/appointments/new?patientId=${row.patientId}&doctorId=${row.doctorId}${
                row.followUpDate && (row.status === 'UPCOMING' || row.status === 'DUE_TODAY')
                  ? `&date=${row.followUpDate}`
                  : ''
              }`}
              className={buttonVariants({ variant: 'outline', size: 'sm' })}
              aria-label={`Book appointment: ${row.patientName}`}
            >
              Book
            </Link>
          )}
          {recallId !== null &&
            actions.map((item) => (
              <Button
                key={item.action}
                size="sm"
                variant="outline"
                title={item.name}
                aria-label={`${item.name}: ${row.patientName}`}
                onClick={() => onAction(item.action, recallId)}
              >
                {item.label}
              </Button>
            ))}
        </div>
      </Cell>
    </tr>
  )
}

/** Where the recall's WhatsApp reminder stands, from the message history. */
function ReminderState({ row }: { row: RecallRow }) {
  const none = <span className="text-muted-foreground">—</span>
  if (row.recallId === null) return none
  switch (row.reminderStatus) {
    case 'PENDING':
    case 'SENDING':
      return (
        <>
          <Badge variant="primary">Scheduled</Badge>
          {row.reminderScheduledAt && (
            <div className="text-xs text-muted-foreground">{formatDateTime(row.reminderScheduledAt)}</div>
          )}
        </>
      )
    case 'SENT':
    case 'DELIVERED':
    case 'READ':
      return (
        <>
          <Badge variant="success">
            {row.reminderStatus === 'SENT' ? 'Sent' : row.reminderStatus === 'DELIVERED' ? 'Delivered' : 'Read'}
          </Badge>
          {row.reminderSentAt && (
            <div className="text-xs text-muted-foreground">{formatDateTime(row.reminderSentAt)}</div>
          )}
        </>
      )
    case 'FAILED':
      return <Badge variant="danger">Failed</Badge>
    case 'CANCELLED':
      return <Badge variant="neutral">Not sent</Badge>
    default:
      return row.doNotContact ? <span className="text-xs text-muted-foreground">No consent</span> : none
  }
}

function Cell({ className, children }: { className?: string; children: ReactNode }) {
  return <td className={cn('whitespace-nowrap px-3 py-2 align-top', className)}>{children}</td>
}
