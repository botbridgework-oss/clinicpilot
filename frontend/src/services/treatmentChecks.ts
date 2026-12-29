import { request } from '@/services/http'

export type TreatmentAnswer = 'BETTER' | 'SAME' | 'WORSE'

/** What a patient's private link shows. Never who they are or what they were treated for. */
export interface FeelingPageInfo {
  clinicName: string
  /** E.164 */
  clinicPhone: string
  answer: TreatmentAnswer | null
  /** Still takes an answer. */
  open: boolean
  /** The clinic's online booking link; null when online booking is off. */
  bookingToken: string | null
}

export interface AttentionRow {
  id: string
  patientId: string
  patientName: string
  phone: string
  doctorName: string
  /** ISO date */
  visitDate: string
  answer: TreatmentAnswer
  answeredAt: string
}

export interface TreatmentCheckDesk {
  enabled: boolean
  whatsappEnabled: boolean
  /** The last 30 days. */
  counts: { asked: number; better: number; same: number; worse: number }
  /** Patients who feel the same or worse and nobody has followed up yet, worse first. */
  attention: AttentionRow[]
}

const publicPath = (token: string) => `/api/v1/public/treatment-checks/${encodeURIComponent(token)}`

export function getFeelingPage(token: string, signal?: AbortSignal): Promise<FeelingPageInfo> {
  return request(publicPath(token), { signal, anonymous: true })
}

export function sendFeeling(token: string, answer: TreatmentAnswer): Promise<FeelingPageInfo> {
  return request(publicPath(token), { method: 'POST', body: { answer }, anonymous: true })
}

export function getTreatmentChecks(signal?: AbortSignal): Promise<TreatmentCheckDesk> {
  return request('/api/v1/treatment-checks', { signal })
}

export function markTreatmentCheckHandled(id: string): Promise<unknown> {
  return request(`/api/v1/treatment-checks/${encodeURIComponent(id)}/handled`, { method: 'POST' })
}

export function switchTreatmentChecks(enabled: boolean): Promise<TreatmentCheckDesk> {
  return request('/api/v1/treatment-checks/setting', { method: 'PUT', body: { enabled } })
}
