import { CalendarPlus, Footprints, ListChecks } from 'lucide-react'
import { useState } from 'react'
import { Link } from 'react-router'

import { AppointmentCard } from '@/components/appointments/AppointmentCard'
import { DoctorFilter } from '@/components/appointments/DoctorFilter'
import { PageHeader } from '@/components/PageHeader'
import { EmptyState, ErrorState } from '@/components/StateViews'
import { buttonVariants } from '@/components/ui/button'
import { Card } from '@/components/ui/card'
import { Skeleton } from '@/components/ui/skeleton'
import { useAppointmentActions } from '@/hooks/useAppointmentActions'
import { useAppointments, useDoctors } from '@/hooks/useAppointments'
import { useAuth } from '@/hooks/useAuth'
import { formatLongDate } from '@/lib/datetime'
import { todayIsoDate } from '@/lib/format'
import { errorMessage } from '@/services/http'
import type { Appointment } from '@/services/appointments'

const REFRESH_MS = 15_000

/**
 * Today's queue: who is with the doctor, who is waiting (in token order),
 * who has not arrived yet, and who is done. A doctor sees their own queue
 * first; the front desk sees every doctor.
 */
export function QueuePage() {
  const { user } = useAuth()
  const today = todayIsoDate()
  const [doctorId, setDoctorId] = useState(user?.role === 'DOCTOR' ? user.id : '')

  const doctors = useDoctors()
  const list = useAppointments(
    { from: today, to: today, doctorId: doctorId || undefined },
    { refetchIntervalMs: REFRESH_MS },
  )
  const actions = useAppointmentActions()

  const all = list.data ?? []
  const inConsultation = all.filter((a) => a.status === 'IN_CONSULTATION')
  const waiting = all
    .filter((a) => a.status === 'CHECKED_IN')
    .sort((a, b) => (a.tokenNumber ?? 0) - (b.tokenNumber ?? 0))
  const notArrived = all.filter((a) => a.status === 'BOOKED')
  const finished = all.filter((a) => ['COMPLETED', 'CANCELLED', 'NO_SHOW'].includes(a.status))

  const walkInLink = `/appointments/new?walkIn=1${doctorId ? `&doctorId=${doctorId}` : ''}`
  const showDoctor = doctorId === ''

  return (
    <>
      <PageHeader
        title="Today's queue"
        description={formatLongDate(today)}
        actions={
          <>
            <Link to="/appointments/new" className={buttonVariants({ variant: 'outline' })}>
              <CalendarPlus aria-hidden="true" />
              Book appointment
            </Link>
            <Link to={walkInLink} className={buttonVariants()}>
              <Footprints aria-hidden="true" />
              Add walk-in
            </Link>
          </>
        }
      />

      <div className="mb-4 sm:max-w-xs">
        <DoctorFilter doctors={doctors.data} value={doctorId} onChange={setDoctorId} />
      </div>

      {actions.feedback}

      {list.isPending ? (
        <div role="status" aria-label="Loading queue" className="space-y-4">
          <Skeleton className="h-20" />
          <Skeleton className="h-48" />
        </div>
      ) : list.isError ? (
        <Card>
          <ErrorState
            title="The queue could not be loaded"
            message={errorMessage(list.error)}
            onRetry={() => void list.refetch()}
          />
        </Card>
      ) : all.length === 0 ? (
        <Card>
          <EmptyState
            icon={ListChecks}
            title="No appointments today"
            description="Booked patients and walk-ins for today will appear here."
            action={
              <Link to={walkInLink} className={buttonVariants()}>
                <Footprints aria-hidden="true" />
                Add walk-in
              </Link>
            }
          />
        </Card>
      ) : (
        <>
          <dl className="mb-4 grid grid-cols-2 gap-3 sm:grid-cols-4">
            <Count label="In consultation" value={inConsultation.length} />
            <Count label="Waiting" value={waiting.length} />
            <Count label="Yet to arrive" value={notArrived.length} />
            <Count label="Finished" value={finished.length} />
          </dl>

          <div className="space-y-4">
            <Section
              title="In consultation"
              emptyText="Nobody is with the doctor right now."
              appointments={inConsultation}
              today={today}
              showDoctor={showDoctor}
              actions={actions}
            />
            <Section
              title="Waiting"
              emptyText="Nobody is waiting."
              appointments={waiting}
              today={today}
              showDoctor={showDoctor}
              actions={actions}
            />
            <Section
              title="Yet to arrive"
              emptyText="Everyone booked for today has arrived."
              appointments={notArrived}
              today={today}
              showDoctor={showDoctor}
              actions={actions}
            />
            {finished.length > 0 && (
              <Section
                title="Finished"
                emptyText=""
                appointments={finished}
                today={today}
                showDoctor={showDoctor}
                actions={actions}
              />
            )}
          </div>
        </>
      )}

      {actions.dialog}
    </>
  )
}

function Count({ label, value }: { label: string; value: number }) {
  return (
    <Card className="px-4 py-3">
      <dt className="text-xs font-medium uppercase tracking-wide text-muted-foreground">{label}</dt>
      <dd className="mt-1 text-2xl font-semibold tabular-nums">{value}</dd>
    </Card>
  )
}

interface SectionProps {
  title: string
  emptyText: string
  appointments: Appointment[]
  today: string
  showDoctor: boolean
  actions: ReturnType<typeof useAppointmentActions>
}

function Section({ title, emptyText, appointments, today, showDoctor, actions }: SectionProps) {
  const headingId = `queue-${title.toLowerCase().replace(/\s+/g, '-')}`
  return (
    <Card className="overflow-hidden">
      <section aria-labelledby={headingId}>
        <h2 className="flex items-center justify-between border-b border-border bg-muted/60 px-4 py-2.5 text-sm font-semibold sm:px-6">
          <span id={headingId}>{title}</span>
          <span className="font-normal tabular-nums text-muted-foreground">{appointments.length}</span>
        </h2>
        {appointments.length === 0 ? (
          <p className="px-4 py-4 text-sm text-muted-foreground sm:px-6">{emptyText}</p>
        ) : (
          <ul className="divide-y divide-border">
            {appointments.map((appointment) => (
              <AppointmentCard
                key={appointment.id}
                appointment={appointment}
                today={today}
                showDoctor={showDoctor}
                busyId={actions.busyId}
                onAction={actions.onAction}
                onBilling={actions.onBilling}
                onFollowUp={actions.onFollowUp}
              />
            ))}
          </ul>
        )}
      </section>
    </Card>
  )
}
