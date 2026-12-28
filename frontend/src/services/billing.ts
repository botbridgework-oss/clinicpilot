import { request } from '@/services/http'
import type { PaymentMode } from '@/services/reports'

export const PAYMENT_MODES: PaymentMode[] = ['CASH', 'UPI', 'CARD']

export const PAYMENT_MODE_LABELS: Record<PaymentMode, string> = { CASH: 'Cash', UPI: 'UPI', CARD: 'Card' }

export interface PaymentRecord {
  id: string
  amount: number
  mode: PaymentMode
  referenceNo: string | null
  paidAt: string
  /** A voided payment stays on record but counts for nothing. */
  voided: boolean
  voidedAt: string | null
  voidReason: string | null
}

export interface Billing {
  appointmentId: string
  /** Null until the visit is billed; 0 for a free visit. */
  billedAmount: number | null
  /** Payments received, not counting voided ones. */
  paidAmount: number
  pendingAmount: number
  payments: PaymentRecord[]
}

export function getBilling(appointmentId: string, signal?: AbortSignal): Promise<Billing> {
  return request<Billing>(`/api/v1/appointments/${encodeURIComponent(appointmentId)}/billing`, { signal })
}

export function setBill(appointmentId: string, amount: number): Promise<Billing> {
  return request<Billing>(`/api/v1/appointments/${encodeURIComponent(appointmentId)}/bill`, {
    method: 'PUT',
    body: { amount },
  })
}

export function addPayment(
  appointmentId: string,
  payment: { amount: number; mode: PaymentMode; referenceNo: string | null },
): Promise<Billing> {
  return request<Billing>(`/api/v1/appointments/${encodeURIComponent(appointmentId)}/payments`, {
    method: 'POST',
    body: payment,
  })
}

export function voidPayment(paymentId: string, reason: string): Promise<Billing> {
  return request<Billing>(`/api/v1/payments/${encodeURIComponent(paymentId)}/void`, {
    method: 'POST',
    body: { reason },
  })
}
