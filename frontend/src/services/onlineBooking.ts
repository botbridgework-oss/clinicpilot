import { request } from '@/services/http'
import type { AppointmentStatus, BookingSource } from '@/services/appointments'
import type { Gender } from '@/services/patients'

// -- public (no sign-in) ------------------------------------------------------

export interface BookingPageInfo {
  clinicName: string
  /** E.164 */
  clinicPhone: string
  doctors: { id: string; fullName: string; specialization: string | null }[]
}

/** A date with at least one free time. */
export interface FreeDay {
  /** ISO date */
  date: string
  /** "09:15:00" */
  times: string[]
}

export interface OnlineBookingInput {
  fullName: string
  phone: string
  gender: Gender
  doctorId: string
  date: string
  time: string
  whatsappOptIn: boolean
  /** The visitor came from the QR code's page. */
  fromQr: boolean
  /** A hidden field people never see; the server refuses a booking that fills it in. */
  leaveBlank: string
}

/** One booking as its private link shows it. Never carries the patient's name or number. */
export interface BookingView {
  clinicName: string
  clinicPhone: string
  doctorId: string
  doctorName: string
  date: string
  time: string
  status: AppointmentStatus
  canRequestChange: boolean
  canReschedule: boolean
  lastRequest: {
    type: 'CANCEL' | 'RESCHEDULE'
    requestedDate: string | null
    requestedTime: string | null
    status: 'PENDING' | 'ACCEPTED' | 'DECLINED'
  } | null
  /** Today's queue, from check-in until the visit ends. nowSeeing: the token with the doctor. */
  queue?: { token: number; ahead: number; nowSeeing: number | null } | null
}

/** The clinic's booking page, on the same token as its QR code. */
export function bookingUrl(token: string, origin = window.location.origin): string {
  return `${origin}/book/${token}`
}

const clinicPath = (token: string) => `/api/v1/public/booking/${encodeURIComponent(token)}`
const managePath = (token: string) => `/api/v1/public/bookings/${encodeURIComponent(token)}`

/** A doctor on the public "Find a doctor" page. */
export interface ListedDoctor {
  id: string
  fullName: string
  qualification: string | null
  speciality: string | null
  clinicName: string
  address: string
  city: string
  state: string
  /** The doctor's own page, /dr/{slug}. */
  slug: string
}

/** A doctor's own public page. */
export interface DoctorPage extends Omit<ListedDoctor, 'slug'> {
  clinicPhone: string
  pincode: string
  /** weekday is ISO: 1 = Monday */
  hours: { weekday: number; startTime: string; endTime: string }[]
  /** The clinic's booking link, which the booking itself uses. */
  bookingToken: string
}

export function doctorPagePath(slug: string): string {
  return `/dr/${encodeURIComponent(slug)}`
}

export function getDoctorPage(slug: string, signal?: AbortSignal): Promise<DoctorPage> {
  return request<DoctorPage>(`/api/v1/public/doctors/${encodeURIComponent(slug)}`, { signal, anonymous: true })
}

/** @param speciality one of the server's choices, such as "dentist"; '' for all */
export function findDoctors(text: string, speciality: string, signal?: AbortSignal): Promise<ListedDoctor[]> {
  const query = new URLSearchParams({ q: text, speciality })
  return request<ListedDoctor[]>(`/api/v1/public/doctors?${query}`, { signal, anonymous: true })
}

export function getBookingPage(token: string, signal?: AbortSignal): Promise<BookingPageInfo> {
  return request<BookingPageInfo>(clinicPath(token), { signal, anonymous: true })
}

export function getFreeTimes(token: string, doctorId: string, signal?: AbortSignal): Promise<FreeDay[]> {
  return request<FreeDay[]>(`${clinicPath(token)}/doctors/${encodeURIComponent(doctorId)}/free-times`, {
    signal,
    anonymous: true,
  })
}

export function bookOnline(
  token: string,
  input: OnlineBookingInput,
): Promise<{ manageToken: string; booking: BookingView }> {
  return request(clinicPath(token), { method: 'POST', body: input, anonymous: true })
}

export function getBooking(manageToken: string, signal?: AbortSignal): Promise<BookingView> {
  return request<BookingView>(managePath(manageToken), { signal, anonymous: true })
}

export function getFreeTimesForBooking(manageToken: string, signal?: AbortSignal): Promise<FreeDay[]> {
  return request<FreeDay[]>(`${managePath(manageToken)}/free-times`, { signal, anonymous: true })
}

export function requestCancellation(manageToken: string, note: string | null): Promise<BookingView> {
  return request<BookingView>(`${managePath(manageToken)}/cancel-request`, {
    method: 'POST',
    body: { note },
    anonymous: true,
  })
}

export function requestReschedule(
  manageToken: string,
  input: { date: string; time: string; note: string | null },
): Promise<BookingView> {
  return request<BookingView>(`${managePath(manageToken)}/reschedule-request`, {
    method: 'POST',
    body: input,
    anonymous: true,
  })
}

// -- staff --------------------------------------------------------------------

export interface BookingSettings {
  enabled: boolean
  maxDaysAhead: number
  minNoticeMinutes: number
  /** The clinic's doctors appear on the public "Find a doctor" page while booking is on. */
  listed: boolean
}

export interface OnlineBookingRow {
  appointmentId: string
  date: string
  time: string
  source: BookingSource
  patientId: string
  patientCode: string
  patientName: string
  patientPhone: string
  /** What the person typed, when it is not the patient's name on file. */
  bookedName: string | null
  doctorName: string
  bookedAt: string
}

export interface ChangeRequestRow {
  id: string
  type: 'CANCEL' | 'RESCHEDULE'
  appointmentId: string
  date: string
  time: string
  requestedDate: string | null
  requestedTime: string | null
  note: string | null
  patientId: string
  patientName: string
  patientPhone: string
  doctorName: string
  createdAt: string
}

export interface BookingDesk {
  /** Upcoming online bookings, newest first. */
  bookings: OnlineBookingRow[]
  requests: ChangeRequestRow[]
}

export interface DoctorPageLink {
  doctorId: string
  fullName: string
  slug: string
}

export function getDoctorPages(signal?: AbortSignal): Promise<DoctorPageLink[]> {
  return request<DoctorPageLink[]>('/api/v1/online-booking/doctor-pages', { signal })
}

export function getBookingSettings(signal?: AbortSignal): Promise<BookingSettings> {
  return request<BookingSettings>('/api/v1/online-booking/settings', { signal })
}

export function saveBookingSettings(settings: BookingSettings): Promise<BookingSettings> {
  return request<BookingSettings>('/api/v1/online-booking/settings', { method: 'PUT', body: settings })
}

export function getBookingDesk(doctorId?: string, signal?: AbortSignal): Promise<BookingDesk> {
  return request<BookingDesk>(
    `/api/v1/online-booking/desk${doctorId ? `?doctorId=${encodeURIComponent(doctorId)}` : ''}`,
    { signal },
  )
}

export function answerChangeRequest(id: string, answer: 'accept' | 'decline'): Promise<void> {
  return request<void>(`/api/v1/online-booking/requests/${encodeURIComponent(id)}/${answer}`, { method: 'POST' })
}
