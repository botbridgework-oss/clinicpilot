import { request, requestBlob } from '@/services/http'

export type PrescriptionStatus = 'DRAFT' | 'FINALIZED'

export interface Vitals {
  bloodPressure: string | null
  pulse: string | null
  temperature: string | null
  weight: string | null
}

/** One medicine line, exactly as the doctor typed it. */
export interface MedicineLine {
  medicineName: string
  dosage: string | null
  frequency: string | null
  duration: string | null
  instructions: string | null
}

export interface Prescription {
  id: string
  /** FINALIZED means signed by the doctor; it can no longer change. */
  status: PrescriptionStatus
  appointmentId: string
  visitDate: string | null
  patient: { id: string; patientCode: string; fullName: string; ageYears: number | null; gender: string | null }
  doctor: { id: string; fullName: string; qualification: string | null; registrationNo: string | null }
  vitals: Vitals
  complaints: string | null
  diagnosis: string | null
  advice: string | null
  followUpDate: string | null
  followUpInstructions: string | null
  /** 0 (on the date), 1 or 2 days before the follow-up; null with no follow-up. */
  followUpReminderDays: number | null
  items: MedicineLine[]
  signedAt: string | null
  createdAt: string
  updatedAt: string
  version: number
  /** True only for the doctor who wrote it, while it is a draft. */
  canEdit: boolean
}

export interface PrescriptionSummary {
  id: string
  status: PrescriptionStatus
  appointmentId: string
  visitDate: string | null
  doctorName: string
  diagnosis: string | null
  medicineCount: number
  signedAt: string | null
}

/** What a visit's prescription page starts from. */
export interface VisitPrescription {
  appointmentId: string
  /** Null when there is none the signed-in user may see. */
  prescription: Prescription | null
  canCreate: boolean
  /** Why the user cannot start one, when they cannot. */
  cannotCreateReason: string | null
}

/** The whole editable content of a draft; saving replaces what was there. */
export interface PrescriptionContent {
  version: number
  vitals: Vitals
  complaints: string | null
  diagnosis: string | null
  advice: string | null
  followUpDate: string | null
  followUpInstructions: string | null
  /** 0 (on the date), 1 or 2 days before the follow-up; null with no follow-up. */
  followUpReminderDays: number | null
  items: MedicineLine[]
}

const BASE = '/api/v1/prescriptions'
const path = (id: string) => `${BASE}/${encodeURIComponent(id)}`

export function getVisitPrescription(appointmentId: string, signal?: AbortSignal): Promise<VisitPrescription> {
  return request<VisitPrescription>(`/api/v1/appointments/${encodeURIComponent(appointmentId)}/prescription`, {
    signal,
  })
}

export function getPrescription(id: string, signal?: AbortSignal): Promise<Prescription> {
  return request<Prescription>(path(id), { signal })
}

export function listPrescriptionHistory(patientId: string, signal?: AbortSignal): Promise<PrescriptionSummary[]> {
  return request<PrescriptionSummary[]>(`${BASE}?patientId=${encodeURIComponent(patientId)}`, { signal })
}

export function createPrescription(appointmentId: string): Promise<Prescription> {
  return request<Prescription>(BASE, { method: 'POST', body: { appointmentId } })
}

export function savePrescription(id: string, content: PrescriptionContent): Promise<Prescription> {
  return request<Prescription>(path(id), { method: 'PUT', body: content })
}

export function signPrescription(id: string, version: number): Promise<Prescription> {
  return request<Prescription>(`${path(id)}/sign`, { method: 'POST', body: { version } })
}

export function discardPrescription(id: string): Promise<void> {
  return request<void>(path(id), { method: 'DELETE' })
}

/**
 * Fetches the A4 PDF and returns a temporary address for it that an iframe
 * can show. The caller must release it with URL.revokeObjectURL when done.
 */
export async function fetchPrescriptionPdfUrl(id: string, signal?: AbortSignal): Promise<string> {
  const blob = await requestBlob(`${path(id)}/pdf`, 'application/pdf', signal)
  return URL.createObjectURL(blob)
}
