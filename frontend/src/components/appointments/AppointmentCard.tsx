import { Clock, Footprints } from 'lucide-react'
import { Link } from 'react-router'

import { StatusBadge } from '@/components/appointments/StatusBadge'
import { Badge } from '@/components/ui/badge'
import { Button, buttonVariants } from '@/components/ui/button'
import { formatInstantTime, formatLongDate, formatTime } from '@/lib/datetime'
import { formatRupees } from '@/lib/money'
import { formatPhone } from '@/lib/phone'
import { SOURCE_LABELS, type Appointment, type AppointmentAction } from '@/services/appointments'

interface ActionSpec {
  action: AppointmentAction
  label: string
  primary?: boolean
}

/**
 * What can be done to an appointment next. Mirrors the backend's transition
 * rules so buttons are only offered when they will work; the backend still
 * decides.
 */
export function availableActions(appointment: Appointment, today: string): ActionSpec[] {
  const isToday = appointment.appointmentDate === today
  const isPastOrToday = appointment.appointmentDate <= today
  switch (appointment.status) {
    case 'BOOKED':
      return [
        ...(isToday ? [{ action: 'check-in', label: 'Check in', primary: true } as ActionSpec] : []),
        ...(isPastOrToday ? [{ action: 'no-show', label: 'No-show' } as ActionSpec] : []),
        { action: 'cancel', label: 'Cancel' },
      ]
    case 'CHECKED_IN':
      return [
        { action: 'start', label: 'Start consultation', primary: true },
        { action: 'complete', label: 'Complete' },
        { action: 'no-show', label: 'No-show' },
        { action: 'cancel', label: 'Cancel' },
      ]
    case 'IN_CONSULTATION':
      return [{ action: 'complete', label: 'Complete', primary: true }]
    default:
      return []
  }
}

interface AppointmentCardProps {
  appointment: Appointment
  today: string
  /** Hide the doctor's name when the list is already for one doctor. */
  showDoctor: boolean
  /** The id of the appointment whose action is in flight, if any. */
  busyId: string | null
  onAction: (appointment: Appointment, action: AppointmentAction) => void
  /** Opens the bill for the visit. */
  onBilling: (appointment: Appointment) => void
  /** Opens the follow-up of a completed visit. */
  onFollowUp?: (appointment: Appointment) => void
}

/** One appointment: token or time, patient, status and the next actions. */
export function AppointmentCard({
  appointment,
  today,
  showDoctor,
  busyId,
  onAction,
  onBilling,
  onFollowUp,
}: AppointmentCardProps) {
  const actions = availableActions(appointment, today)
  const busy = busyId === appointment.id
  // A visit can be billed once the patient has arrived; cancelled and missed ones cannot.
  const billable = ['CHECKED_IN', 'IN_CONSULTATION', 'COMPLETED'].includes(appointment.status)

  return (
    <li className="flex flex-col gap-3 px-4 py-3 sm:flex-row sm:items-center sm:px-6">
      <div className="flex min-w-0 flex-1 items-start gap-3">
        <TokenOrTime appointment={appointment} />
        <div className="min-w-0 flex-1">
          <div className="flex flex-wrap items-center gap-x-2 gap-y-1">
            <Link
              to={`/patients/${appointment.patient.id}`}
              className="truncate font-medium hover:text-primary hover:underline"
            >
              {appointment.patient.fullName}
            </Link>
            <StatusBadge status={appointment.status} />
            {appointment.source !== 'RECEPTION' && (
              <Badge variant="primary">{SOURCE_LABELS[appointment.source]}</Badge>
            )}
          </div>
          <p className="mt-0.5 text-sm text-muted-foreground">
            <span className="font-mono text-xs">{appointment.patient.patientCode}</span> ·{' '}
            <span className="tabular-nums">{formatPhone(appointment.patient.phone)}</span>
            {showDoctor && <> · {appointment.doctor.fullName}</>}
          </p>
          <p className="mt-0.5 flex flex-wrap items-center gap-x-3 text-sm text-muted-foreground">
            {appointment.slotTime ? (
              <span className="inline-flex items-center gap-1">
                <Clock className="size-3.5" aria-hidden="true" />
                {formatTime(appointment.slotTime)}
              </span>
            ) : (
              <span className="inline-flex items-center gap-1">
                <Footprints className="size-3.5" aria-hidden="true" />
                Walk-in
              </span>
            )}
            {appointment.checkedInAt && <span>Arrived {formatInstantTime(appointment.checkedInAt)}</span>}
            {appointment.reason && <span className="truncate">{appointment.reason}</span>}
            {appointment.billedAmount !== null && <span>Billed {formatRupees(appointment.billedAmount)}</span>}
          </p>
          {appointment.followUpDate && (
            <p className="mt-0.5 text-sm text-muted-foreground">Follow-up: {formatLongDate(appointment.followUpDate)}</p>
          )}
          {appointment.status === 'CANCELLED' && appointment.cancelReason && (
            <p className="mt-0.5 text-sm text-muted-foreground">Cancelled: {appointment.cancelReason}</p>
          )}
        </div>
      </div>

      {(actions.length > 0 || billable) && (
        <div className="flex flex-wrap gap-2 sm:shrink-0 sm:justify-end">
          {actions.map((spec) => (
            <Button
              key={spec.action}
              size="sm"
              variant={spec.primary ? 'default' : 'outline'}
              disabled={busy}
              aria-label={`${spec.label}: ${appointment.patient.fullName}`}
              onClick={() => onAction(appointment, spec.action)}
            >
              {spec.label}
            </Button>
          ))}
          {billable && (
            <Link
              to={`/appointments/${appointment.id}/prescription`}
              className={buttonVariants({ variant: 'outline', size: 'sm' })}
              aria-label={`Prescription: ${appointment.patient.fullName}`}
            >
              Prescription
            </Link>
          )}
          {onFollowUp && appointment.status === 'COMPLETED' && (
            <Button
              size="sm"
              variant="outline"
              aria-label={`Follow-up: ${appointment.patient.fullName}`}
              onClick={() => onFollowUp(appointment)}
            >
              Follow-up
            </Button>
          )}
          {billable && (
            <Button
              size="sm"
              variant="outline"
              aria-label={`Billing: ${appointment.patient.fullName}`}
              onClick={() => onBilling(appointment)}
            >
              Billing
            </Button>
          )}
        </div>
      )}
    </li>
  )
}

function TokenOrTime({ appointment }: { appointment: Appointment }) {
  if (appointment.tokenNumber !== null) {
    return (
      <div
        className="flex size-12 shrink-0 flex-col items-center justify-center rounded-lg bg-primary-soft text-primary"
        aria-label={`Token ${appointment.tokenNumber}`}
      >
        <span className="text-[10px] font-medium uppercase leading-none" aria-hidden="true">
          Token
        </span>
        <span className="text-lg font-semibold leading-tight tabular-nums" aria-hidden="true">
          {appointment.tokenNumber}
        </span>
      </div>
    )
  }
  return (
    <div className="flex size-12 shrink-0 items-center justify-center whitespace-pre-line rounded-lg bg-muted text-center text-xs font-medium leading-tight text-muted-foreground">
      {appointment.slotTime ? formatTime(appointment.slotTime).replace(' ', '\n') : '—'}
    </div>
  )
}
