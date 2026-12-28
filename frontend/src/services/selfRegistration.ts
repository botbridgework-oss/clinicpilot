import { request } from '@/services/http'
import type { Gender, Patient } from '@/services/patients'

/** The clinic's self-registration link. `token` is null while it is switched off. */
export interface RegistrationLink {
  enabled: boolean
  token: string | null
}

/** What a patient submitted from the QR code, waiting for the front desk. */
export interface RegistrationRequest {
  id: string
  fullName: string
  /** E.164 */
  phone: string
  gender: Gender
  dateOfBirth: string | null
  ageYears: number | null
  address: string | null
  city: string | null
  pincode: string | null
  allergies: string | null
  whatsappOptIn: boolean
  createdAt: string
}

export interface SelfRegistrationInput {
  fullName: string
  phone: string
  gender: Gender
  dateOfBirth: string | null
  ageYears: number | null
  address: string | null
  city: string | null
  pincode: string | null
  allergies: string | null
  whatsappOptIn: boolean
}

/** The address a patient's phone opens. Built from wherever the app is being served. */
export function registrationUrl(token: string, origin = window.location.origin): string {
  return `${origin}/register/${token}`
}

// -- staff ------------------------------------------------------------------

export function getRegistrationLink(signal?: AbortSignal): Promise<RegistrationLink> {
  return request<RegistrationLink>('/api/v1/self-registration/link', { signal })
}

/** Switches self-registration on, or replaces the link (owner only). */
export function createRegistrationLink(): Promise<RegistrationLink> {
  return request<RegistrationLink>('/api/v1/self-registration/link', { method: 'POST' })
}

export function removeRegistrationLink(): Promise<RegistrationLink> {
  return request<RegistrationLink>('/api/v1/self-registration/link', { method: 'DELETE' })
}

export function listRegistrationRequests(signal?: AbortSignal): Promise<RegistrationRequest[]> {
  return request<RegistrationRequest[]>('/api/v1/self-registration/requests', { signal })
}

export function confirmRegistrationRequest(id: string): Promise<Patient> {
  return request<Patient>(`/api/v1/self-registration/requests/${encodeURIComponent(id)}/confirm`, { method: 'POST' })
}

export function rejectRegistrationRequest(id: string): Promise<void> {
  return request<void>(`/api/v1/self-registration/requests/${encodeURIComponent(id)}/reject`, { method: 'POST' })
}

// -- the public form (no sign-in) -------------------------------------------

export interface RegistrationClinic {
  clinicName: string
  /** The same link can also be used to book an appointment. */
  bookingEnabled: boolean
}

export function getRegistrationClinic(token: string, signal?: AbortSignal): Promise<RegistrationClinic> {
  return request<RegistrationClinic>(`/api/v1/public/registration/${encodeURIComponent(token)}`, {
    signal,
    anonymous: true,
  })
}

export async function submitSelfRegistration(token: string, input: SelfRegistrationInput): Promise<void> {
  await request<void>(`/api/v1/public/registration/${encodeURIComponent(token)}`, {
    method: 'POST',
    body: input,
    anonymous: true,
  })
}
