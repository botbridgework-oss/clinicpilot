import { request } from '@/services/http'
import type { Page } from '@/services/patients'

export const NOTIFICATION_TYPES = ['APPOINTMENT_CONFIRMATION', 'APPOINTMENT_REMINDER', 'FOLLOW_UP', 'TREATMENT_CHECK'] as const
export type NotificationType = (typeof NOTIFICATION_TYPES)[number]

export const NOTIFICATION_STATUSES = [
  'PENDING',
  'SENDING',
  'SENT',
  'DELIVERED',
  'READ',
  'FAILED',
  'CANCELLED',
] as const
export type NotificationStatus = (typeof NOTIFICATION_STATUSES)[number]

export const NOTIFICATION_TYPE_LABELS: Record<NotificationType, string> = {
  APPOINTMENT_CONFIRMATION: 'Confirmation',
  APPOINTMENT_REMINDER: 'Appointment reminder',
  FOLLOW_UP: 'Follow-up reminder',
  TREATMENT_CHECK: 'Treatment check',
}

export const NOTIFICATION_STATUS_LABELS: Record<NotificationStatus, string> = {
  PENDING: 'Scheduled',
  SENDING: 'Sending',
  SENT: 'Sent',
  DELIVERED: 'Delivered',
  READ: 'Read',
  FAILED: 'Failed',
  CANCELLED: 'Not sent',
}

export interface NotificationItem {
  id: string
  type: NotificationType
  status: NotificationStatus
  patient: { id: string; patientCode: string; fullName: string }
  recipientPhone: string
  appointmentId: string | null
  templateName: string
  /** The values that filled the approved template; never medical details. */
  params: string[]
  /** When it is, or was, due to go out. */
  scheduledAt: string
  attempts: number
  lastAttemptAt: string | null
  sentAt: string | null
  deliveredAt: string | null
  readAt: string | null
  errorCode: string | null
  /** The failure reason, or why a message was not sent. */
  errorMessage: string | null
  createdAt: string
}

/**
 * Which WhatsApp provider the server uses. This is all the browser ever
 * learns about the integration; credentials stay on the server.
 */
export interface ProviderStatus {
  provider: 'DISABLED' | 'MOCK' | 'META'
  enabled: boolean
  /** True in mock mode: messages are simulated and nothing reaches patients. */
  simulated: boolean
  /** True when every message goes to one test number instead of the patient. */
  testMode?: boolean
}

export interface NotificationListParams {
  status?: NotificationStatus
  type?: NotificationType
  page: number
  size: number
}

const BASE = '/api/v1/notifications'

export function listNotifications(
  params: NotificationListParams,
  signal?: AbortSignal,
): Promise<Page<NotificationItem>> {
  const search = new URLSearchParams({ page: String(params.page), size: String(params.size) })
  if (params.status) search.set('status', params.status)
  if (params.type) search.set('type', params.type)
  return request<Page<NotificationItem>>(`${BASE}?${search.toString()}`, { signal })
}

export function getProviderStatus(signal?: AbortSignal): Promise<ProviderStatus> {
  return request<ProviderStatus>(`${BASE}/provider`, { signal })
}

export function retryNotification(id: string): Promise<NotificationItem> {
  return request<NotificationItem>(`${BASE}/${encodeURIComponent(id)}/retry`, { method: 'POST' })
}
