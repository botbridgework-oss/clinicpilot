import { request } from '@/services/http'

export const GENDERS = ['MALE', 'FEMALE', 'OTHER'] as const
export type Gender = (typeof GENDERS)[number]

export const BLOOD_GROUPS = ['A+', 'A-', 'B+', 'B-', 'AB+', 'AB-', 'O+', 'O-'] as const
export type BloodGroup = (typeof BLOOD_GROUPS)[number]

export interface Patient {
  id: string
  patientCode: string
  fullName: string
  /** E.164, e.g. +919812345678 */
  phone: string
  dateOfBirth: string | null
  /** True when the date of birth was derived from a stated age. */
  dobEstimated: boolean
  ageYears: number | null
  gender: Gender
  address: string | null
  city: string | null
  pincode: string | null
  bloodGroup: BloodGroup | null
  allergies: string | null
  medicalNotes: string | null
  whatsappOptIn: boolean
  createdAt: string
  updatedAt: string
  version: number
}

/** Body for create and update. `version` is required on update. */
export interface PatientInput {
  fullName: string
  phone: string
  dateOfBirth: string | null
  ageYears: number | null
  gender: Gender
  address: string | null
  city: string | null
  pincode: string | null
  bloodGroup: BloodGroup | null
  allergies: string | null
  medicalNotes: string | null
  whatsappOptIn: boolean
  version?: number
}

export interface Page<T> {
  items: T[]
  /** Zero-based. */
  page: number
  size: number
  totalItems: number
  totalPages: number
}

export interface PatientListParams {
  query: string
  page: number
  size: number
}

const BASE = '/api/v1/patients'

export function listPatients(params: PatientListParams, signal?: AbortSignal): Promise<Page<Patient>> {
  const search = new URLSearchParams({ page: String(params.page), size: String(params.size) })
  const query = params.query.trim()
  if (query) search.set('q', query)
  return request<Page<Patient>>(`${BASE}?${search.toString()}`, { signal })
}

export function getPatient(id: string, signal?: AbortSignal): Promise<Patient> {
  return request<Patient>(`${BASE}/${encodeURIComponent(id)}`, { signal })
}

export function createPatient(input: PatientInput): Promise<Patient> {
  return request<Patient>(BASE, { method: 'POST', body: input })
}

export function updatePatient(id: string, input: PatientInput): Promise<Patient> {
  return request<Patient>(`${BASE}/${encodeURIComponent(id)}`, { method: 'PUT', body: input })
}
