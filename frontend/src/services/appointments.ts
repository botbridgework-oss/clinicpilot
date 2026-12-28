import { request } from '@/services/http'

export type AppointmentType = 'SCHEDULED' | 'WALK_IN'

export const APPOINTMENT_STATUSES = [
  'BOOKED',
  'CHECKED_IN',
  'IN_CONSULTATION',
  'COMPLETED',
  'CANCELLED',
  'NO_SHOW',
] as const
export type AppointmentStatus = (typeof APPOINTMENT_STATUSES)[number]

export const STATUS_LABELS: Record<AppointmentStatus, string> = {
  BOOKED: 'Booked',
  CHECKED_IN: 'Waiting',
  IN_CONSULTATION: 'In consultation',
  COMPLETED: 'Completed',
  CANCELLED: 'Cancelled',
  NO_SHOW: 'No-show',
}

/** How the appointment came to be booked. */
export type BookingSource = 'RECEPTION' | 'QR' | 'DIRECT_LINK'

export const SOURCE_LABELS: Record<BookingSource, string> = {
  RECEPTION: 'Reception',
  QR: 'Online · QR code',
  DIRECT_LINK: 'Online · link',
}

export interface Appointment {
  id: string
  /** ISO calendar date, e.g. 2027-03-15 */
  appointmentDate: string
  /** "09:15:00"; null for walk-ins */
  slotTime: string | null
  type: AppointmentType
  status: AppointmentStatus
  source: BookingSource
  /** Queue number, given at check-in. */
  tokenNumber: number | null
  reason: string | null
  cancelReason: string | null
  /** When the doctor asked the patient to come back; set on completion. */
  followUpDate: string | null
  /** What the visit was charged, in rupees. Null until billed. */
  billedAmount: number | null
  patient: { id: string; patientCode: string; fullName: string; phone: string }
  doctor: { id: string; fullName: string }
  checkedInAt: string | null
  startedAt: string | null
  completedAt: string | null
  cancelledAt: string | null
  createdAt: string
  version: number
}

export interface Doctor {
  id: string
  fullName: string
  specialization: string | null
  qualification: string | null
  /** Medical council registration number; needed to sign prescriptions. */
  registrationNo: string | null
}

export interface Slot {
  /** "09:15:00" */
  time: string
  available: boolean
}

export interface SlotsResponse {
  doctorId: string
  date: string
  /** False when the doctor has no session on that weekday. */
  working: boolean
  slots: Slot[]
}

/** One working session. `weekday` is ISO: 1 = Monday ... 7 = Sunday. */
export interface ScheduleSession {
  weekday: number
  startTime: string
  endTime: string
  slotMinutes: number
}

export interface AppointmentListParams {
  from: string
  to: string
  doctorId?: string
  statuses?: AppointmentStatus[]
}

export type BookAppointmentInput =
  | {
      type: 'SCHEDULED'
      patientId: string
      doctorId: string
      appointmentDate: string
      slotTime: string
      reason: string | null
    }
  | { type: 'WALK_IN'; patientId: string; doctorId: string; reason: string | null }

export type AppointmentAction = 'check-in' | 'start' | 'complete' | 'cancel' | 'no-show'

const BASE = '/api/v1/appointments'

export function listAppointments(params: AppointmentListParams, signal?: AbortSignal): Promise<Appointment[]> {
  const search = new URLSearchParams({ from: params.from, to: params.to })
  if (params.doctorId) search.set('doctorId', params.doctorId)
  if (params.statuses && params.statuses.length > 0) search.set('status', params.statuses.join(','))
  return request<Appointment[]>(`${BASE}?${search.toString()}`, { signal })
}

export function bookAppointment(input: BookAppointmentInput): Promise<Appointment> {
  return request<Appointment>(BASE, { method: 'POST', body: input })
}

/** Extra input for a status change: a reason when cancelling, a follow-up date when completing. */
export interface StatusChangeDetails {
  reason?: string
  /** ISO date */
  followUpDate?: string
  followUpInstructions?: string
  /** 0 (on the date), 1 or 2 days before the follow-up. */
  reminderDaysBefore?: number
}

export function changeAppointmentStatus(
  id: string,
  action: AppointmentAction,
  details?: StatusChangeDetails,
): Promise<Appointment> {
  let body: unknown
  if (action === 'cancel') body = { reason: details?.reason?.trim() || null }
  if (action === 'complete' && details?.followUpDate) {
    body = {
      followUpDate: details.followUpDate,
      ...(details.followUpInstructions ? { followUpInstructions: details.followUpInstructions } : {}),
      ...(details.reminderDaysBefore !== undefined ? { reminderDaysBefore: details.reminderDaysBefore } : {}),
    }
  }
  return request<Appointment>(`${BASE}/${encodeURIComponent(id)}/${action}`, { method: 'POST', body })
}

export function listDoctors(signal?: AbortSignal): Promise<Doctor[]> {
  return request<Doctor[]>('/api/v1/doctors', { signal })
}

export function getSlots(doctorId: string, date: string, signal?: AbortSignal): Promise<SlotsResponse> {
  return request<SlotsResponse>(
    `/api/v1/doctors/${encodeURIComponent(doctorId)}/slots?date=${encodeURIComponent(date)}`,
    { signal },
  )
}

export function getSchedule(doctorId: string, signal?: AbortSignal): Promise<ScheduleSession[]> {
  return request<ScheduleSession[]>(`/api/v1/doctors/${encodeURIComponent(doctorId)}/schedule`, { signal })
}

export function replaceSchedule(doctorId: string, sessions: ScheduleSession[]): Promise<ScheduleSession[]> {
  return request<ScheduleSession[]>(`/api/v1/doctors/${encodeURIComponent(doctorId)}/schedule`, {
    method: 'PUT',
    body: { sessions },
  })
}
