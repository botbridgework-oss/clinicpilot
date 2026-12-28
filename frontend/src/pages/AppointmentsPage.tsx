import { CalendarDays, CalendarPlus, ChevronLeft, ChevronRight } from 'lucide-react'
import { Link, useSearchParams } from 'react-router'

import { AppointmentCard } from '@/components/appointments/AppointmentCard'
import { DoctorFilter } from '@/components/appointments/DoctorFilter'
import { PageHeader } from '@/components/PageHeader'
import { EmptyState, ErrorState } from '@/components/StateViews'
import { Button, buttonVariants } from '@/components/ui/button'
import { Card } from '@/components/ui/card'
import { Input, Select } from '@/components/ui/input'
import { Skeleton } from '@/components/ui/skeleton'
import { useAppointmentActions } from '@/hooks/useAppointmentActions'
import { useAppointments, useDoctors } from '@/hooks/useAppointments'
import {
  addDays,
  dayOfMonth,
  formatLongDate,
  formatMonthYear,
  isIsoDate,
  WEEKDAY_SHORT,
  weekDates,
} from '@/lib/datetime'
import { todayIsoDate } from '@/lib/format'
import { cn } from '@/lib/utils'
import { errorMessage } from '@/services/http'
import {
  APPOINTMENT_STATUSES,
  STATUS_LABELS,
  type Appointment,
  type AppointmentStatus,
} from '@/services/appointments'

const HOLDS_A_PLACE: AppointmentStatus[] = ['BOOKED', 'CHECKED_IN', 'IN_CONSULTATION', 'COMPLETED']

/**
 * The appointment calendar: a week strip with the number of appointments on
 * each day, and the selected day's appointments below it. The date, doctor
 * and status filters live in the URL so a view can be bookmarked.
 */
