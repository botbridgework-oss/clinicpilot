import { request } from '@/services/http'
import type { Doctor } from '@/services/appointments'

export const DUPLICATE_POLICIES = ['NAME_AND_PHONE', 'PHONE', 'NONE'] as const
export type DuplicatePolicy = (typeof DUPLICATE_POLICIES)[number]

export const DUPLICATE_POLICY_LABELS: Record<DuplicatePolicy, string> = {
  NAME_AND_PHONE: 'Same name and mobile number (family members can share a number)',
  PHONE: 'Same mobile number (one patient per number)',
  NONE: 'No check',
}

/** The signed-in clinic's profile: what is printed on prescriptions and used in messages. */
export interface Clinic {
  id: string
  name: string
  addressLine1: string
  addressLine2: string | null
  city: string
  state: string
  pincode: string
  /** E.164 */
  phone: string
  email: string | null
  letterheadTagline: string | null
  prescriptionFooter: string | null
  patientDuplicatePolicy: DuplicatePolicy
  version: number
  /**
   * True on a demonstration system: synthetic clinics, simulated WhatsApp.
   * Decided by the server; a production server always reports false.
   */
  demoMode: boolean
}

export type ClinicInput = Omit<Clinic, 'id' | 'demoMode'>

export interface DoctorCredentials {
  qualification: string | null
  specialization: string | null
  registrationNo: string | null
}

export function getClinic(signal?: AbortSignal): Promise<Clinic> {
  return request<Clinic>('/api/v1/clinic', { signal })
}

export function updateClinic(input: ClinicInput): Promise<Clinic> {
  return request<Clinic>('/api/v1/clinic', { method: 'PUT', body: input })
}

export function updateDoctorCredentials(doctorId: string, credentials: DoctorCredentials): Promise<Doctor> {
  return request<Doctor>(`/api/v1/doctors/${encodeURIComponent(doctorId)}/credentials`, {
    method: 'PUT',
    body: credentials,
  })
}
