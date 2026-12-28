import { CalendarPlus, Footprints, ListChecks, UserPlus } from 'lucide-react'
import type { ReactNode } from 'react'
import { Link } from 'react-router'

import { StatusBadge } from '@/components/appointments/StatusBadge'
import { OnlineBookingPanel } from '@/components/booking/OnlineBookingPanel'
import { useNotices } from '@/components/NotificationBell'
import { PageHeader } from '@/components/PageHeader'
import { ErrorState } from '@/components/StateViews'
import { buttonVariants } from '@/components/ui/button'
import { Card, CardHeader, CardTitle } from '@/components/ui/card'
import { Skeleton } from '@/components/ui/skeleton'
import { useAppointments } from '@/hooks/useAppointments'
import { useAuth } from '@/hooks/useAuth'
import { useReport } from '@/hooks/useBilling'
import { formatLongDate, formatTime } from '@/lib/datetime'
import { todayIsoDate } from '@/lib/format'
import { formatRupees } from '@/lib/money'
import { errorMessage } from '@/services/http'
import type { Appointment } from '@/services/appointments'

const REFRESH_MS = 30_000
const LIST_LIMIT = 5

/**
 * The landing page: today at a glance, from live data. A doctor sees their
 * own patients; the front desk sees the whole clinic. Revenue appears for
 * the clinic owner only, as the server decides.
 */
export function DashboardPage() {
  const { user } = useAuth()
  const today = todayIsoDate()
  const doctorId = user?.role === 'DOCTOR' ? user.id : undefined

  const report = useReport({ from: today, to: today, doctorId })
  const appointments = useAppointments({ from: today, to: today, doctorId }, { refetchIntervalMs: REFRESH_MS })
  const notices = useNotices()

  const all = appointments.data ?? []
  const inConsultation = all.filter((a) => a.status === 'IN_CONSULTATION')
  const waiting = all.filter((a) => a.status === 'CHECKED_IN').sort((a, b) => (a.tokenNumber ?? 0) - (b.tokenNumber ?? 0))
  const upcoming = all.filter((a) => a.status === 'BOOKED')
  const scope = doctorId ? 'Your patients today' : 'The whole clinic today'

  return (
    <>
      <PageHeader
        title={user ? `Welcome, ${user.fullName}` : 'Dashboard'}
        description={`${formatLongDate(today)} · ${scope}`}
        actions={
          <>
            <Link to="/patients/new" className={buttonVariants({ variant: 'outline' })}>
              <UserPlus aria-hidden="true" />
              Register patient
            </Link>
            <Link to="/appointments/new" className={buttonVariants({ variant: 'outline' })}>
              <CalendarPlus aria-hidden="true" />
              Book appointment
            </Link>
            <Link to="/appointments/new?walkIn=1" className={buttonVariants()}>
              <Footprints aria-hidden="true" />
              Add walk-in
            </Link>
          </>
        }
      />

      {notices.length > 0 && (
        <ul aria-label="Needs attention" className="mb-4 grid gap-2 sm:grid-cols-2">
          {notices.map((notice) => (
            <li key={notice.key}>
              <Link
                to={notice.to}
                className="flex items-start gap-3 rounded-lg border border-border bg-card px-4 py-3 hover:bg-muted/60"
              >
                <notice.icon
                  className={`mt-0.5 size-4 shrink-0 ${notice.tone === 'danger' ? 'text-destructive' : 'text-muted-foreground'}`}
                  aria-hidden="true"
                />
                <span>
                  <span className="block text-sm font-medium">{notice.title}</span>
                  <span className="block text-sm text-muted-foreground">{notice.detail}</span>
                </span>
              </Link>
            </li>
          ))}
        </ul>
      )}

      <OnlineBookingPanel doctorId={doctorId} />

      {/* Today's numbers */}
      {report.isPending ? (
        <div role="status" aria-label="Loading today's numbers" className="mb-4 grid grid-cols-2 gap-3 lg:grid-cols-4">
          {Array.from({ length: 4 }, (_, index) => (
            <Skeleton key={index} className="h-24" />
          ))}
        </div>
      ) : report.isError ? (
        <Card className="mb-4">
          <ErrorState
            title="Today's numbers could not be loaded"
            message={errorMessage(report.error)}
            onRetry={() => void report.refetch()}
          />
        </Card>
      ) : (
        <dl className="mb-4 grid grid-cols-2 gap-3 lg:grid-cols-4">
          <Tile label="Appointments today" value={String(report.data.appointments.total)} to="/appointments" />
          <Tile label="Completed" value={String(report.data.appointments.completed)} to="/queue" />
          <Tile label="Waiting now" value={appointments.data ? String(waiting.length) : '—'} to="/queue" />
          <Tile label="New patients" value={String(report.data.newPatients)} to="/patients" />
          {report.data.revenue && (
            <>
              <Tile label="Collected today" value={formatRupees(report.data.revenue.collected)} to="/reports" />
              <Tile label="Pending payments" value={formatRupees(report.data.revenue.pending)} to="/reports" />
            </>
          )}
        </dl>
      )}

      {/* The queue, in brief */}
      {appointments.isPending ? (
        <div role="status" aria-label="Loading today's patients" className="grid gap-4 lg:grid-cols-2">
          <Skeleton className="h-48" />
          <Skeleton className="h-48" />
        </div>
      ) : appointments.isError ? (
        <Card>
          <ErrorState
            title="Today's patients could not be loaded"
            message={errorMessage(appointments.error)}
            onRetry={() => void appointments.refetch()}
          />
        </Card>
      ) : all.length === 0 ? (
        <Card className="flex flex-col items-center px-6 py-10 text-center">
          <div className="flex size-12 items-center justify-center rounded-full bg-muted text-muted-foreground">
            <ListChecks className="size-6" aria-hidden="true" />
          </div>
          <h2 className="mt-4 text-base font-semibold">No appointments today</h2>
          <p className="mt-1 max-w-sm text-sm text-muted-foreground">
            Booked patients and walk-ins for today will appear here as they are added.
          </p>
        </Card>
      ) : (
        <div className="grid gap-4 lg:grid-cols-2">
          <Panel
            title="In the queue"
            count={inConsultation.length + waiting.length}
            emptyText="Nobody is waiting."
            link={{ to: '/queue', label: 'Open the queue' }}
            appointments={[...inConsultation, ...waiting]}
            showDoctor={!doctorId}
          />
          <Panel
            title="Yet to arrive"
            count={upcoming.length}
            emptyText="Everyone booked for today has arrived."
            link={{ to: '/appointments', label: 'Open appointments' }}
            appointments={upcoming}
            showDoctor={!doctorId}
          />
        </div>
      )}
    </>
  )
}

