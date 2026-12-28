import type { Gender, Patient } from '@/services/patients'

const DATE_FORMAT = new Intl.DateTimeFormat('en-IN', { day: '2-digit', month: 'short', year: 'numeric' })
const DATE_TIME_FORMAT = new Intl.DateTimeFormat('en-IN', {
  day: '2-digit',
  month: 'short',
  year: 'numeric',
  hour: 'numeric',
  minute: '2-digit',
})

export const GENDER_LABELS: Record<Gender, string> = {
  MALE: 'Male',
  FEMALE: 'Female',
  OTHER: 'Other',
}

/** Formats an ISO calendar date ("1990-05-17") without shifting it across time zones. */
export function formatDate(isoDate: string): string {
  const [year, month, day] = isoDate.split('-').map(Number)
  return DATE_FORMAT.format(new Date(year, month - 1, day))
}

/** The local calendar date of an ISO instant ("2026-01-05T18:40:00Z"). */
export function formatInstantDate(isoInstant: string): string {
  return DATE_FORMAT.format(new Date(isoInstant))
}

export function formatDateTime(isoInstant: string): string {
  return DATE_TIME_FORMAT.format(new Date(isoInstant))
}

/** "34 yrs", "~34 yrs" when the birth date was estimated from a stated age, or "—". */
export function formatAge(patient: Pick<Patient, 'ageYears' | 'dobEstimated'>): string {
  if (patient.ageYears === null) return '—'
  const unit = patient.ageYears === 1 ? 'yr' : 'yrs'
  return `${patient.dobEstimated ? '~' : ''}${patient.ageYears} ${unit}`
}

export function todayIsoDate(): string {
  const now = new Date()
  const month = String(now.getMonth() + 1).padStart(2, '0')
  const day = String(now.getDate()).padStart(2, '0')
  return `${now.getFullYear()}-${month}-${day}`
}
