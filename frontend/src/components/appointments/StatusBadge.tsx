import { Badge } from '@/components/ui/badge'
import { STATUS_LABELS, type AppointmentStatus } from '@/services/appointments'

const VARIANTS: Record<AppointmentStatus, 'neutral' | 'primary' | 'success' | 'warning' | 'danger'> = {
  BOOKED: 'neutral',
  CHECKED_IN: 'warning',
  IN_CONSULTATION: 'primary',
  COMPLETED: 'success',
  CANCELLED: 'danger',
  NO_SHOW: 'danger',
}

/** The status is always written out; colour only reinforces it. */
export function StatusBadge({ status }: { status: AppointmentStatus }) {
  return <Badge variant={VARIANTS[status]}>{STATUS_LABELS[status]}</Badge>
}