function Tile({ label, value, to }: { label: string; value: string; to: string }) {
  return (
    <Link to={to} className="block rounded-lg border border-border bg-card px-4 py-3 shadow-xs hover:bg-muted/50">
      <dt className="text-xs font-medium uppercase tracking-wide text-muted-foreground">{label}</dt>
      <dd className="mt-1 text-2xl font-semibold tabular-nums">{value}</dd>
    </Link>
  )
}

function Panel({
  title,
  count,
  emptyText,
  link,
  appointments,
  showDoctor,
}: {
  title: string
  count: number
  emptyText: string
  link: { to: string; label: string }
  appointments: Appointment[]
  showDoctor: boolean
}) {
  const shown = appointments.slice(0, LIST_LIMIT)
  const more = appointments.length - shown.length
  const headingId = `dashboard-${title.toLowerCase().replace(/\s+/g, '-')}`
  let body: ReactNode
  if (appointments.length === 0) {
    body = <p className="px-4 py-4 text-sm text-muted-foreground sm:px-6">{emptyText}</p>
  } else {
    body = (
      <ul className="divide-y divide-border">
        {shown.map((appointment) => (
          <li key={appointment.id} className="flex items-center gap-3 px-4 py-2.5 sm:px-6">
            <span className="w-16 shrink-0 text-sm font-semibold tabular-nums text-primary">
              {appointment.tokenNumber !== null
                ? `Token ${appointment.tokenNumber}`
                : appointment.slotTime
                  ? formatTime(appointment.slotTime)
                  : '—'}
            </span>
            <span className="min-w-0 flex-1">
              <Link to={`/patients/${appointment.patient.id}`} className="block truncate text-sm font-medium hover:underline">
                {appointment.patient.fullName}
              </Link>
              {showDoctor && <span className="block truncate text-xs text-muted-foreground">{appointment.doctor.fullName}</span>}
            </span>
            <StatusBadge status={appointment.status} />
          </li>
        ))}
        {more > 0 && <li className="px-4 py-2.5 text-sm text-muted-foreground sm:px-6">and {more} more</li>}
      </ul>
    )
  }
  return (
    <Card className="overflow-hidden">
      <section aria-labelledby={headingId}>
        <CardHeader className="flex items-center justify-between gap-3">
          <CardTitle>
            <span id={headingId}>{title}</span>{' '}
            <span className="font-normal tabular-nums text-muted-foreground">{count}</span>
          </CardTitle>
          <Link to={link.to} className="text-sm font-medium text-primary hover:underline">
            {link.label}
          </Link>
        </CardHeader>
        {body}
      </section>
    </Card>
  )
}
