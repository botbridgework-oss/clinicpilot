import type { ScheduleSession } from '@/services/appointments'
import { toSession, type LoginResponse, type Session } from '@/services/auth'
import { request } from '@/services/http'

const BASE = '/api/v1/public/signup'

export interface DoctorDetails {
  fullName: string
  email: string
  phone: string
  password: string
  confirmPassword: string
  /** Hidden from people; only form-filling bots fill it. */
  leaveBlank: string
}

export interface ClinicDetails {
  name: string
  speciality: string
  address: string
  city: string
  state: string
  pincode: string
  phone: string
  consultationFee: string
  sessions: ScheduleSession[]
}

/** Registration is open only when the server can email verification codes. */
export function getSignupAvailability(signal?: AbortSignal): Promise<{ open: boolean }> {
  return request(BASE, { signal, anonymous: true })
}

export function startSignup(details: DoctorDetails): Promise<{ signupId: string }> {
  return request(BASE, { method: 'POST', body: details, anonymous: true })
}

export function resendSignupCode(signupId: string): Promise<void> {
  return request(`${BASE}/${encodeURIComponent(signupId)}/resend`, { method: 'POST', anonymous: true })
}

export function verifySignupCode(signupId: string, code: string): Promise<{ setupToken: string }> {
  return request(`${BASE}/${encodeURIComponent(signupId)}/verify`, { method: 'POST', body: { code }, anonymous: true })
}

/** Creates the clinic and returns its owner's session. */
export async function createClinic(setupToken: string, clinic: ClinicDetails): Promise<Session> {
  const response = await request<LoginResponse>(`${BASE}/clinic`, {
    method: 'POST',
    body: { setupToken, ...clinic },
    anonymous: true,
  })
  return toSession(response)
}