export function AppointmentsPage() {
  const [searchParams, setSearchParams] = useSearchParams()
  const today = todayIsoDate()
  const dateParam = searchParams.get('date')
  const date = isIsoDate(dateParam) ? dateParam : today
  const doctorId = searchParams.get('doctorId') ?? ''
  const statusParam = searchParams.get('status') ?? ''
  const status = (APPOINTMENT_STATUSES as readonly string[]).includes(statusParam)
    ? (statusParam as AppointmentStatus)
    : null

  function update(changes: Record<string, string>) {
    const next = new URLSearchParams(searchParams)
    for (const [key, value] of Object.entries(changes)) {
      if (value) next.set(key, value)
      else next.delete(key)
    }
    if (next.get('date') === today) next.delete('date')
    setSearchParams(next)
  }

  const week = weekDates(date)
  const doctors = useDoctors()
  // The week, for the counts on the strip: never narrowed by status.
  const weekList = useAppointments({ from: week[0], to: week[6], doctorId: doctorId || undefined })
  // The selected day, narrowed by both filters.
  const dayList = useAppointments({
    from: date,
    to: date,
    doctorId: doctorId || undefined,
    statuses: status ? [status] : undefined,
  })
  const actions = useAppointmentActions()

  const countByDate = new Map<string, number>()
  for (const appointment of weekList.data ?? []) {
    if (HOLDS_A_PLACE.includes(appointment.status)) {
      countByDate.set(appointment.appointmentDate, (countByDate.get(appointment.appointmentDate) ?? 0) + 1)
    }
  }

  const bookLink = `/appointments/new?date=${date}${doctorId ? `&doctorId=${doctorId}` : ''}`
  const appointments = dayList.data ?? []

  return (
    <>
      <PageHeader
        title="Appointments"
        description={formatMonthYear(date)}
        actions={
          <Link to={bookLink} className={buttonVariants()}>
            <CalendarPlus aria-hidden="true" />
            Book appointment
          </Link>
        }
      />

      {/* Week navigation */}
      <div className="mb-3 flex flex-wrap items-center gap-2">
        <Button variant="outline" size="icon" aria-label="Previous week" onClick={() => update({ date: addDays(date, -7) })}>
          <ChevronLeft aria-hidden="true" />
        </Button>
        <Button variant="outline" size="icon" aria-label="Next week" onClick={() => update({ date: addDays(date, 7) })}>
          <ChevronRight aria-hidden="true" />
        </Button>
        <Button variant="outline" disabled={date === today} onClick={() => update({ date: '' })}>
          Today
        </Button>
        <Input
          type="date"
          aria-label="Go to date"
          className="w-auto"
          value={date}
          onChange={(event) => {
            if (isIsoDate(event.target.value)) update({ date: event.target.value })
          }}
        />
      </div>

      {/* Week strip */}
      <div role="group" aria-label="Days of the week" className="mb-4 grid grid-cols-7 gap-1 sm:gap-2">
        {week.map((day, index) => {
          const count = countByDate.get(day) ?? 0
          const selected = day === date
          return (
            <button
              key={day}
              type="button"
              aria-pressed={selected}
              aria-label={`${formatLongDate(day)}, ${count} ${count === 1 ? 'appointment' : 'appointments'}`}
              onClick={() => update({ date: day })}
              className={cn(
                'flex flex-col items-center rounded-lg border px-1 py-2 text-center transition-colors',
                selected
                  ? 'border-primary bg-primary text-primary-foreground'
                  : 'border-border bg-card hover:bg-muted',
              )}
            >
              <span className={cn('text-xs', !selected && 'text-muted-foreground')}>{WEEKDAY_SHORT[index]}</span>
              <span className="text-lg font-semibold leading-tight tabular-nums">{dayOfMonth(day)}</span>
              <span
                className={cn(
                  'mt-0.5 text-xs tabular-nums',
                  selected ? 'text-primary-foreground' : count > 0 ? 'font-medium text-primary' : 'text-muted-foreground',
                )}
              >
                {day === today && !selected ? 'Today' : count > 0 ? count : '–'}
              </span>
            </button>
          )
        })}
      </div>

      {/* Filters */}
      <div className="mb-4 grid gap-2 sm:grid-cols-2 lg:max-w-xl">
        <DoctorFilter doctors={doctors.data} value={doctorId} onChange={(value) => update({ doctorId: value })} />
        <Select aria-label="Status" value={status ?? ''} onChange={(event) => update({ status: event.target.value })}>
          <option value="">All statuses</option>
          {APPOINTMENT_STATUSES.map((value) => (
            <option key={value} value={value}>
              {STATUS_LABELS[value]}
            </option>
          ))}
        </Select>
      </div>

      {actions.feedback}

      <Card className="overflow-hidden">
        <h2 className="flex items-center justify-between border-b border-border bg-muted/60 px-4 py-2.5 text-sm font-semibold sm:px-6">
          {formatLongDate(date)}
          {dayList.data && (
            <span className="font-normal tabular-nums text-muted-foreground">{appointments.length}</span>
          )}
        </h2>
        {dayList.isPending ? (
          <div role="status" aria-label="Loading appointments" className="divide-y divide-border">
            {Array.from({ length: 4 }, (_, index) => (
              <div key={index} className="flex items-center gap-3 px-4 py-4 sm:px-6">
                <Skeleton className="size-12" />
                <div className="flex-1 space-y-2">
                  <Skeleton className="h-4 w-2/5" />
                  <Skeleton className="h-3 w-3/5" />
                </div>
              </div>
            ))}
          </div>
        ) : dayList.isError ? (
          <ErrorState
            title="Appointments could not be loaded"
            message={errorMessage(dayList.error)}
            onRetry={() => void dayList.refetch()}
          />
        ) : appointments.length === 0 ? (
          <NoAppointments
            filtered={Boolean(status || doctorId)}
            onClearFilters={() => update({ status: '', doctorId: '' })}
            bookLink={bookLink}
            isPast={date < today}
          />
        ) : (
          <ul
            aria-busy={dayList.isPlaceholderData}
            className={cn('divide-y divide-border transition-opacity', dayList.isPlaceholderData && 'opacity-60')}
          >
            {appointments.map((appointment: Appointment) => (
              <AppointmentCard
                key={appointment.id}
                appointment={appointment}
                today={today}
                showDoctor={doctorId === ''}
                busyId={actions.busyId}
                onAction={actions.onAction}
                onBilling={actions.onBilling}
                onFollowUp={actions.onFollowUp}
              />
            ))}
          </ul>
        )}
      </Card>

      {actions.dialog}
    </>
  )
}

function NoAppointments({
  filtered,
  onClearFilters,
  bookLink,
  isPast,
}: {
  filtered: boolean
  onClearFilters: () => void
  bookLink: string
  isPast: boolean
}) {
  if (filtered) {
    return (
      <EmptyState
        icon={CalendarDays}
        title="No appointments match the filters"
        description="There is nothing on this day for the doctor and status you chose."
        action={
          <Button variant="outline" onClick={onClearFilters}>
            Clear filters
          </Button>
        }
      />
    )
  }
  return (
    <EmptyState
      icon={CalendarDays}
      title="No appointments on this day"
      description={isPast ? 'Nothing was booked for this day.' : 'Nothing is booked for this day yet.'}
      action={
        isPast ? undefined : (
          <Link to={bookLink} className={buttonVariants()}>
            <CalendarPlus aria-hidden="true" />
            Book appointment
          </Link>
        )
      }
    />
  )
}
